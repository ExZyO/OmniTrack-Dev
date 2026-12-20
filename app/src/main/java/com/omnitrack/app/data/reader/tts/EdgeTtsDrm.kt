package com.omnitrack.app.data.reader.tts

import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Pure JVM-testable Edge-TTS v2 protocol constants, clock-skew correction,
 * `Sec-MS-GEC` v2 token generator (CS64 + SHA-256), MUID generator, and SSML builder.
 */
object EdgeTtsDrm {

    private const val BASE_URL = "speech.platform.bing.com/consumer/speech/synthesize/readaloud"
    const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    const val WSS_URL = "wss://$BASE_URL/edge/v1?TrustedClientToken=$TRUSTED_CLIENT_TOKEN"
    const val VOICE_LIST_URL = "https://$BASE_URL/voices/list?trustedclienttoken=$TRUSTED_CLIENT_TOKEN"

    private const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
    private const val CHROMIUM_MAJOR_VERSION = "143"
    const val SEC_MS_GEC_VERSION = "2-$CHROMIUM_FULL_VERSION"

    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/$CHROMIUM_MAJOR_VERSION.0.0.0 Safari/537.36 Edg/$CHROMIUM_MAJOR_VERSION.0.0.0"

    val WSS_HEADERS: Map<String, String> = mapOf(
        "Pragma" to "no-cache",
        "Cache-Control" to "no-cache",
        "Origin" to "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold",
        "Sec-WebSocket-Version" to "13",
        "User-Agent" to USER_AGENT,
        "Accept-Encoding" to "gzip, deflate, br",
        "Accept-Language" to "en-US,en;q=0.9"
    )

    val VOICE_HEADERS: Map<String, String> = mapOf(
        "Authority" to "speech.platform.bing.com",
        "Sec-CH-UA" to "\" Not;A Brand\";v=\"99\", \"Microsoft Edge\";v=\"$CHROMIUM_MAJOR_VERSION\", \"Chromium\";v=\"$CHROMIUM_MAJOR_VERSION\"",
        "Sec-CH-UA-Mobile" to "?0",
        "Accept" to "*/*",
        "Sec-Fetch-Site" to "none",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Dest" to "empty",
        "User-Agent" to USER_AGENT,
        "Accept-Language" to "en-US,en;q=0.9"
    )

    private const val WIN_EPOCH_SECONDS = 11644473600.0
    private const val U32_MASK = 0xFFFFFFFFL
    private const val HEX_CHARS = "0123456789ABCDEF"
    private val secureRandom = SecureRandom()

    @Volatile
    private var clockSkewSeconds: Double = 0.0

    @Volatile
    private var cachedInputKey: String? = null

    @Volatile
    private var cachedTokenValue: String? = null

    private val SHA256_INITIAL = longArrayOf(
        0x6A09E667L, 0xBB67AE85L, 0x3C6EF372L, 0xA54FF53AL,
        0x510E527FL, 0x9B05688CL, 0x1F83D9ABL, 0x5BE0CD19L
    )

    private val SHA256_STATE = longArrayOf(
        0xFD9FBEA2L, 0x91243CE7L, 0xBE499094L, 0xCD2E1E0AL,
        0x6C006F49L, 0x04BD35ABL, 0xFEB0A7E4L, 0x03EFFBD2L
    )

    private val SHA256_SCHEDULE = longArrayOf(
        0xEB24BF9EL, 0x1558691FL, 0xA0C09EE2L, 0x0CFA32BAL,
        0xA622EE8CL, 0xD1DD9491L, 0xC0DD25A0L, 0xF9E70AB6L,
        0xF0C31573L, 0x7058CE4EL, 0x7188E606L, 0x00E5AB33L,
        0xD258B060L, 0x72766564L
    )

    private val SHA256_ROUND_CONSTANTS = longArrayOf(
        0x428A2F98L, 0x71374491L, 0xB5C0FBCFL, 0xE9B5DBA5L, 0x3956C25BL, 0x59F111F1L, 0x923F82A4L, 0xAB1C5ED5L,
        0xD807AA98L, 0x12835B01L, 0x243185BEL, 0x550C7DC3L, 0x72BE5D74L, 0x80DEB1FEL, 0x9BDC06A7L, 0xC19BF174L,
        0xE49B69C1L, 0xEFBE4786L, 0x0FC19DC6L, 0x240CA1CCL, 0x2DE92C6FL, 0x4A7484AAL, 0x5CB0A9DCL, 0x76F988DAL,
        0x983E5152L, 0xA831C66DL, 0xB00327C8L, 0xBF597FC7L, 0xC6E00BF3L, 0xD5A79147L, 0x06CA6351L, 0x14292967L,
        0x27B70A85L, 0x2E1B2138L, 0x4D2C6DFCL, 0x53380D13L, 0x650A7354L, 0x766A0ABBL, 0x81C2C92EL, 0x92722C85L,
        0xA2BFE8A1L, 0xA81A664BL, 0xC24B8B70L, 0xC76C51A3L, 0xD192E819L, 0xD6990624L, 0xF40E3585L, 0x106AA070L,
        0x19A4C116L, 0x1E376C08L, 0x2748774CL, 0x34B0BCB5L, 0x391C0CB3L, 0x4ED8AA4AL, 0x5B9CCA4FL, 0x682E6FF3L,
        0x748F82EEL, 0x78A5636FL, 0x84C87814L, 0x8CC70208L, 0x90BEFFFAL, 0xA4506CEBL, 0xBEF9A3F7L, 0xC67178F2L
    )

    private const val SHA256_ADJUSTMENT = 0xC9DC06A7L
    private const val SHA256_SIGMA0_ADJUSTMENT = 0x059C0B80L
    private const val SHA256_SIGMA1_ADJUSTMENT = 0x000B92C0L

    private val SHA256_BLOCK_CONSTANTS = SHA256_ROUND_CONSTANTS.copyOf().also {
        it[14] = SHA256_ADJUSTMENT
    }

    private val CS64_COEFFICIENTS = longArrayOf(
        0xE82E91B1L, 0xB32700D0L,
        0x44DE24C6L, 0x88DFF51DL,
        0x3BEB65BCL, 0x29514038L,
        0xC89C5933L, 0xB328CBDFL,
        0x8D1EC211L, 0xD405B4D5L,
        0x314EF5D5L, 0x26E55F3CL,
        0xE92491B1L, 0x607801C6L,
        0xF0A5B9D5L, 0x82B2C1FBL,
        0x06064CF3L, 0xFA51A3DAL,
        0xDA79FA60L, 0x207CC464L,
        0xBED20560L, 0x3C3C74F3L,
        0x89F9C9F8L, 0xD2D14B61L,
        0x35FA38C6L, 0xBB04A2C1L,
        0xCB49E3C6L, 0xC5626167L
    )
    private const val CS64_FACTOR = 0x82893933L
    private const val CS64_ADJUSTMENT0 = 0xF2F90B1AL
    private const val CS64_ADJUSTMENT1 = 0x0B1A0000L

    fun currentUnixTimestampSeconds(): Double =
        (System.currentTimeMillis() / 1000.0) + clockSkewSeconds

    fun adjustClockSkewFromHttpDate(dateHeader: String?): Boolean {
        if (dateHeader.isNullOrBlank()) return false
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy"
        )
        for (pat in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pat, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                }.parse(dateHeader.trim())
            }.getOrNull()
            if (parsed != null) {
                val serverSeconds = parsed.time / 1000.0
                val clientSeconds = currentUnixTimestampSeconds()
                clockSkewSeconds += (serverSeconds - clientSeconds)
                return true
            }
        }
        return false
    }

    fun generateMuid(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytesToUpperHex(bytes)
    }

    fun connectId(): String = UUID.randomUUID().toString().replace("-", "")

    fun formatJsTimestamp(): String {
        val fmt = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    fun generateSecMsGecV2(unixTimestampSeconds: Double? = null): String {
        var ticks = unixTimestampSeconds ?: currentUnixTimestampSeconds()
        ticks += WIN_EPOCH_SECONDS
        ticks -= ticks % 300.0
        ticks *= 10_000_000.0
        val input = String.format(Locale.US, "%.0f%s", ticks, TRUSTED_CLIENT_TOKEN)
        if (input == cachedInputKey) {
            cachedTokenValue?.let { return it }
        }
        val data = input.toByteArray(Charsets.US_ASCII)
        val digest = sha256Digest(data)
        val cs64Words = cs64Digest(data, digest)
        val cs64Bytes = ByteArray(8)
        writeLe32(cs64Bytes, 0, cs64Words[0])
        writeLe32(cs64Bytes, 4, cs64Words[1])
        val token = "${bytesToUpperHex(cs64Bytes)}-${bytesToUpperHex(digest)}"
        cachedInputKey = input
        cachedTokenValue = token
        return token
    }

    /** Maps UI Speed slider (`5..35`, where `10` = `1.0x`) to Edge-TTS SSML rate string (`"-50%".."+250%"`). */
    fun formatEdgeRate(speedInt: Int): String {
        val pct = ((speedInt.coerceIn(5, 35) - 10) * 10)
        return if (pct >= 0) "+$pct%" else "$pct%"
    }

    /** Maps UI Pitch slider (`0..20`, where `10` = neutral) to Edge-TTS SSML pitch string (`"-50Hz".."+50Hz"`). */
    fun formatEdgePitch(pitchInt: Int): String {
        val hz = (pitchInt.coerceIn(0, 20) - 10) * 5
        return if (hz >= 0) "+${hz}Hz" else "${hz}Hz"
    }

    fun escapeXml(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (c in raw) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (c.code >= 0x20 || c == '\n' || c == '\t') sb.append(c)
            }
        }
        return sb.toString()
    }

    fun buildSsml(voiceShortName: String, rate: String, pitch: String, text: String): String {
        val escaped = escapeXml(text)
        // Keep SSML volume at +0% so the persistent AudioTrack volume slider responds instantaneously (0ms).
        return "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
            "<voice name='$voiceShortName'>" +
            "<prosody pitch='$pitch' rate='$rate' volume='+0%'>$escaped</prosody>" +
            "</voice></speak>"
    }

    private fun rol16(value: Long): Long {
        val v = value and U32_MASK
        return ((v shl 16) or (v ushr 16)) and U32_MASK
    }

    private fun sigma0(value: Long): Long {
        val v = value and U32_MASK
        return ((v ushr 7) xor (v shl 25) xor (v ushr 18) xor (v shl 14) xor (v ushr 3)) and U32_MASK
    }

    private fun sigma1(value: Long): Long {
        val v = value and U32_MASK
        return ((v ushr 17) xor (v shl 15) xor (v ushr 19) xor (v shl 13) xor (v ushr 10)) and U32_MASK
    }

    private fun expandSha256Schedule(words: LongArray, firstWord: Int) {
        for (i in firstWord until 64) {
            val s1 = sigma1(words[i - 2])
            val s0 = sigma0(words[i - 15])
            words[i] = (s1 + words[i - 7] + s0 + words[i - 16]) and U32_MASK
        }
    }

    private fun sha256Rounds(state: LongArray, words: LongArray, firstRound: Int): LongArray {
        var a = state[0]
        var b = state[1]
        var c = state[2]
        var d = state[3]
        var e = state[4]
        var f = state[5]
        var g = state[6]
        var h = state[7]
        val constants = if (firstRound == 14) SHA256_BLOCK_CONSTANTS else SHA256_ROUND_CONSTANTS
        for (i in firstRound until 64) {
            val rotE = (((e ushr 6) or (e shl 26)) xor ((e ushr 11) or (e shl 21)) xor ((e ushr 25) or (e shl 7))) and U32_MASK
            val rotA = (((a ushr 2) or (a shl 30)) xor ((a ushr 13) or (a shl 19)) xor ((a ushr 22) or (a shl 10))) and U32_MASK
            val ch = (g xor (e and (f xor g))) and U32_MASK
            val maj = ((a and b) or (c and (a or b))) and U32_MASK
            val t1 = (h + rotE + ch + constants[i] + words[i]) and U32_MASK
            val t2 = (rotA + maj) and U32_MASK
            h = g
            g = f
            f = e
            e = (d + t1) and U32_MASK
            d = c
            c = b
            b = a
            a = (t1 + t2) and U32_MASK
        }
        return longArrayOf(a, b, c, d, e, f, g, h)
    }

    private fun sha256Init(data: ByteArray): LongArray {
        val words = LongArray(64)
        words[14] = (((data[0].toInt() and 0xFF) shl 16) or ((data[1].toInt() and 0xFF) shl 8) or (data[2].toInt() and 0xFF)).toLong()
        words[15] = (
            ((data[3].toLong() and 0xFFL) shl 24) or
                ((data[4].toLong() and 0xFFL) shl 16) or
                ((data[5].toLong() and 0xFFL) shl 8) or
                (data[6].toLong() and 0xFFL)
            )
        for (i in 16 until 30) {
            var v = SHA256_SCHEDULE[i - 16]
            if (i - 2 >= 14) {
                val s1 = sigma1(words[i - 2])
                v = (v + if (i == 16) (s1 xor SHA256_SIGMA1_ADJUSTMENT) else s1) and U32_MASK
            }
            if (i - 7 >= 14) {
                v = (v + words[i - 7]) and U32_MASK
            }
            if (i - 15 >= 14) {
                val s0 = sigma0(words[i - 15])
                v = (v + if (i == 29) (s0 xor SHA256_SIGMA0_ADJUSTMENT) else s0) and U32_MASK
            }
            words[i] = v and U32_MASK
        }
        words[30] = (
            sigma1(words[28]) + words[23] + sigma0(words[15]) + words[14] +
                SHA256_ADJUSTMENT - SHA256_ROUND_CONSTANTS[14]
            ) and U32_MASK
        expandSha256Schedule(words, 31)
        val working = sha256Rounds(SHA256_STATE, words, 14)
        return LongArray(8) { idx -> (SHA256_INITIAL[idx] + working[idx]) and U32_MASK }
    }

    private fun sha256Digest(data: ByteArray): ByteArray {
        require(data.size >= 7) { "Token salt must contain at least seven bytes" }
        val totalLen = 57 + data.size
        val zeroCount = ((55 - totalLen) % 64 + 64) % 64
        val tailSize = (data.size - 7) + 1 + zeroCount + 8
        val padded = ByteArray(tailSize)
        System.arraycopy(data, 7, padded, 0, data.size - 7)
        padded[data.size - 7] = 0x80.toByte()
        val bitLen = totalLen.toLong() * 8L
        for (i in 0 until 8) {
            padded[tailSize - 8 + i] = ((bitLen ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }

        val state = sha256Init(data)
        val words = LongArray(64)
        var offset = 0
        while (offset < padded.size) {
            for (i in 0 until 16) {
                val p = offset + i * 4
                words[i] = (
                    ((padded[p].toLong() and 0xFFL) shl 24) or
                        ((padded[p + 1].toLong() and 0xFFL) shl 16) or
                        ((padded[p + 2].toLong() and 0xFFL) shl 8) or
                        (padded[p + 3].toLong() and 0xFFL)
                    )
            }
            expandSha256Schedule(words, 16)
            val working = sha256Rounds(state, words, 0)
            for (i in 0 until 8) {
                state[i] = (state[i] + working[i]) and U32_MASK
            }
            offset += 64
        }
        val out = ByteArray(32)
        for (i in 0 until 8) {
            val w = state[i]
            out[i * 4] = ((w ushr 24) and 0xFFL).toByte()
            out[i * 4 + 1] = ((w ushr 16) and 0xFFL).toByte()
            out[i * 4 + 2] = ((w ushr 8) and 0xFFL).toByte()
            out[i * 4 + 3] = (w and 0xFFL).toByte()
        }
        return out
    }

    private fun cs64Digest(data: ByteArray, digest: ByteArray): LongArray {
        val keyA = readLe32(digest, 0) or 1L
        val keyB = readLe32(digest, 4) or 1L
        val factorA = (keyA * CS64_FACTOR) and U32_MASK
        val factorB = (keyB * CS64_FACTOR) and U32_MASK

        val rawWords = ArrayList<Long>(32)
        val rawOffsets = ArrayList<Long>(32)
        for (i in 0 until 14) {
            val coeff = CS64_COEFFICIENTS[i * 2]
            val off = CS64_COEFFICIENTS[i * 2 + 1]
            rawWords.add((coeff * if (i % 2 == 0) factorA else factorB) and U32_MASK)
            rawOffsets.add(off)
        }

        val prefixed = ByteArray(data.size + 1)
        System.arraycopy(data, 0, prefixed, 1, data.size)
        val wordCountRaw = (prefixed.size + 3) / 4
        val evenWordCount = if (wordCountRaw % 2 == 1) wordCountRaw + 1 else wordCountRaw
        val padded = prefixed.copyOf(evenWordCount * 4)
        for (i in 0 until evenWordCount) {
            val w = readLe32(padded, i * 4)
            var term = (w * if (i % 2 == 0) keyA else keyB) and U32_MASK
            var off = (rol16(w) * if (i % 2 == 0) 0xEF0569FBL else 0xC31713DBL) and U32_MASK
            if (i == 0) {
                term = (term + ((CS64_ADJUSTMENT0 * factorA) and U32_MASK)) and U32_MASK
                off = (off + CS64_ADJUSTMENT1) and U32_MASK
            }
            rawWords.add(term)
            rawOffsets.add(off)
        }

        var swapAcc = 0L
        var swapLast = 0L
        var state = 0L
        var acc = 0L
        var i = 0
        while (i < rawWords.size) {
            val x = rawWords[i]
            val y = rawWords[i + 1]
            var t = rol16((rawOffsets[i] + x) and U32_MASK)
            var q = (t * 0x76F50F34L) and U32_MASK
            swapAcc = (swapAcc + ((rol16(q) * 0xC3EFEA97L + q) and U32_MASK)) and U32_MASK

            t = rol16((rawOffsets[i + 1] + y) and U32_MASK)
            q = (t * 0x1881CE3CL) and U32_MASK
            swapLast = (rol16(q) * 0x35BD1EC9L + q) and U32_MASK
            swapAcc = (swapAcc + swapLast) and U32_MASK

            state = (state * keyA + x) and U32_MASK
            state = (rol16(state) * 0xCF98B111L) and U32_MASK
            state = (rol16(state) * 0x87085B9FL) and U32_MASK
            state = (rol16(state) * 0x12CEB96DL) and U32_MASK
            state = (rol16(state) * 0x257E1D83L) and U32_MASK
            acc = (acc + state) and U32_MASK

            t = (state * keyB + y) and U32_MASK
            t = (rol16(t) * 0xA27416F5L) and U32_MASK
            t = (rol16(t) * 0xD38396FFL) and U32_MASK
            state = (rol16((rol16(t) * 0x7C932B89L) and U32_MASK) * 0xBFA49F69L) and U32_MASK
            acc = (acc + state) and U32_MASK
            i += 2
        }
        return longArrayOf((swapLast xor state) and U32_MASK, (swapAcc xor acc) and U32_MASK)
    }

    private fun readLe32(bytes: ByteArray, offset: Int): Long = (
        (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
        )

    private fun writeLe32(bytes: ByteArray, offset: Int, value: Long) {
        bytes[offset] = (value and 0xFFL).toByte()
        bytes[offset + 1] = ((value ushr 8) and 0xFFL).toByte()
        bytes[offset + 2] = ((value ushr 16) and 0xFFL).toByte()
        bytes[offset + 3] = ((value ushr 24) and 0xFFL).toByte()
    }

    private fun bytesToUpperHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }
}
