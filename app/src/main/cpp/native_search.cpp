#include <jni.h>
#include <cstdint>
#include <cstring>
#include <vector>

#if defined(__linux__) || defined(__ANDROID__)
#include <sys/mman.h>
#endif

#if defined(__aarch64__)
#include <arm_neon.h>
#endif

namespace {

inline uint8_t fold_ascii_lower(uint8_t b) {
    return (b >= 'A' && b <= 'Z') ? static_cast<uint8_t>(b + 32) : b;
}

inline bool is_ascii_word_char(uint8_t b) {
    return (b >= 'a' && b <= 'z') ||
           (b >= 'A' && b <= 'Z') ||
           (b >= '0' && b <= '9') ||
           b == '_';
}

inline uint32_t decode_codepoint_at(const uint8_t* data, int32_t idx, int32_t len) {
    if (idx < 0 || idx >= len) return 0;
    uint8_t b0 = data[idx];
    if ((b0 & 0x80u) == 0u) return b0;
    if ((b0 & 0xE0u) == 0xC0u && idx + 1 < len) {
        return ((b0 & 0x1Fu) << 6) | (data[idx + 1] & 0x3Fu);
    }
    if ((b0 & 0xF0u) == 0xE0u && idx + 2 < len) {
        return ((b0 & 0x0Fu) << 12) |
               ((data[idx + 1] & 0x3Fu) << 6) |
               (data[idx + 2] & 0x3Fu);
    }
    if ((b0 & 0xF8u) == 0xF0u && idx + 3 < len) {
        return ((b0 & 0x07u) << 18) |
               ((data[idx + 1] & 0x3Fu) << 12) |
               ((data[idx + 2] & 0x3Fu) << 6) |
               (data[idx + 3] & 0x3Fu);
    }
    return b0;
}

inline uint32_t decode_prev_codepoint(const uint8_t* data, int32_t before_idx) {
    if (before_idx <= 0) return 0;
    uint8_t prev = data[before_idx - 1];
    if ((prev & 0x80u) == 0u) return prev;
    int32_t start = before_idx - 1;
    while (start > 0 && (data[start] & 0xC0u) == 0x80u) start--;
    return decode_codepoint_at(data, start, before_idx);
}

// Conservative Unicode word-char check for boundary bytes >= 0x80.
// Returns false for common typography punctuation/spaces (smart quotes, dashes, ellipsis, NBSP, CJK punct).
inline bool is_unicode_word_char(uint32_t cp) {
    if (cp < 0x80u) return is_ascii_word_char(static_cast<uint8_t>(cp));
    if (cp == 0x00A0u || cp == 0x00ABu || cp == 0x00BBu || cp == 0x00ADu) return false;
    if (cp >= 0x2000u && cp <= 0x206Fu) return false; // spaces, dashes, smart quotes, ellipsis
    if (cp >= 0x3000u && cp <= 0x303Fu) return false; // CJK spaces and corner brackets
    if (cp >= 0xFF00u && cp <= 0xFF0Fu) return false; // fullwidth punct
    if (cp >= 0xFF1Au && cp <= 0xFF20u) return false;
    if (cp >= 0xFF3Bu && cp <= 0xFF40u) return false;
    if (cp >= 0xFF5Bu && cp <= 0xFF65u) return false;
    if (cp >= 0x1F000u) return false; // emoji symbols
    return true;
}

inline int32_t count_utf16_chars(const uint8_t* data, int32_t from, int32_t to) {
    int32_t chars = 0;
    int32_t i = from;
#if defined(__aarch64__)
    const uint8x16_t mask_cont = vdupq_n_u8(0xC0u);
    const uint8x16_t val_cont = vdupq_n_u8(0x80u);
    const uint8x16_t mask_4b = vdupq_n_u8(0xF8u);
    const uint8x16_t val_4b = vdupq_n_u8(0xF0u);
    const uint8x16_t ones = vdupq_n_u8(1u);
    while (i + 16 <= to) {
        uint8x16_t v = vld1q_u8(data + i);
        uint8x16_t is_cont = vceqq_u8(vandq_u8(v, mask_cont), val_cont);
        uint8x16_t is_lead = vmvnq_u8(is_cont);
        uint8x16_t is_4b = vceqq_u8(vandq_u8(v, mask_4b), val_4b);
        uint8x16_t contrib = vaddq_u8(vandq_u8(is_lead, ones), vandq_u8(is_4b, ones));
        chars += static_cast<int32_t>(vaddvq_u8(contrib));
        i += 16;
    }
#endif
    while (i < to) {
        uint8_t b = data[i];
        if ((b & 0xC0u) != 0x80u) {
            chars++;
            if ((b & 0xF8u) == 0xF0u) chars++;
        }
        i++;
    }
    return chars;
}

inline bool verify_match(
    const uint8_t* data,
    int32_t len,
    int32_t pos,
    const uint8_t* needle,
    int32_t m,
    bool case_sensitive,
    bool whole_word
) {
    if (case_sensitive) {
        if (m > 2 && std::memcmp(data + pos + 1, needle + 1, static_cast<size_t>(m - 2)) != 0) {
            return false;
        }
    } else {
        for (int32_t k = 1; k < m - 1; ++k) {
            if (fold_ascii_lower(data[pos + k]) != needle[k]) return false;
        }
    }
    if (!whole_word) return true;
    bool left_ok = (pos == 0) || !is_unicode_word_char(decode_prev_codepoint(data, pos));
    bool right_ok = (pos + m >= len) || !is_unicode_word_char(decode_codepoint_at(data, pos + m, len));
    return left_ok && right_ok;
}

void scan_chapter(
    const uint8_t* data,
    int32_t len,
    int32_t ch_idx,
    const uint8_t* needle,
    int32_t m,
    bool case_sensitive,
    bool whole_word,
    int32_t max_new_hits,
    std::vector<int32_t>& out_packed,
    int64_t& stored_count,
    int64_t& total_matches
) {
    if (m <= 0 || len < m) return;
    int32_t occ = 0;
    int32_t tracked_byte = 0;
    int32_t tracked_char = 0;
    int32_t i = 0;
    const int32_t limit = len - m;
    const uint8_t first = needle[0];
    const uint8_t last = needle[m - 1];

#if defined(__aarch64__)
    const uint8x16_t v_first = vdupq_n_u8(first);
    const uint8x16_t v_last = vdupq_n_u8(last);
    const uint8x16_t v_A = vdupq_n_u8('A');
    const uint8x16_t v_Z = vdupq_n_u8('Z');
    const uint8x16_t v_bit = vdupq_n_u8(0x20u);

    while (i + 16 <= limit + 1) {
        uint8x16_t head = vld1q_u8(data + i);
        uint8x16_t tail = vld1q_u8(data + i + m - 1);
        if (!case_sensitive) {
            uint8x16_t h_mask = vandq_u8(vcgeq_u8(head, v_A), vcleq_u8(head, v_Z));
            head = vorrq_u8(head, vandq_u8(h_mask, v_bit));
            uint8x16_t t_mask = vandq_u8(vcgeq_u8(tail, v_A), vcleq_u8(tail, v_Z));
            tail = vorrq_u8(tail, vandq_u8(t_mask, v_bit));
        }
        uint8x16_t eq = vandq_u8(vceqq_u8(head, v_first), vceqq_u8(tail, v_last));
        // Compress 16-byte match vector into two 64-bit lanes
        uint64_t lo = vgetq_lane_u64(vreinterpretq_u64_u8(eq), 0);
        uint64_t hi = vgetq_lane_u64(vreinterpretq_u64_u8(eq), 1);
        if ((lo | hi) == 0ULL) {
            i += 16;
            continue;
        }
        int32_t next_i = i + 16;
        for (int lane = 0; lane < 2; ++lane) {
            uint64_t bits = (lane == 0) ? lo : hi;
            int32_t base = i + lane * 8;
            while (bits != 0ULL) {
                int tz = __builtin_ctzll(bits) >> 3;
                int32_t pos = base + tz;
                uint64_t clear_mask = 0xFFULL << (tz * 8);
                bits &= ~clear_mask;
                if (pos > limit) break;
                if (pos < i) continue; // skip positions already consumed by a prior match
                if (verify_match(data, len, pos, needle, m, case_sensitive, whole_word)) {
                    total_matches++;
                    if (stored_count < max_new_hits) {
                        tracked_char += count_utf16_chars(data, tracked_byte, pos);
                        tracked_byte = pos;
                        out_packed.push_back(ch_idx);
                        out_packed.push_back(tracked_char);
                        out_packed.push_back(tracked_char + m);
                        out_packed.push_back(occ);
                        stored_count++;
                    }
                    occ++;
                    int32_t advance = pos + m;
                    if (advance > i) i = advance;
                    if (advance >= next_i) {
                        next_i = advance;
                        lane = 2; // exit both lanes and resume NEON from next_i
                        break;
                    }
                }
            }
        }
        i = next_i;
    }
#endif

    // Scalar tail / non-ARM64 BMH fallback
    int32_t skip[256];
    for (int k = 0; k < 256; ++k) skip[k] = m;
    for (int32_t k = 0; k < m - 1; ++k) {
        uint8_t nb = needle[k];
        skip[nb] = m - 1 - k;
        if (!case_sensitive && nb >= 'a' && nb <= 'z') {
            skip[nb - 32] = m - 1 - k;
        }
    }
    const int32_t last_idx = m - 1;
    while (i <= limit) {
        uint8_t tail_b = data[i + last_idx];
        uint8_t tail_f = case_sensitive ? tail_b : fold_ascii_lower(tail_b);
        if (tail_f == last) {
            uint8_t head_b = data[i];
            uint8_t head_f = case_sensitive ? head_b : fold_ascii_lower(head_b);
            if (head_f == first && verify_match(data, len, i, needle, m, case_sensitive, whole_word)) {
                total_matches++;
                if (stored_count < max_new_hits) {
                    tracked_char += count_utf16_chars(data, tracked_byte, i);
                    tracked_byte = i;
                    out_packed.push_back(ch_idx);
                    out_packed.push_back(tracked_char);
                    out_packed.push_back(tracked_char + m);
                    out_packed.push_back(occ);
                    stored_count++;
                }
                occ++;
                i += m;
                continue;
            }
        }
        i += skip[tail_b];
    }
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_omnitrack_app_data_reader_NativeBookSearchBridge_scanBatchAscii(
    JNIEnv* env,
    jobject /* thiz */,
    jobject mapped_buffer,
    jlongArray chapter_offsets,
    jintArray chapter_lengths,
    jintArray chapter_indices,
    jbyteArray query_bytes,
    jboolean case_sensitive,
    jboolean whole_word,
    jint max_new_hits,
    jintArray out_packed_hits
) {
    if (!mapped_buffer || !chapter_offsets || !chapter_lengths || !chapter_indices || !query_bytes || !out_packed_hits) {
        return -1L;
    }
    auto* raw_base = static_cast<const uint8_t*>(env->GetDirectBufferAddress(mapped_buffer));
    jlong buf_cap = env->GetDirectBufferCapacity(mapped_buffer);
    if (!raw_base || buf_cap <= 0) return -1L;

    jsize batch_count = env->GetArrayLength(chapter_indices);
    if (batch_count <= 0) return 0L;
    if (env->GetArrayLength(chapter_offsets) < batch_count || env->GetArrayLength(chapter_lengths) < batch_count) {
        return -1L;
    }

    jsize q_len = env->GetArrayLength(query_bytes);
    if (q_len <= 0 || q_len > 1024) return -1L;
    std::vector<uint8_t> needle(static_cast<size_t>(q_len));
    env->GetByteArrayRegion(query_bytes, 0, q_len, reinterpret_cast<jbyte*>(needle.data()));

    std::vector<jlong> offsets(static_cast<size_t>(batch_count));
    std::vector<jint> lengths(static_cast<size_t>(batch_count));
    std::vector<jint> indices(static_cast<size_t>(batch_count));
    env->GetLongArrayRegion(chapter_offsets, 0, batch_count, offsets.data());
    env->GetIntArrayRegion(chapter_lengths, 0, batch_count, lengths.data());
    env->GetIntArrayRegion(chapter_indices, 0, batch_count, indices.data());

    jsize out_cap_ints = env->GetArrayLength(out_packed_hits);
    int32_t max_store = max_new_hits;
    if (max_store < 0) max_store = 0;
    int32_t cap_by_array = static_cast<int32_t>(out_cap_ints / 4);
    if (max_store > cap_by_array) max_store = cap_by_array;

    std::vector<int32_t> packed;
    packed.reserve(static_cast<size_t>(max_store > 2048 ? 2048 : max_store) * 4);

    int64_t stored_count = 0;
    int64_t total_matches = 0;
    const bool cs = (case_sensitive == JNI_TRUE);
    const bool ww = (whole_word == JNI_TRUE);

    for (jsize b = 0; b < batch_count; ++b) {
        int64_t off = static_cast<int64_t>(offsets[b]);
        int32_t len = static_cast<int32_t>(lengths[b]);
        if (off < 0 || len < 0 || off + len > buf_cap) return -1L;
        if (len < q_len) continue;
        scan_chapter(
            raw_base + off,
            len,
            static_cast<int32_t>(indices[b]),
            needle.data(),
            static_cast<int32_t>(q_len),
            cs,
            ww,
            max_store,
            packed,
            stored_count,
            total_matches
        );
    }

    if (!packed.empty()) {
        env->SetIntArrayRegion(out_packed_hits, 0, static_cast<jsize>(packed.size()), packed.data());
    }
    return (static_cast<jlong>(stored_count & 0xFFFFFFFFLL) << 32) |
           static_cast<jlong>(total_matches & 0xFFFFFFFFLL);
}

extern "C" JNIEXPORT void JNICALL
Java_com_omnitrack_app_data_reader_NativeBookSearchBridge_prefetchMappedBuffer(
    JNIEnv* env,
    jobject /* thiz */,
    jobject mapped_buffer
) {
#if defined(__linux__) || defined(__ANDROID__)
    if (!mapped_buffer) return;
    void* raw_base = env->GetDirectBufferAddress(mapped_buffer);
    jlong buf_cap = env->GetDirectBufferCapacity(mapped_buffer);
    if (!raw_base || buf_cap <= 0) return;
    madvise(raw_base, static_cast<size_t>(buf_cap), MADV_WILLNEED);
#else
    (void)env;
    (void)mapped_buffer;
#endif
}
