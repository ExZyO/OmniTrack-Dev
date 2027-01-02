"""Spend-safe Fish Hosted API and Modal Fish provider adapters."""

from __future__ import annotations

import base64
import json
from dataclasses import dataclass
from typing import Any, Protocol

import aiohttp

from .cache_keys import (
    FISH_API_BASE_URL,
    fish_model_price_usd_per_m_bytes,
    normalize_fish_format,
    normalize_fish_language,
    normalize_fish_latency,
)


class ProviderError(Exception):
    def __init__(
        self,
        code: str,
        message: str,
        job_status: str = "FAILED",
        retry_after_sec: int | None = None,
    ) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.job_status = job_status
        self.retry_after_sec = retry_after_sec


@dataclass
class GeneratedAudioResult:
    data: bytes
    content_type: str
    fmt: str
    duration_ms: int


def is_valid_fish_container(data: bytes, fmt: str) -> bool:
    if len(data) < 4:
        return False
    norm = normalize_fish_format(fmt)
    if norm == "opus":
        return data[:4] == b"OggS"
    return data[:3] == b"ID3" or (data[0] == 0xFF and (data[1] & 0xE0) == 0xE0)


def is_valid_ogg(data: bytes) -> bool:
    return len(data) >= 4 and data[:4] == b"OggS"


class FishProvider(Protocol):
    async def synthesize_chunk(self, text: str, settings: dict[str, Any]) -> GeneratedAudioResult: ...


class ModalProvider(Protocol):
    async def synthesize_window(self, texts: list[str], settings: dict[str, Any]) -> GeneratedAudioResult: ...
    async def check_health(self) -> bool: ...


class HttpFishProvider:
    """
    Calls Fish Audio hosted `/v1/tts` strictly following spend-safety rules:
    - Always sends explicit `model` header.
    - Rejects unknown models before any network call.
    - Never performs blind POST retries on 5xx or ambiguous errors.
    """

    def __init__(self, api_key: str, base_url: str = FISH_API_BASE_URL) -> None:
        self.api_key = api_key.strip()
        self.base_url = base_url.rstrip("/")
        self._session: aiohttp.ClientSession | None = None

    def _get_session(self) -> aiohttp.ClientSession:
        if self._session is None or self._session.closed:
            self._session = aiohttp.ClientSession(
                timeout=aiohttp.ClientTimeout(total=120),
                connector=aiohttp.TCPConnector(limit=8, keepalive_timeout=30),
            )
        return self._session

    async def close(self) -> None:
        if self._session is not None and not self._session.closed:
            await self._session.close()
        self._session = None

    async def synthesize_chunk(self, text: str, settings: dict[str, Any]) -> GeneratedAudioResult:
        if not self.api_key:
            raise ProviderError("PROVIDER_NOT_CONFIGURED", "Fish API key is not configured on VM.", job_status="PAUSED")
        model_id = str(settings.get("modelId", "")).strip()
        if fish_model_price_usd_per_m_bytes(model_id) is None:
            raise ProviderError("UNKNOWN_PRICING", f"Unsupported Fish model '{model_id}'.", job_status="FAILED")

        fmt = normalize_fish_format(settings.get("format"))
        is_free = model_id == "s3-pro-free"
        is_s3 = model_id in ("s3-pro-free", "s3-pro")

        body: dict[str, Any] = {
            "text": text,
            "format": fmt,
            "normalize": bool(settings.get("normalize", True)),
            "max_new_tokens": int(settings.get("maxNewTokens", 1024)),
            "repetition_penalty": float(settings.get("repetitionPenalty", 1.2)),
            "min_chunk_length": int(settings.get("minChunkLength", 50)),
            "condition_on_previous_chunks": bool(settings.get("conditionOnPreviousChunks", True)),
            "early_stop_threshold": float(settings.get("earlyStopThreshold", 1.0)),
        }
        ref_id = str(settings.get("referenceId", "")).strip()
        if ref_id:
            body["reference_id"] = ref_id
        lang = normalize_fish_language(settings.get("language"))
        if lang:
            body["language"] = lang
        if fmt == "mp3":
            body["mp3_bitrate"] = int(settings.get("mp3Bitrate", 128))
        else:
            body["opus_bitrate"] = int(settings.get("opusBitrate", 32000))
        if not is_free:
            body["latency"] = normalize_fish_latency(settings.get("latency"))
        if not is_s3:
            body["temperature"] = float(settings.get("temperature", 0.7))
            body["top_p"] = float(settings.get("topP", 0.8))
            body["chunk_length"] = int(settings.get("chunkLength", 200))

        # Explicit model header is mandatory on EVERY Fish request.
        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
            "model": model_id,
        }
        try:
            session = self._get_session()
            async with session.post(f"{self.base_url}/v1/tts", json=body, headers=headers) as resp:
                    status = resp.status
                    if status in (401, 403):
                        raise ProviderError("PROVIDER_AUTH_FAILED", "Fish API key rejected by server.", job_status="PAUSED")
                    if status == 400:
                        raise ProviderError("VALIDATION_FAILED", "Fish API rejected chunk request settings.", job_status="FAILED")
                    if status == 429:
                        ra = resp.headers.get("Retry-After", "15")
                        retry_sec = int(ra) if ra.isdigit() else 15
                        raise ProviderError(
                            "PROVIDER_RATE_LIMITED",
                            "Fish API rate-limited; waiting before resuming.",
                            job_status="WAITING_PROVIDER",
                            retry_after_sec=max(5, min(300, retry_sec)),
                        )
                    if status >= 500:
                        # Ambiguous spend: NEVER blindly re-POST!
                        raise ProviderError(
                            "PROVIDER_UNAVAILABLE",
                            f"Fish API returned server error ({status}); paused for manual review to prevent double-spend.",
                            job_status="FAILED",
                        )
                    if status != 200:
                        raise ProviderError("PROVIDER_UNAVAILABLE", f"Unexpected Fish API status ({status}).", job_status="FAILED")
                    raw = await resp.read()
        except ProviderError:
            raise
        except aiohttp.ClientError:
            raise ProviderError("PROVIDER_UNAVAILABLE", "Network error reaching Fish API.", job_status="WAITING_NETWORK")

        if not is_valid_fish_container(raw, fmt):
            raise ProviderError("VALIDATION_FAILED", "Fish API returned invalid audio container.", job_status="FAILED")

        est_duration_ms = max(500, int((len(text) / 15.0) * 1000))
        ctype = "audio/ogg" if fmt == "opus" else "audio/mpeg"
        return GeneratedAudioResult(data=raw, content_type=ctype, fmt=fmt, duration_ms=est_duration_ms)


def validate_and_pack_modal_window(response_json: dict[str, Any], expected_texts: list[str]) -> GeneratedAudioResult:
    """
    Strictly validates a Modal `/v1/tts/batch` response (exact chunk count, unique 0..N-1 indexes,
    positive durations, valid OggS headers) and packs a portable JSON window payload that
    OmniTrack imports through its existing TtsModalDiskCache.put() write path.
    """
    if not expected_texts:
        raise ProviderError("VALIDATION_FAILED", "Empty Modal window.", job_status="FAILED")
    chunks = response_json.get("chunks")
    if not isinstance(chunks, list) or len(chunks) != len(expected_texts):
        got = len(chunks) if isinstance(chunks, list) else 0
        raise ProviderError(
            "VALIDATION_FAILED",
            f"Modal returned {got} of {len(expected_texts)} chunks — refusing partial window.",
            job_status="FAILED",
        )
    ordered: list[dict[str, Any] | None] = [None] * len(expected_texts)
    total_duration = 0
    for dto in chunks:
        if not isinstance(dto, dict):
            raise ProviderError("VALIDATION_FAILED", "Malformed Modal chunk entry.", job_status="FAILED")
        idx = dto.get("index", -1)
        if not isinstance(idx, int) or idx < 0 or idx >= len(expected_texts):
            raise ProviderError("VALIDATION_FAILED", f"Out-of-range Modal chunk index ({idx}).", job_status="FAILED")
        if ordered[idx] is not None:
            raise ProviderError("VALIDATION_FAILED", f"Duplicate Modal chunk index ({idx}).", job_status="FAILED")
        if not expected_texts[idx].strip():
            ordered[idx] = {"index": idx, "duration_ms": 0, "audio_b64": ""}
            continue
        dur = int(dto.get("duration_ms", 0))
        b64 = str(dto.get("audio_b64", "")).strip()
        if dur <= 0 or not b64:
            raise ProviderError("VALIDATION_FAILED", f"Empty audio or invalid duration for chunk {idx}.", job_status="FAILED")
        try:
            decoded = base64.b64decode(b64, validate=True)
        except Exception:
            raise ProviderError("VALIDATION_FAILED", f"Invalid base64 audio for chunk {idx}.", job_status="FAILED")
        if not is_valid_ogg(decoded):
            raise ProviderError("VALIDATION_FAILED", f"Non-OGG audio returned for chunk {idx}.", job_status="FAILED")
        total_duration += dur
        ordered[idx] = {"index": idx, "duration_ms": dur, "audio_b64": b64}

    if any(item is None for item in ordered):
        raise ProviderError("VALIDATION_FAILED", "Missing Modal chunk after validation.", job_status="FAILED")

    packed = json.dumps({"version": 1, "chunks": ordered}, separators=(",", ":")).encode("utf-8")
    return GeneratedAudioResult(
        data=packed,
        content_type="application/vnd.omnitrack.modal-window+json",
        fmt="modal_window",
        duration_ms=total_duration,
    )


class HttpModalProvider:
    """Calls self-hosted Modal Fish HTTPS `/v1/tts/batch` endpoint with strict validation."""

    def __init__(self, tts_url: str, voices_url: str, api_key: str) -> None:
        self.tts_url = tts_url.rstrip("/")
        self.voices_url = voices_url.rstrip("/")
        self.api_key = api_key.strip()

    async def check_health(self) -> bool:
        if not self.tts_url or not self.api_key:
            return False
        # Prefer CPU voices endpoint when configured so health checks NEVER wake the GPU.
        target = f"{self.voices_url}/v1/voices" if self.voices_url else ""
        if not target:
            return True
        timeout = aiohttp.ClientTimeout(total=15)
        try:
            async with aiohttp.ClientSession(timeout=timeout) as session:
                async with session.get(target, headers={"Authorization": f"Bearer {self.api_key}"}) as resp:
                    return resp.status == 200
        except Exception:
            return False

    async def synthesize_window(self, texts: list[str], settings: dict[str, Any]) -> GeneratedAudioResult:
        if not self.tts_url or not self.api_key:
            raise ProviderError("PROVIDER_NOT_CONFIGURED", "Modal Fish is not configured on VM.", job_status="PAUSED")
        voice = str(settings.get("voiceName", "")).strip()
        if not voice:
            raise ProviderError("VALIDATION_FAILED", "Modal voice name is missing in snapshot.", job_status="FAILED")
        body = {
            "voice": voice,
            "chunks": texts,
            "bitrate_kbps": int(settings.get("bitrateKbps", 32)),
            "concurrency": 32,
            "temperature": float(settings.get("temperature", 0.7)),
            "top_p": float(settings.get("topP", 0.8)),
            "max_new_tokens": int(settings.get("maxNewTokens", 1024)),
        }
        headers = {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }
        timeout = aiohttp.ClientTimeout(total=300)
        try:
            async with aiohttp.ClientSession(timeout=timeout) as session:
                async with session.post(f"{self.tts_url}/v1/tts/batch", json=body, headers=headers) as resp:
                    status = resp.status
                    if status in (401, 403):
                        raise ProviderError("PROVIDER_AUTH_FAILED", "Modal API key rejected.", job_status="PAUSED")
                    if status in (400, 404):
                        raise ProviderError("VALIDATION_FAILED", f"Modal rejected batch request ({status}).", job_status="FAILED")
                    if status in (502, 503, 504):
                        raise ProviderError(
                            "MODAL_WAKE_TIMEOUT",
                            "Modal GPU is waking up or temporarily unavailable.",
                            job_status="WAITING_PROVIDER",
                            retry_after_sec=30,
                        )
                    if status != 200:
                        raise ProviderError("PROVIDER_UNAVAILABLE", f"Modal returned HTTP {status}.", job_status="FAILED")
                    payload = await resp.json()
        except ProviderError:
            raise
        except aiohttp.ClientError:
            raise ProviderError("MODAL_WAKE_TIMEOUT", "Timed out waiting for Modal GPU.", job_status="WAITING_PROVIDER", retry_after_sec=30)

        return validate_and_pack_modal_window(payload, texts)
