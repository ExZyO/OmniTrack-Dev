"""Configuration loader for Oracle VM TTS worker (zero hardcoded URLs or secrets)."""

from __future__ import annotations

import os
from dataclasses import dataclass, asdict
from pathlib import Path
from typing import Any

from .cache_keys import modal_service_fingerprint, normalize_base_url


GIB = 1024 * 1024 * 1024


@dataclass
class RuntimeConfig:
    """User-tunable worker controls persisted in SQLite and adjustable from OmniTrack or CLI."""

    global_quota_bytes: int = 20 * GIB
    fish_quota_bytes: int = 15 * GIB
    modal_quota_bytes: int = 15 * GIB
    ready_retention_days: int = 14
    downloaded_retention_days: int = 7
    delete_text_on_terminal: bool = True
    fish_concurrency: int = 3
    modal_max_windows_per_job: int = 120
    modal_max_windows_per_day: int = 300
    pause_on_restart: bool = True

    def to_api_dict(self) -> dict[str, Any]:
        return {
            "globalQuotaBytes": self.global_quota_bytes,
            "fishQuotaBytes": self.fish_quota_bytes,
            "modalQuotaBytes": self.modal_quota_bytes,
            "readyRetentionDays": self.ready_retention_days,
            "downloadedRetentionDays": self.downloaded_retention_days,
            "deleteTextOnTerminal": self.delete_text_on_terminal,
            "fishConcurrency": self.fish_concurrency,
            "modalMaxWindowsPerJob": self.modal_max_windows_per_job,
            "modalMaxWindowsPerDay": self.modal_max_windows_per_day,
            "pauseOnRestart": self.pause_on_restart,
        }

    def clamped(self) -> "RuntimeConfig":
        min_quota = 256 * 1024 * 1024
        max_quota = 500 * GIB
        return RuntimeConfig(
            global_quota_bytes=max(min_quota, min(max_quota, int(self.global_quota_bytes))),
            fish_quota_bytes=max(min_quota, min(max_quota, int(self.fish_quota_bytes))),
            modal_quota_bytes=max(min_quota, min(max_quota, int(self.modal_quota_bytes))),
            ready_retention_days=max(1, min(365, int(self.ready_retention_days))),
            downloaded_retention_days=max(1, min(365, int(self.downloaded_retention_days))),
            delete_text_on_terminal=bool(self.delete_text_on_terminal),
            fish_concurrency=max(1, min(4, int(self.fish_concurrency))),
            modal_max_windows_per_job=max(1, min(1000, int(self.modal_max_windows_per_job))),
            modal_max_windows_per_day=max(1, min(5000, int(self.modal_max_windows_per_day))),
            pause_on_restart=bool(self.pause_on_restart),
        )

    @classmethod
    def from_dict(cls, data: dict[str, Any]) -> "RuntimeConfig":
        base = cls()
        return cls(
            global_quota_bytes=int(data.get("globalQuotaBytes", data.get("global_quota_bytes", base.global_quota_bytes))),
            fish_quota_bytes=int(data.get("fishQuotaBytes", data.get("fish_quota_bytes", base.fish_quota_bytes))),
            modal_quota_bytes=int(data.get("modalQuotaBytes", data.get("modal_quota_bytes", base.modal_quota_bytes))),
            ready_retention_days=int(data.get("readyRetentionDays", data.get("ready_retention_days", base.ready_retention_days))),
            downloaded_retention_days=int(data.get("downloadedRetentionDays", data.get("downloaded_retention_days", base.downloaded_retention_days))),
            delete_text_on_terminal=bool(data.get("deleteTextOnTerminal", data.get("delete_text_on_terminal", base.delete_text_on_terminal))),
            fish_concurrency=int(data.get("fishConcurrency", data.get("fish_concurrency", base.fish_concurrency))),
            modal_max_windows_per_job=int(data.get("modalMaxWindowsPerJob", data.get("modal_max_windows_per_job", base.modal_max_windows_per_job))),
            modal_max_windows_per_day=int(data.get("modalMaxWindowsPerDay", data.get("modal_max_windows_per_day", base.modal_max_windows_per_day))),
            pause_on_restart=bool(data.get("pauseOnRestart", data.get("pause_on_restart", base.pause_on_restart))),
        ).clamped()


@dataclass
class WorkerEnvConfig:
    """Process-level configuration loaded from env vars or owner-only worker.env."""

    data_dir: Path
    bind_host: str = "127.0.0.1"
    bind_port: int = 8787
    fish_api_key: str = ""
    modal_tts_url: str = ""
    modal_voices_url: str = ""
    modal_api_key: str = ""
    max_request_bytes: int = 64 * 1024 * 1024
    max_chunks_per_batch: int = 100000

    @property
    def fish_configured(self) -> bool:
        return bool(self.fish_api_key.strip())

    @property
    def modal_configured(self) -> bool:
        return bool(self.modal_tts_url.strip() and self.modal_api_key.strip())

    @property
    def modal_fingerprint(self) -> str:
        return modal_service_fingerprint(self.modal_tts_url)

    def ensure_dirs(self) -> None:
        for sub in ("config", "db", "objects/fish_api", "objects/modal_fish", "manifests", "tmp", "logs"):
            d = self.data_dir / sub
            d.mkdir(parents=True, exist_ok=True)
            try:
                os.chmod(d, 0o700)
            except OSError:
                pass


def _parse_env_file(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    if not path.is_file():
        return values
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        k = k.strip()
        v = v.strip().strip('"').strip("'")
        if k:
            values[k] = v
    return values


def load_worker_env(data_dir_override: str | Path | None = None) -> WorkerEnvConfig:
    data_dir = Path(data_dir_override or os.environ.get("VM_TTS_DATA_DIR", "./tts-worker-data")).expanduser().resolve()
    env_file = data_dir / "config" / "worker.env"
    file_vals = _parse_env_file(env_file)

    def pick(name: str, default: str = "") -> str:
        return os.environ.get(name, file_vals.get(name, default)).strip()

    cfg = WorkerEnvConfig(
        data_dir=data_dir,
        bind_host=pick("VM_TTS_BIND_HOST", "127.0.0.1"),
        bind_port=int(pick("VM_TTS_PORT", "8787") or "8787"),
        fish_api_key=pick("FISH_API_KEY", ""),
        modal_tts_url=normalize_base_url(pick("MODAL_TTS_URL", "")),
        modal_voices_url=normalize_base_url(pick("MODAL_VOICES_URL", "")),
        modal_api_key=pick("MODAL_API_KEY", ""),
    )
    cfg.ensure_dirs()
    return cfg
