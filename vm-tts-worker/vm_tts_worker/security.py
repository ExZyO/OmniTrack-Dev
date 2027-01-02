"""Per-device bearer token authentication, rate limiting, ID validation, and log redaction."""

from __future__ import annotations

import hashlib
import hmac
import json
import os
import re
import secrets
import time
from collections import deque
from dataclasses import dataclass
from pathlib import Path
from typing import Any

SAFE_ID_RE = re.compile(r"^[A-Za-z0-9_-]{4,128}$")
BEARER_RE = re.compile(r"(?i)\bBearer\s+[A-Za-z0-9._\-+/=]+")
URL_RE = re.compile(r"https?://[^\s'\"<>]+")
HEX_VOICE_RE = re.compile(r"\b[0-9a-fA-F]{32,64}\b")

PBKDF2_ITERATIONS = 120_000


def is_safe_identifier(value: str) -> bool:
    """Rejects path traversal, slashes, dots, and control characters."""
    return bool(SAFE_ID_RE.match(value or ""))


def redact_log_text(raw: str, extra_secrets: list[str] | None = None) -> str:
    if not raw:
        return ""
    out = BEARER_RE.sub("Bearer [REDACTED]", raw)
    out = URL_RE.sub("[REDACTED_URL]", out)
    if extra_secrets:
        for sec in extra_secrets:
            if sec and len(sec) >= 6:
                out = out.replace(sec, "[REDACTED_SECRET]")
    return out


@dataclass
class DevicePrincipal:
    token_id: str
    device_id: str
    label: str


class TokenStore:
    """Stores salted PBKDF2-SHA256 hashes of per-device bearer tokens in owner-only JSON."""

    def __init__(self, path: Path) -> None:
        self.path = path
        self.path.parent.mkdir(parents=True, exist_ok=True)

    def _load(self) -> list[dict[str, Any]]:
        if not self.path.is_file():
            return []
        try:
            data = json.loads(self.path.read_text(encoding="utf-8"))
            return data.get("tokens", []) if isinstance(data, dict) else []
        except Exception:
            return []

    def _save(self, records: list[dict[str, Any]]) -> None:
        tmp = self.path.with_suffix(".json.tmp")
        payload = json.dumps({"version": 1, "tokens": records}, indent=2)
        tmp.write_text(payload, encoding="utf-8")
        try:
            os.chmod(tmp, 0o600)
        except OSError:
            pass
        os.replace(tmp, self.path)
        try:
            os.chmod(self.path, 0o600)
        except OSError:
            pass

    @staticmethod
    def _hash_token(raw_token: str, salt_hex: str) -> str:
        dk = hashlib.pbkdf2_hmac(
            "sha256",
            raw_token.encode("utf-8"),
            bytes.fromhex(salt_hex),
            PBKDF2_ITERATIONS,
        )
        return dk.hex()

    def create_token(self, device_id: str, label: str = "phone-main") -> tuple[str, str]:
        if not is_safe_identifier(device_id):
            raise ValueError("device_id must be 4..128 safe characters (letters, digits, _, -)")
        raw_token = f"otvm_{secrets.token_urlsafe(32)}"
        token_id = f"tok_{secrets.token_hex(8)}"
        salt_hex = secrets.token_hex(16)
        token_hash = self._hash_token(raw_token, salt_hex)
        now = int(time.time())
        records = self._load()
        records.append(
            {
                "tokenId": token_id,
                "deviceId": device_id,
                "label": label.strip()[:64] or device_id,
                "saltHex": salt_hex,
                "hashHex": token_hash,
                "createdAt": now,
                "revoked": False,
            }
        )
        self._save(records)
        return token_id, raw_token

    def list_tokens(self) -> list[dict[str, Any]]:
        out = []
        for r in self._load():
            out.append(
                {
                    "tokenId": r.get("tokenId"),
                    "deviceId": r.get("deviceId"),
                    "label": r.get("label"),
                    "createdAt": r.get("createdAt"),
                    "revoked": bool(r.get("revoked", False)),
                }
            )
        return out

    def revoke_token(self, token_id: str) -> bool:
        records = self._load()
        changed = False
        for r in records:
            if r.get("tokenId") == token_id and not r.get("revoked", False):
                r["revoked"] = True
                r["revokedAt"] = int(time.time())
                changed = True
        if changed:
            self._save(records)
        return changed

    def authenticate(self, auth_header: str | None) -> DevicePrincipal | None:
        if not auth_header or not auth_header.startswith("Bearer "):
            return None
        candidate = auth_header[7:].strip()
        if len(candidate) < 16 or len(candidate) > 256:
            return None
        records = self._load()
        matched: DevicePrincipal | None = None
        for r in records:
            if r.get("revoked", False):
                continue
            salt = str(r.get("saltHex", ""))
            expected = str(r.get("hashHex", ""))
            if not salt or not expected:
                continue
            actual = self._hash_token(candidate, salt)
            if hmac.compare_digest(actual, expected):
                matched = DevicePrincipal(
                    token_id=str(r.get("tokenId", "")),
                    device_id=str(r.get("deviceId", "")),
                    label=str(r.get("label", "")),
                )
        return matched


class AuthFailureRateLimiter:
    """Sliding-window rate limiter blocking brute-force auth probes."""

    def __init__(self, max_failures: int = 12, window_seconds: int = 60) -> None:
        self.max_failures = max_failures
        self.window_seconds = window_seconds
        self._hits: dict[str, deque[float]] = {}

    def _prune(self, key: str, now: float) -> deque[float]:
        q = self._hits.setdefault(key, deque())
        cutoff = now - self.window_seconds
        while q and q[0] < cutoff:
            q.popleft()
        return q

    def is_blocked(self, key: str) -> bool:
        now = time.monotonic()
        q = self._prune(key, now)
        return len(q) >= self.max_failures

    def record_failure(self, key: str) -> None:
        now = time.monotonic()
        q = self._prune(key, now)
        q.append(now)

    def clear(self, key: str) -> None:
        self._hits.pop(key, None)
