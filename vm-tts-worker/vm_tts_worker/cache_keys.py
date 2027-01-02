"""Byte-for-byte cache-key parity with Android TtsFishApiDiskCache and TtsModalDiskCache."""

from __future__ import annotations

import hashlib
import re
from typing import Iterable, Mapping, Any

FISH_API_BASE_URL = "https://api.fish.audio"

ALLOWED_OPUS_BITRATES = {-1000, 24000, 32000, 48000, 64000}
ALLOWED_MP3_BITRATES = {64, 128, 192}
ALLOWED_LATENCIES = {"low", "balanced", "normal"}
ALLOWED_FORMATS = {"opus", "mp3"}
LANGUAGE_RE = re.compile(r"^[A-Za-z0-9_-]{1,35}$")
CACHE_KEY_HEX_RE = re.compile(r"^[0-9a-f]{64}$")

# Exact Fish hosted API pricing table (USD per 1,000,000 UTF-8 bytes).
# Unknown models are strictly blocked to prevent surprise billing.
FISH_MODEL_PRICING_USD_PER_M_BYTES: dict[str, float] = {
    "s3-pro-free": 0.0,
    "s3-pro": 15.0,
    "s2.1-pro": 15.0,
    "s2-pro": 15.0,
    "drama-3": 50.0,
}

S3_FAMILY_MODELS = {"s3-pro-free", "s3-pro"}


def sha256_hex_text(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def sha256_hex_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def normalize_base_url(raw: str) -> str:
    return raw.strip().rstrip("/")


def modal_service_fingerprint(tts_url: str) -> str:
    norm = normalize_base_url(tts_url).lower()
    if not norm:
        return ""
    return sha256_hex_text(norm)


def normalize_fish_format(raw: str | None) -> str:
    norm = (raw or "").strip().lower()
    return norm if norm in ALLOWED_FORMATS else "opus"


def normalize_fish_latency(raw: str | None) -> str:
    norm = (raw or "").strip().lower()
    return norm if norm in ALLOWED_LATENCIES else "balanced"


def normalize_fish_language(raw: str | None) -> str:
    norm = (raw or "").strip()
    if not norm or norm.lower() == "auto":
        return ""
    return norm if LANGUAGE_RE.match(norm) else ""


def fish_model_price_usd_per_m_bytes(model_id: str) -> float | None:
    return FISH_MODEL_PRICING_USD_PER_M_BYTES.get(model_id.strip())


def estimate_fish_cost_usd(model_id: str, utf8_bytes: int) -> float | None:
    rate = fish_model_price_usd_per_m_bytes(model_id)
    if rate is None:
        return None
    if rate == 0.0 or utf8_bytes <= 0:
        return 0.0
    return (utf8_bytes / 1_000_000.0) * rate


def compute_modal_window_text_hash(batch_texts: Iterable[str]) -> str:
    joined = "\n".join(f"{idx}:{txt.strip()}" for idx, txt in enumerate(batch_texts))
    return sha256_hex_text(joined)


def build_fish_chunk_cache_key(settings: Mapping[str, Any], ordered_texts: list[str]) -> str:
    """Exact port of Android TtsFishApiDiskCache.buildChunkCacheKey."""
    model_id = str(settings.get("modelId", "")).strip()
    is_free = model_id == "s3-pro-free"
    is_s3 = model_id in S3_FAMILY_MODELS
    ref_id = str(settings.get("referenceId", "")).strip()
    fmt = normalize_fish_format(settings.get("format"))
    opus_br = int(settings.get("opusBitrate", 32000))
    mp3_br = int(settings.get("mp3Bitrate", 128))
    eff_bitrate = (
        (mp3_br if mp3_br in ALLOWED_MP3_BITRATES else 128)
        if fmt == "mp3"
        else (opus_br if opus_br in ALLOWED_OPUS_BITRATES else 32000)
    )
    temp = float(settings.get("temperature", 0.7))
    top_p = float(settings.get("topP", 0.8))
    chunk_len = int(settings.get("chunkLength", 200))
    eff_temp = "s3_managed" if is_s3 else f"{max(0.0, min(1.0, temp)):.3f}"
    eff_top_p = "s3_managed" if is_s3 else f"{max(0.0, min(1.0, top_p)):.3f}"
    eff_chunk_len = "s3_managed" if is_s3 else str(max(100, min(300, chunk_len)))
    normalize_flag = "true" if bool(settings.get("normalize", True)) else "false"
    lang = normalize_fish_language(settings.get("language"))
    eff_latency = "free_default" if is_free else normalize_fish_latency(settings.get("latency"))
    max_new_tokens = int(settings.get("maxNewTokens", 1024))
    rep_pen = f"{float(settings.get('repetitionPenalty', 1.2)):.3f}"
    min_chunk_len = int(settings.get("minChunkLength", 50))
    cond_prev = "true" if bool(settings.get("conditionOnPreviousChunks", True)) else "false"
    early_stop = f"{float(settings.get('earlyStopThreshold', 1.0)):.3f}"

    md = hashlib.sha256()

    def feed(part: str) -> None:
        md.update(part.encode("utf-8"))
        md.update(b"\x00")

    feed("fish_api_hosted_v1")
    feed(FISH_API_BASE_URL)
    feed(model_id)
    feed(ref_id)
    feed(fmt)
    feed(str(eff_bitrate))
    feed(eff_temp)
    feed(eff_top_p)
    feed(eff_chunk_len)
    feed(normalize_flag)
    feed(lang)
    feed(eff_latency)
    feed(str(max_new_tokens))
    feed(rep_pen)
    feed(str(min_chunk_len))
    feed(cond_prev)
    feed(early_stop)
    feed(str(len(ordered_texts)))
    for idx, txt in enumerate(ordered_texts):
        feed(f"{idx}:{sha256_hex_text(txt.strip())}")
    return md.hexdigest()


def build_modal_window_cache_key(
    tts_url: str,
    voice: str,
    bitrate_kbps: int,
    temperature: float,
    top_p: float,
    max_new_tokens: int,
    chunk_texts: list[str],
) -> str:
    """Exact port of Android TtsModalDiskCache.buildWindowCacheKey."""
    server_identity_hash = modal_service_fingerprint(tts_url)
    md = hashlib.sha256()

    def feed(part: str) -> None:
        md.update(part.encode("utf-8"))
        md.update(b"\x00")

    feed("modal_fish_s2pro_v1")
    feed(server_identity_hash)
    feed(voice.strip())
    feed(str(int(bitrate_kbps)))
    feed(f"{float(temperature):.3f}")
    feed(f"{float(top_p):.3f}")
    feed(str(int(max_new_tokens)))
    feed(str(len(chunk_texts)))
    for idx, txt in enumerate(chunk_texts):
        feed(f"{idx}:{sha256_hex_text(txt.strip())}")
    return md.hexdigest()


def is_valid_cache_key(key: str) -> bool:
    return bool(CACHE_KEY_HEX_RE.match(key or ""))
