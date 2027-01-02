"""SQLite WAL durable queue store, atomic audio object store, quota, retention, and restart recovery."""

from __future__ import annotations

import json
import os
import sqlite3
import threading
import time
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from .cache_keys import sha256_hex_bytes
from .config import RuntimeConfig


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


TERMINAL_STATES = {"COMPLETED", "CANCELLED", "FAILED"}
ACTIVE_PROTECTED_STATES = {"DRAFT", "ESTIMATING", "AWAITING_CONFIRMATION", "QUEUED", "RUNNING", "PAUSING", "PAUSED", "WAITING_NETWORK", "WAITING_PROVIDER", "WAITING_STORAGE", "DOWNLOADING"}


class WorkerStorage:
    """Thread-safe SQLite + atomic filesystem object store for VM TTS jobs."""

    def __init__(self, data_dir: Path) -> None:
        self.data_dir = data_dir
        self.db_path = data_dir / "db" / "worker.sqlite"
        self.objects_dir = data_dir / "objects"
        self.tmp_dir = data_dir / "tmp"
        self._lock = threading.RLock()
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self.tmp_dir.mkdir(parents=True, exist_ok=True)
        (self.objects_dir / "fish_api").mkdir(parents=True, exist_ok=True)
        (self.objects_dir / "modal_fish").mkdir(parents=True, exist_ok=True)
        self._conn = sqlite3.connect(str(self.db_path), check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        self._init_schema()

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    def _init_schema(self) -> None:
        with self._lock:
            cur = self._conn.cursor()
            cur.execute("PRAGMA journal_mode=WAL")
            cur.execute("PRAGMA synchronous=NORMAL")
            cur.execute("PRAGMA foreign_keys=ON")
            cur.executescript(
                """
                CREATE TABLE IF NOT EXISTS runtime_config (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    config_json TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );
                CREATE TABLE IF NOT EXISTS idempotency_keys (
                    device_id TEXT NOT NULL,
                    idem_key TEXT NOT NULL,
                    batch_id TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    PRIMARY KEY (device_id, idem_key)
                );
                CREATE TABLE IF NOT EXISTS batches (
                    batch_id TEXT PRIMARY KEY,
                    device_id TEXT NOT NULL,
                    engine TEXT NOT NULL,
                    status TEXT NOT NULL,
                    pin_completed_audio INTEGER NOT NULL DEFAULT 1,
                    download_options_json TEXT NOT NULL DEFAULT '{}',
                    confirmed_uncached_chunks INTEGER NOT NULL DEFAULT 0,
                    confirmed_utf8_bytes INTEGER NOT NULL DEFAULT 0,
                    confirmed_cost_usd REAL NOT NULL DEFAULT 0.0,
                    actual_cost_usd REAL NOT NULL DEFAULT 0.0,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );
                CREATE TABLE IF NOT EXISTS book_jobs (
                    job_id TEXT PRIMARY KEY,
                    batch_id TEXT,
                    device_id TEXT NOT NULL,
                    engine TEXT NOT NULL,
                    book_id TEXT NOT NULL,
                    book_title TEXT NOT NULL,
                    scope_label TEXT NOT NULL,
                    voice_display TEXT NOT NULL,
                    settings_json TEXT NOT NULL,
                    status TEXT NOT NULL,
                    priority INTEGER NOT NULL DEFAULT 0,
                    total_chapters INTEGER NOT NULL DEFAULT 0,
                    total_chunks INTEGER NOT NULL DEFAULT 0,
                    confirmed_uncached_chunks INTEGER NOT NULL DEFAULT 0,
                    generated_uncached_chunks INTEGER NOT NULL DEFAULT 0,
                    confirmed_cost_usd REAL NOT NULL DEFAULT 0.0,
                    pin_completed_audio INTEGER NOT NULL DEFAULT 1,
                    current_chapter_title TEXT NOT NULL DEFAULT '',
                    error_code TEXT,
                    error_message TEXT,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    FOREIGN KEY (batch_id) REFERENCES batches(batch_id)
                );
                CREATE INDEX IF NOT EXISTS idx_book_jobs_device ON book_jobs(device_id, status);
                CREATE TABLE IF NOT EXISTS audio_objects (
                    audio_object_id TEXT PRIMARY KEY,
                    engine TEXT NOT NULL,
                    cache_key TEXT NOT NULL,
                    storage_rel_path TEXT NOT NULL,
                    bytes INTEGER NOT NULL,
                    sha256 TEXT NOT NULL,
                    content_type TEXT NOT NULL,
                    duration_ms INTEGER NOT NULL DEFAULT 0,
                    format TEXT NOT NULL DEFAULT 'opus',
                    created_at_epoch INTEGER NOT NULL,
                    last_downloaded_epoch INTEGER,
                    pinned_on_vm INTEGER NOT NULL DEFAULT 0,
                    reference_count INTEGER NOT NULL DEFAULT 0,
                    UNIQUE(engine, cache_key)
                );
                CREATE INDEX IF NOT EXISTS idx_audio_objects_key ON audio_objects(engine, cache_key);
                CREATE TABLE IF NOT EXISTS chunk_tasks (
                    chunk_task_id TEXT PRIMARY KEY,
                    job_id TEXT NOT NULL,
                    chapter_id TEXT NOT NULL,
                    chapter_index INTEGER NOT NULL,
                    chapter_title TEXT NOT NULL,
                    part_index INTEGER NOT NULL,
                    total_parts INTEGER NOT NULL,
                    unit_kind TEXT NOT NULL,
                    cache_key TEXT NOT NULL,
                    text_hash TEXT NOT NULL,
                    text_payload TEXT NOT NULL DEFAULT '',
                    batch_texts_json TEXT NOT NULL DEFAULT '[]',
                    status TEXT NOT NULL,
                    attempt_count INTEGER NOT NULL DEFAULT 0,
                    audio_object_id TEXT,
                    imported_on_phone INTEGER NOT NULL DEFAULT 0,
                    error_code TEXT,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    FOREIGN KEY (job_id) REFERENCES book_jobs(job_id)
                );
                CREATE INDEX IF NOT EXISTS idx_chunk_tasks_job ON chunk_tasks(job_id, status, chapter_index, part_index);
                CREATE INDEX IF NOT EXISTS idx_chunk_tasks_key ON chunk_tasks(cache_key);
                CREATE TABLE IF NOT EXISTS daily_modal_usage (
                    utc_day TEXT PRIMARY KEY,
                    windows_generated INTEGER NOT NULL DEFAULT 0
                );
                CREATE TABLE IF NOT EXISTS audit_log (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    ts TEXT NOT NULL,
                    device_id TEXT,
                    event TEXT NOT NULL,
                    detail TEXT NOT NULL DEFAULT ''
                );
                """
            )
            self._conn.commit()

    def record_audit(self, event: str, device_id: str | None = None, detail: str = "") -> None:
        with self._lock:
            self._conn.execute(
                "INSERT INTO audit_log (ts, device_id, event, detail) VALUES (?, ?, ?, ?)",
                (utc_now_iso(), device_id, event, detail[:240]),
            )
            self._conn.commit()

    def get_runtime_config(self) -> RuntimeConfig:
        with self._lock:
            row = self._conn.execute("SELECT config_json FROM runtime_config WHERE id = 1").fetchone()
            if not row:
                return RuntimeConfig()
            try:
                return RuntimeConfig.from_dict(json.loads(row["config_json"]))
            except Exception:
                return RuntimeConfig()

    def update_runtime_config(self, patch: dict[str, Any]) -> RuntimeConfig:
        with self._lock:
            cur = self.get_runtime_config().to_api_dict()
            cur.update(patch)
            updated = RuntimeConfig.from_dict(cur)
            self._conn.execute(
                """
                INSERT INTO runtime_config (id, config_json, updated_at) VALUES (1, ?, ?)
                ON CONFLICT(id) DO UPDATE SET config_json = excluded.config_json, updated_at = excluded.updated_at
                """,
                (json.dumps(updated.to_api_dict()), utc_now_iso()),
            )
            self._conn.commit()
            return updated

    def recover_on_restart(self) -> int:
        """Spend-safe crash/restart recovery: RUNNING/PAUSING jobs come back PAUSED."""
        with self._lock:
            cfg = self.get_runtime_config()
            now = utc_now_iso()
            # Clean orphan tmp files older than 24h
            cutoff = time.time() - 86400
            for f in self.tmp_dir.glob("*.part"):
                try:
                    if f.stat().st_mtime < cutoff:
                        f.unlink()
                except OSError:
                    pass

            rows = self._conn.execute(
                "SELECT job_id, batch_id FROM book_jobs WHERE status IN ('RUNNING', 'PAUSING')"
            ).fetchall()
            target_status = "PAUSED" if cfg.pause_on_restart else "QUEUED"
            for r in rows:
                self._conn.execute(
                    """
                    UPDATE chunk_tasks SET status = 'QUEUED', updated_at = ?
                    WHERE job_id = ? AND status = 'RUNNING'
                    """,
                    (now, r["job_id"]),
                )
                self._conn.execute(
                    """
                    UPDATE book_jobs
                    SET status = ?, error_code = 'WORKER_RESTARTED',
                        error_message = 'Worker restarted — tap Resume to continue',
                        updated_at = ?
                    WHERE job_id = ?
                    """,
                    (target_status, now, r["job_id"]),
                )
                if r["batch_id"]:
                    self._recompute_batch_status_locked(r["batch_id"])
            self._conn.commit()
            if rows:
                self.record_audit("WORKER_RESTART_RECOVERY", detail=f"paused={len(rows)}")
            return len(rows)

    def get_storage_snapshot(self) -> dict[str, int]:
        with self._lock:
            cfg = self.get_runtime_config()
            rows = self._conn.execute(
                "SELECT engine, COALESCE(SUM(bytes), 0) AS total FROM audio_objects GROUP BY engine"
            ).fetchall()
            by_engine = {r["engine"]: int(r["total"]) for r in rows}
            fish_used = by_engine.get("FISH_API", 0)
            modal_used = by_engine.get("MODAL_FISH", 0)
            total_used = fish_used + modal_used
            free_quota = max(0, cfg.global_quota_bytes - total_used)
            return {
                "usedBytes": total_used,
                "quotaBytes": cfg.global_quota_bytes,
                "freeBytes": free_quota,
                "fishUsedBytes": fish_used,
                "modalUsedBytes": modal_used,
            }

    def has_quota_for(self, engine: str, estimated_bytes: int) -> bool:
        with self._lock:
            cfg = self.get_runtime_config()
            snap = self.get_storage_snapshot()
            if snap["usedBytes"] + estimated_bytes > cfg.global_quota_bytes:
                return False
            if engine == "FISH_API" and snap["fishUsedBytes"] + estimated_bytes > cfg.fish_quota_bytes:
                return False
            if engine == "MODAL_FISH" and snap["modalUsedBytes"] + estimated_bytes > cfg.modal_quota_bytes:
                return False
            return True

    def find_existing_cache_keys(self, engine: str, keys: list[str]) -> set[str]:
        if not keys:
            return set()
        with self._lock:
            found: set[str] = set()
            for i in range(0, len(keys), 250):
                chunk = keys[i : i + 250]
                placeholders = ",".join("?" for _ in chunk)
                rows = self._conn.execute(
                    f"SELECT cache_key, storage_rel_path FROM audio_objects WHERE engine = ? AND cache_key IN ({placeholders})",
                    [engine, *chunk],
                ).fetchall()
                for r in rows:
                    if (self.objects_dir / r["storage_rel_path"]).is_file():
                        found.add(r["cache_key"])
            return found

    def get_audio_object_by_key(self, engine: str, cache_key: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM audio_objects WHERE engine = ? AND cache_key = ?",
                (engine, cache_key),
            ).fetchone()
            if not row:
                return None
            obj = dict(row)
            if not (self.objects_dir / obj["storage_rel_path"]).is_file():
                return None
            return obj

    def get_audio_object_for_device(self, audio_object_id: str, device_id: str) -> tuple[dict[str, Any], Path] | None:
        with self._lock:
            row = self._conn.execute(
                """
                SELECT ao.* FROM audio_objects ao
                WHERE ao.audio_object_id = ?
                  AND EXISTS (
                      SELECT 1 FROM chunk_tasks ct
                      JOIN book_jobs bj ON bj.job_id = ct.job_id
                      WHERE ct.audio_object_id = ao.audio_object_id
                        AND bj.device_id = ?
                  )
                """,
                (audio_object_id, device_id),
            ).fetchone()
            if not row:
                return None
            obj = dict(row)
            path = self.objects_dir / obj["storage_rel_path"]
            if not path.is_file():
                return None
            return obj, path

    def store_audio_object(
        self,
        engine: str,
        cache_key: str,
        data: bytes,
        content_type: str,
        fmt: str,
        duration_ms: int,
    ) -> dict[str, Any]:
        """Atomically writes object to tmp, hashes, fsyncs, renames, then records in SQLite."""
        with self._lock:
            existing = self.get_audio_object_by_key(engine, cache_key)
            if existing is not None:
                return existing
            obj_id = f"aud_{uuid.uuid4().hex}"
            digest = sha256_hex_bytes(data)
            subdir = "fish_api" if engine == "FISH_API" else "modal_fish"
            rel_path = f"{subdir}/{digest[:2]}/{obj_id}.bin"
            dst = self.objects_dir / rel_path
            dst.parent.mkdir(parents=True, exist_ok=True)
            tmp = self.tmp_dir / f"{obj_id}.part"
            with open(tmp, "wb") as f:
                f.write(data)
                f.flush()
                os.fsync(f.fileno())
            os.replace(tmp, dst)
            now_epoch = int(time.time())
            self._conn.execute(
                """
                INSERT INTO audio_objects (
                    audio_object_id, engine, cache_key, storage_rel_path, bytes, sha256,
                    content_type, duration_ms, format, created_at_epoch, reference_count
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)
                """,
                (obj_id, engine, cache_key, rel_path, len(data), digest, content_type, int(duration_ms), fmt, now_epoch),
            )
            self._conn.commit()
            return self.get_audio_object_by_key(engine, cache_key)  # type: ignore[return-value]

    def get_idempotent_batch(self, device_id: str, idem_key: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT batch_id FROM idempotency_keys WHERE device_id = ? AND idem_key = ?",
                (device_id, idem_key),
            ).fetchone()
            if not row:
                return None
            return self.get_batch_summary(row["batch_id"], device_id)

    def create_batch(
        self,
        device_id: str,
        idem_key: str | None,
        engine: str,
        pin_completed_audio: bool,
        download_options: dict[str, Any],
        confirmed_uncached_chunks: int,
        confirmed_utf8_bytes: int,
        confirmed_cost_usd: float,
        draft: bool,
        books: list[dict[str, Any]],
    ) -> dict[str, Any]:
        with self._lock:
            now = utc_now_iso()
            batch_id = f"bat_{uuid.uuid4().hex}"
            initial_status = "DRAFT" if draft else "QUEUED"
            self._conn.execute(
                """
                INSERT INTO batches (
                    batch_id, device_id, engine, status, pin_completed_audio,
                    download_options_json, confirmed_uncached_chunks, confirmed_utf8_bytes,
                    confirmed_cost_usd, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    batch_id,
                    device_id,
                    engine,
                    initial_status,
                    1 if pin_completed_audio else 0,
                    json.dumps(download_options),
                    int(confirmed_uncached_chunks),
                    int(confirmed_utf8_bytes),
                    float(confirmed_cost_usd),
                    now,
                    now,
                ),
            )
            if idem_key:
                self._conn.execute(
                    "INSERT INTO idempotency_keys (device_id, idem_key, batch_id, created_at) VALUES (?, ?, ?, ?)",
                    (device_id, idem_key, batch_id, now),
                )
            for idx, book in enumerate(books):
                self._insert_book_job_locked(
                    batch_id=batch_id,
                    device_id=device_id,
                    engine=engine,
                    pin_completed_audio=pin_completed_audio,
                    confirmed_uncached_chunks=confirmed_uncached_chunks,
                    confirmed_cost_usd=confirmed_cost_usd,
                    initial_status=initial_status,
                    priority=max(0, 100 - idx),
                    book=book,
                    now=now,
                )
            self._recompute_batch_status_locked(batch_id)
            self._conn.commit()
            self.record_audit("BATCH_CREATED", device_id=device_id, detail=f"{batch_id} engine={engine} books={len(books)}")
            return self.get_batch_summary(batch_id, device_id)  # type: ignore[return-value]

    def append_book_to_draft_batch(self, batch_id: str, device_id: str, book: dict[str, Any]) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM batches WHERE batch_id = ? AND device_id = ?",
                (batch_id, device_id),
            ).fetchone()
            if not row or row["status"] != "DRAFT":
                return None
            count = self._conn.execute("SELECT COUNT(*) FROM book_jobs WHERE batch_id = ?", (batch_id,)).fetchone()[0]
            self._insert_book_job_locked(
                batch_id=batch_id,
                device_id=device_id,
                engine=row["engine"],
                pin_completed_audio=bool(row["pin_completed_audio"]),
                confirmed_uncached_chunks=int(row["confirmed_uncached_chunks"]),
                confirmed_cost_usd=float(row["confirmed_cost_usd"]),
                initial_status="DRAFT",
                priority=max(0, 100 - int(count)),
                book=book,
                now=utc_now_iso(),
            )
            self._conn.commit()
            return self.get_batch_summary(batch_id, device_id)

    def start_draft_batch(
        self,
        batch_id: str,
        device_id: str,
        confirmed_uncached_chunks: int,
        confirmed_utf8_bytes: int,
        confirmed_cost_usd: float,
    ) -> tuple[dict[str, Any] | None, str | None]:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM batches WHERE batch_id = ? AND device_id = ?",
                (batch_id, device_id),
            ).fetchone()
            if not row or row["status"] != "DRAFT":
                return None, "JOB_NOT_FOUND"
            engine = row["engine"]
            queued_rows = self._conn.execute(
                """
                SELECT DISTINCT ct.cache_key FROM chunk_tasks ct
                JOIN book_jobs bj ON bj.job_id = ct.job_id
                WHERE bj.batch_id = ? AND ct.status = 'QUEUED'
                """,
                (batch_id,),
            ).fetchall()
            unique_missing_keys = [r["cache_key"] for r in queued_rows]
            already_on_vm = self.find_existing_cache_keys(engine, unique_missing_keys)
            missing_count = sum(1 for k in unique_missing_keys if k not in already_on_vm)
            if missing_count > confirmed_uncached_chunks:
                return None, f"CONFIRMATION_REQUIRED:Uncached work ({missing_count}) exceeds confirmed amount ({confirmed_uncached_chunks})."
            if missing_count > 0:
                est_disk = missing_count * (256 * 1024 if engine == "FISH_API" else 2 * 1024 * 1024)
                if not self.has_quota_for(engine, est_disk):
                    return None, "STORAGE_QUOTA_EXCEEDED:VM TTS storage quota would be exceeded."
            now = utc_now_iso()
            self._conn.execute(
                """
                UPDATE batches
                SET status = 'QUEUED', confirmed_uncached_chunks = ?, confirmed_utf8_bytes = ?,
                    confirmed_cost_usd = ?, updated_at = ?
                WHERE batch_id = ?
                """,
                (confirmed_uncached_chunks, confirmed_utf8_bytes, confirmed_cost_usd, now, batch_id),
            )
            self._conn.execute(
                """
                UPDATE book_jobs
                SET status = 'QUEUED', confirmed_uncached_chunks = ?, confirmed_cost_usd = ?, updated_at = ?
                WHERE batch_id = ? AND status = 'DRAFT'
                """,
                (confirmed_uncached_chunks, confirmed_cost_usd, now, batch_id),
            )
            job_rows = self._conn.execute("SELECT job_id FROM book_jobs WHERE batch_id = ?", (batch_id,)).fetchall()
            for jr in job_rows:
                self._finalize_job_if_done_locked(jr["job_id"])
            self._recompute_batch_status_locked(batch_id)
            self._conn.commit()
            return self.get_batch_summary(batch_id, device_id), None

    def can_spend_uncached_for_job(self, job_id: str) -> bool:
        """Enforces both job-level and batch-wide confirmed uncached ceilings."""
        with self._lock:
            row = self._conn.execute(
                "SELECT batch_id, generated_uncached_chunks, confirmed_uncached_chunks FROM book_jobs WHERE job_id = ?",
                (job_id,),
            ).fetchone()
            if not row:
                return False
            if int(row["generated_uncached_chunks"]) >= int(row["confirmed_uncached_chunks"]):
                return False
            batch_id = row["batch_id"]
            if batch_id:
                b = self._conn.execute(
                    "SELECT confirmed_uncached_chunks FROM batches WHERE batch_id = ?",
                    (batch_id,),
                ).fetchone()
                if b:
                    spent = self._conn.execute(
                        "SELECT COALESCE(SUM(generated_uncached_chunks), 0) FROM book_jobs WHERE batch_id = ?",
                        (batch_id,),
                    ).fetchone()[0]
                    if int(spent) >= int(b["confirmed_uncached_chunks"]):
                        return False
            return True

    def _insert_book_job_locked(
        self,
        batch_id: str,
        device_id: str,
        engine: str,
        pin_completed_audio: bool,
        confirmed_uncached_chunks: int,
        confirmed_cost_usd: float,
        initial_status: str,
        priority: int,
        book: dict[str, Any],
        now: str,
    ) -> str:
        job_id = f"job_{uuid.uuid4().hex}"
        chapters = book.get("chapters", [])
        total_chunks = sum(len(ch.get("chunks", [])) for ch in chapters)
        first_ch_title = chapters[0].get("chapterTitle", "") if chapters else ""
        self._conn.execute(
            """
            INSERT INTO book_jobs (
                job_id, batch_id, device_id, engine, book_id, book_title, scope_label,
                voice_display, settings_json, status, priority, total_chapters, total_chunks,
                confirmed_uncached_chunks, confirmed_cost_usd, pin_completed_audio,
                current_chapter_title, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                job_id,
                batch_id,
                device_id,
                engine,
                str(book.get("bookId", "")),
                str(book.get("bookTitle", "Book")),
                str(book.get("scopeLabel", "Selected chapters")),
                str(book.get("voiceDisplay", "Voice")),
                json.dumps(book.get("settingsSnapshot", {})),
                initial_status,
                priority,
                len(chapters),
                total_chunks,
                int(confirmed_uncached_chunks),
                float(confirmed_cost_usd),
                1 if pin_completed_audio else 0,
                first_ch_title,
                now,
                now,
            ),
        )
        all_ready = total_chunks > 0
        any_needs_download = False
        for ch in chapters:
            ch_id = str(ch.get("chapterId", ""))
            ch_idx = int(ch.get("chapterIndex", 0))
            ch_title = str(ch.get("chapterTitle", f"Chapter {ch_idx + 1}"))
            for item in ch.get("chunks", []):
                ck = str(item.get("cacheKey", ""))
                already_phone = bool(item.get("alreadyCachedOnPhone", False))
                existing_obj = self.get_audio_object_by_key(engine, ck)
                if already_phone:
                    st = "SKIPPED_CACHED"
                    obj_id = existing_obj["audio_object_id"] if existing_obj else None
                    imported = 1
                elif existing_obj is not None:
                    st = "COMPLETED"
                    obj_id = existing_obj["audio_object_id"]
                    imported = 0
                    any_needs_download = True
                    self._conn.execute(
                        "UPDATE audio_objects SET reference_count = reference_count + 1 WHERE audio_object_id = ?",
                        (obj_id,),
                    )
                else:
                    st = "QUEUED"
                    obj_id = None
                    imported = 0
                    all_ready = False
                self._conn.execute(
                    """
                    INSERT INTO chunk_tasks (
                        chunk_task_id, job_id, chapter_id, chapter_index, chapter_title,
                        part_index, total_parts, unit_kind, cache_key, text_hash,
                        text_payload, batch_texts_json, status, audio_object_id,
                        imported_on_phone, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        f"chk_{uuid.uuid4().hex}",
                        job_id,
                        ch_id,
                        ch_idx,
                        ch_title,
                        int(item.get("partIndex", 0)),
                        int(item.get("totalParts", 1)),
                        str(item.get("unitKind", "FISH_CHUNK")),
                        ck,
                        str(item.get("textSha256", "")),
                        "" if st in ("SKIPPED_CACHED", "COMPLETED") else str(item.get("text", "")),
                        "[]" if st in ("SKIPPED_CACHED", "COMPLETED") else json.dumps(item.get("batchTexts", [])),
                        st,
                        obj_id,
                        imported,
                        now,
                        now,
                    ),
                )
        if initial_status != "DRAFT" and all_ready:
            final_st = "DOWNLOAD_READY" if any_needs_download else "COMPLETED"
            self._conn.execute(
                "UPDATE book_jobs SET status = ?, updated_at = ? WHERE job_id = ?",
                (final_st, now, job_id),
            )
        return job_id

    def get_batch_summary(self, batch_id: str, device_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM batches WHERE batch_id = ? AND device_id = ?",
                (batch_id, device_id),
            ).fetchone()
            if not row:
                return None
            job_rows = self._conn.execute(
                "SELECT job_id FROM book_jobs WHERE batch_id = ? ORDER BY priority DESC, created_at ASC",
                (batch_id,),
            ).fetchall()
            jobs = [self.get_job_summary(r["job_id"], device_id) for r in job_rows]
            jobs = [j for j in jobs if j is not None]
            return {
                "batchId": row["batch_id"],
                "engine": row["engine"],
                "status": row["status"],
                "totalBooks": len(jobs),
                "totalChapters": sum(j["totalChapters"] for j in jobs),
                "totalChunks": sum(j["totalChunks"] for j in jobs),
                "completedChunks": sum(j["completedChunks"] for j in jobs),
                "cachedChunks": sum(j["skippedCachedChunks"] for j in jobs),
                "failedChunks": sum(j["failedChunks"] for j in jobs),
                "estimatedCostUsd": float(row["confirmed_cost_usd"]),
                "pinCompletedAudio": bool(row["pin_completed_audio"]),
                "createdAt": row["created_at"],
                "updatedAt": row["updated_at"],
                "jobs": jobs,
            }

    def list_batches(self, device_id: str, status_filter: set[str] | None = None) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT batch_id FROM batches WHERE device_id = ? ORDER BY created_at DESC LIMIT 50",
                (device_id,),
            ).fetchall()
            out = []
            for r in rows:
                s = self.get_batch_summary(r["batch_id"], device_id)
                if s is None:
                    continue
                if status_filter and s["status"] not in status_filter:
                    continue
                out.append(s)
            return out

    def get_job_summary(self, job_id: str, device_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM book_jobs WHERE job_id = ? AND device_id = ?",
                (job_id, device_id),
            ).fetchone()
            if not row:
                return None
            stats = self._conn.execute(
                """
                SELECT
                    COUNT(*) AS total,
                    SUM(CASE WHEN status IN ('COMPLETED', 'SKIPPED_CACHED') THEN 1 ELSE 0 END) AS done,
                    SUM(CASE WHEN status = 'SKIPPED_CACHED' THEN 1 ELSE 0 END) AS skipped,
                    SUM(CASE WHEN status = 'FAILED' THEN 1 ELSE 0 END) AS failed,
                    SUM(CASE WHEN status = 'RUNNING' THEN 1 ELSE 0 END) AS running,
                    SUM(CASE WHEN imported_on_phone = 1 THEN 1 ELSE 0 END) AS imported,
                    SUM(CASE WHEN status = 'COMPLETED' AND imported_on_phone = 0 AND audio_object_id IS NOT NULL THEN 1 ELSE 0 END) AS ready_dl
                FROM chunk_tasks WHERE job_id = ?
                """,
                (job_id,),
            ).fetchone()
            ch_done = self._conn.execute(
                """
                SELECT COUNT(*) FROM (
                    SELECT chapter_index,
                           SUM(CASE WHEN status NOT IN ('COMPLETED', 'SKIPPED_CACHED') THEN 1 ELSE 0 END) AS pending
                    FROM chunk_tasks WHERE job_id = ? GROUP BY chapter_index
                ) WHERE pending = 0
                """,
                (job_id,),
            ).fetchone()[0]
            vm_bytes = self._conn.execute(
                """
                SELECT COALESCE(SUM(ao.bytes), 0)
                FROM (SELECT DISTINCT audio_object_id FROM chunk_tasks WHERE job_id = ? AND audio_object_id IS NOT NULL) t
                JOIN audio_objects ao ON ao.audio_object_id = t.audio_object_id
                """,
                (job_id,),
            ).fetchone()[0]
            total = int(stats["total"] or 0)
            done = int(stats["done"] or 0)
            imported = int(stats["imported"] or 0)
            ready_dl = int(stats["ready_dl"] or 0)
            if total > 0 and imported >= total:
                dl_state = "IMPORTED"
            elif ready_dl > 0:
                dl_state = "READY"
            elif row["status"] == "DOWNLOADING":
                dl_state = "DOWNLOADING"
            else:
                dl_state = "WAITING"
            return {
                "jobId": row["job_id"],
                "batchId": row["batch_id"],
                "engine": row["engine"],
                "bookId": row["book_id"],
                "bookTitle": row["book_title"],
                "scopeLabel": row["scope_label"],
                "voiceDisplay": row["voice_display"],
                "status": row["status"],
                "priority": int(row["priority"]),
                "totalChapters": int(row["total_chapters"]),
                "completedChapters": int(ch_done or 0),
                "totalChunks": total,
                "completedChunks": done,
                "skippedCachedChunks": int(stats["skipped"] or 0),
                "importedChunks": imported,
                "failedChunks": int(stats["failed"] or 0),
                "runningChunks": int(stats["running"] or 0),
                "confirmedUncachedChunks": int(row["confirmed_uncached_chunks"]),
                "confirmedEstimatedCostUsd": float(row["confirmed_cost_usd"]),
                "currentChapterTitle": row["current_chapter_title"],
                "pinCompletedAudio": bool(row["pin_completed_audio"]),
                "errorCode": row["error_code"],
                "errorMessage": row["error_message"],
                "downloadState": dl_state,
                "vmAudioBytes": int(vm_bytes or 0),
                "createdAt": row["created_at"],
                "updatedAt": row["updated_at"],
            }

    def get_queue_counts(self, device_id: str) -> dict[str, int]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT status, COUNT(*) AS cnt FROM book_jobs WHERE device_id = ? GROUP BY status",
                (device_id,),
            ).fetchall()
            m = {r["status"]: int(r["cnt"]) for r in rows}
            return {
                "queuedJobs": m.get("QUEUED", 0),
                "runningJobs": m.get("RUNNING", 0),
                "pausedJobs": m.get("PAUSED", 0) + m.get("WAITING_PROVIDER", 0) + m.get("WAITING_STORAGE", 0) + m.get("WAITING_NETWORK", 0),
                "readyJobs": m.get("DOWNLOAD_READY", 0),
            }

    def update_job_status(
        self,
        job_id: str,
        status: str,
        error_code: str | None = None,
        error_message: str | None = None,
        current_chapter_title: str | None = None,
    ) -> None:
        with self._lock:
            now = utc_now_iso()
            row = self._conn.execute("SELECT batch_id, current_chapter_title FROM book_jobs WHERE job_id = ?", (job_id,)).fetchone()
            if not row:
                return
            ch_title = current_chapter_title if current_chapter_title is not None else row["current_chapter_title"]
            self._conn.execute(
                """
                UPDATE book_jobs
                SET status = ?, error_code = ?, error_message = ?, current_chapter_title = ?, updated_at = ?
                WHERE job_id = ?
                """,
                (status, error_code, error_message, ch_title, now, job_id),
            )
            if status in ("COMPLETED", "CANCELLED") and self.get_runtime_config().delete_text_on_terminal:
                self._conn.execute(
                    "UPDATE chunk_tasks SET text_payload = '', batch_texts_json = '[]' WHERE job_id = ?",
                    (job_id,),
                )
            if row["batch_id"]:
                self._recompute_batch_status_locked(row["batch_id"])
            self._conn.commit()

    def _recompute_batch_status_locked(self, batch_id: str) -> None:
        rows = self._conn.execute("SELECT status FROM book_jobs WHERE batch_id = ?", (batch_id,)).fetchall()
        if not rows:
            return
        statuses = [r["status"] for r in rows]
        if any(s == "RUNNING" for s in statuses):
            agg = "RUNNING"
        elif any(s == "PAUSING" for s in statuses):
            agg = "PAUSING"
        elif any(s == "QUEUED" for s in statuses):
            agg = "QUEUED"
        elif any(s == "DOWNLOAD_READY" for s in statuses):
            agg = "DOWNLOAD_READY"
        elif any(s in ("PAUSED", "WAITING_PROVIDER", "WAITING_STORAGE", "WAITING_NETWORK") for s in statuses):
            agg = "PAUSED"
        elif all(s == "COMPLETED" for s in statuses):
            agg = "COMPLETED"
        elif all(s == "CANCELLED" for s in statuses):
            agg = "CANCELLED"
        elif any(s == "FAILED" for s in statuses):
            agg = "FAILED"
        else:
            agg = statuses[0]
        self._conn.execute(
            "UPDATE batches SET status = ?, updated_at = ? WHERE batch_id = ?",
            (agg, utc_now_iso(), batch_id),
        )

    def pause_job(self, job_id: str, device_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute("SELECT status, batch_id FROM book_jobs WHERE job_id = ? AND device_id = ?", (job_id, device_id)).fetchone()
            if not row:
                return None
            if row["status"] in TERMINAL_STATES:
                return self.get_job_summary(job_id, device_id)
            running_tasks = int(
                self._conn.execute(
                    "SELECT COUNT(*) FROM chunk_tasks WHERE job_id = ? AND status = 'RUNNING'",
                    (job_id,),
                ).fetchone()[0]
                or 0
            )
            next_st = "PAUSING" if (row["status"] in ("RUNNING", "PAUSING") and running_tasks > 0) else "PAUSED"
            self.update_job_status(job_id, next_st, None, "Paused by user")
            self.record_audit("JOB_PAUSED", device_id=device_id, detail=f"{job_id}:{next_st}")
            return self.get_job_summary(job_id, device_id)

    def reconcile_stalled_pausing_jobs(self) -> int:
        """Ensures any PAUSING job with zero in-flight RUNNING chunks settles immediately to PAUSED."""
        with self._lock:
            rows = self._conn.execute(
                """
                SELECT bj.job_id FROM book_jobs bj
                WHERE bj.status = 'PAUSING'
                  AND NOT EXISTS (
                      SELECT 1 FROM chunk_tasks ct
                      WHERE ct.job_id = bj.job_id AND ct.status = 'RUNNING'
                  )
                """
            ).fetchall()
            for r in rows:
                self.update_job_status(r["job_id"], "PAUSED", None, "Paused by user")
            return len(rows)

    def requeue_waiting_provider_jobs(self, engine: str) -> int:
        """Auto-resumes transient 429 WAITING_PROVIDER jobs after shared engine cooldown ends."""
        with self._lock:
            rows = self._conn.execute(
                "SELECT job_id FROM book_jobs WHERE engine = ? AND status = 'WAITING_PROVIDER'",
                (engine,),
            ).fetchall()
            for r in rows:
                self.update_job_status(r["job_id"], "QUEUED", None, None)
            return len(rows)

    def resume_job(self, job_id: str, device_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute("SELECT status FROM book_jobs WHERE job_id = ? AND device_id = ?", (job_id, device_id)).fetchone()
            if not row:
                return None
            if row["status"] in ("PAUSED", "PAUSING", "WAITING_PROVIDER", "WAITING_STORAGE", "WAITING_NETWORK"):
                self.update_job_status(job_id, "QUEUED", None, None)
                self.record_audit("JOB_RESUMED", device_id=device_id, detail=job_id)
            return self.get_job_summary(job_id, device_id)

    def retry_job(self, job_id: str, device_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute("SELECT status FROM book_jobs WHERE job_id = ? AND device_id = ?", (job_id, device_id)).fetchone()
            if not row:
                return None
            if row["status"] == "FAILED":
                now = utc_now_iso()
                self._conn.execute(
                    "UPDATE chunk_tasks SET status = 'QUEUED', error_code = NULL, updated_at = ? WHERE job_id = ? AND status = 'FAILED'",
                    (now, job_id),
                )
                self.update_job_status(job_id, "QUEUED", None, None)
                self.record_audit("JOB_RETRIED", device_id=device_id, detail=job_id)
            return self.get_job_summary(job_id, device_id)

    def cancel_job(self, job_id: str, device_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute("SELECT status FROM book_jobs WHERE job_id = ? AND device_id = ?", (job_id, device_id)).fetchone()
            if not row:
                return None
            if row["status"] not in TERMINAL_STATES:
                now = utc_now_iso()
                self._conn.execute(
                    "UPDATE chunk_tasks SET status = 'CANCELLED', updated_at = ? WHERE job_id = ? AND status IN ('QUEUED', 'RUNNING')",
                    (now, job_id),
                )
                self.update_job_status(job_id, "CANCELLED", None, "Cancelled by user")
                self.record_audit("JOB_CANCELLED", device_id=device_id, detail=job_id)
            return self.get_job_summary(job_id, device_id)

    def change_job_priority(self, job_id: str, device_id: str, direction: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute("SELECT priority FROM book_jobs WHERE job_id = ? AND device_id = ?", (job_id, device_id)).fetchone()
            if not row:
                return None
            delta = 10 if direction.upper() == "UP" else -10
            next_prio = max(0, min(1000, int(row["priority"]) + delta))
            self._conn.execute(
                "UPDATE book_jobs SET priority = ?, updated_at = ? WHERE job_id = ?",
                (next_prio, utc_now_iso(), job_id),
            )
            self._conn.commit()
            return self.get_job_summary(job_id, device_id)

    def control_batch(self, batch_id: str, device_id: str, action: str) -> dict[str, Any] | None:
        with self._lock:
            rows = self._conn.execute(
                "SELECT job_id FROM book_jobs WHERE batch_id = ? AND device_id = ?",
                (batch_id, device_id),
            ).fetchall()
            if not rows:
                return None
            for r in rows:
                if action == "pause":
                    self.pause_job(r["job_id"], device_id)
                elif action == "resume":
                    self.resume_job(r["job_id"], device_id)
                elif action == "cancel":
                    self.cancel_job(r["job_id"], device_id)
            return self.get_batch_summary(batch_id, device_id)

    def pick_next_runnable_chunk(
        self,
        last_job_id: str | None = None,
        engine: str | None = None,
        prefer_same_job: bool = False,
    ) -> tuple[dict[str, Any], dict[str, Any]] | None:
        """
        Picks the next runnable QUEUED chunk ordered by job priority.
        - When `engine` is specified, scopes strictly to that engine (`FISH_API` or `MODAL_FISH`).
        - When `prefer_same_job=True` (Modal GPU-warm sprint), keeps sprinting consecutive windows
          on the same job unless a strictly higher-priority job is waiting.
        - Otherwise rotates fairly across same-priority jobs.
        """
        with self._lock:
            if engine:
                jobs = self._conn.execute(
                    """
                    SELECT * FROM book_jobs
                    WHERE engine = ? AND status IN ('QUEUED', 'RUNNING')
                    ORDER BY priority DESC, created_at ASC
                    """,
                    (engine,),
                ).fetchall()
            else:
                jobs = self._conn.execute(
                    """
                    SELECT * FROM book_jobs
                    WHERE status IN ('QUEUED', 'RUNNING')
                    ORDER BY priority DESC, created_at ASC
                    """
                ).fetchall()
            if not jobs:
                return None
            ordered = [dict(j) for j in jobs]
            if last_job_id and len(ordered) > 1:
                ids = [j["job_id"] for j in ordered]
                if last_job_id in ids:
                    pos = ids.index(last_job_id)
                    if prefer_same_job:
                        # Keep sprinting the warm job unless another job has strictly higher priority.
                        top_prio = int(ordered[0]["priority"])
                        if int(ordered[pos]["priority"]) >= top_prio:
                            warm = ordered.pop(pos)
                            ordered.insert(0, warm)
                    else:
                        # Fair round-robin ONLY within the top priority tier so manual Priority+ always wins!
                        top_prio = int(ordered[0]["priority"])
                        top_tier = [j for j in ordered if int(j["priority"]) == top_prio]
                        rest = [j for j in ordered if int(j["priority"]) < top_prio]
                        top_ids = [j["job_id"] for j in top_tier]
                        if last_job_id in top_ids and len(top_tier) > 1:
                            tpos = top_ids.index(last_job_id)
                            top_tier = top_tier[tpos + 1 :] + top_tier[: tpos + 1]
                        ordered = top_tier + rest
            for job in ordered:
                task = self._conn.execute(
                    """
                    SELECT * FROM chunk_tasks
                    WHERE job_id = ? AND status = 'QUEUED'
                    ORDER BY chapter_index ASC, part_index ASC
                    LIMIT 1
                    """,
                    (job["job_id"],),
                ).fetchone()
                if task:
                    now = utc_now_iso()
                    self._conn.execute(
                        "UPDATE chunk_tasks SET status = 'RUNNING', attempt_count = attempt_count + 1, updated_at = ? WHERE chunk_task_id = ?",
                        (now, task["chunk_task_id"]),
                    )
                    if job["status"] == "QUEUED":
                        self.update_job_status(job["job_id"], "RUNNING", None, None, current_chapter_title=task["chapter_title"])
                    else:
                        self._conn.execute(
                            "UPDATE book_jobs SET current_chapter_title = ?, updated_at = ? WHERE job_id = ?",
                            (task["chapter_title"], now, job["job_id"]),
                        )
                        self._conn.commit()
                    return job, dict(task)
                # No queued chunks left -> finalize job status
                self._finalize_job_if_done_locked(job["job_id"])
            return None

    def mark_chunk_completed(self, chunk_task_id: str, job_id: str, audio_object_id: str, counted_uncached: bool) -> None:
        with self._lock:
            now = utc_now_iso()
            self._conn.execute(
                """
                UPDATE chunk_tasks
                SET status = 'COMPLETED', audio_object_id = ?, text_payload = '', batch_texts_json = '[]',
                    error_code = NULL, updated_at = ?
                WHERE chunk_task_id = ?
                """,
                (audio_object_id, now, chunk_task_id),
            )
            self._conn.execute(
                "UPDATE audio_objects SET reference_count = reference_count + 1 WHERE audio_object_id = ?",
                (audio_object_id,),
            )
            if counted_uncached:
                self._conn.execute(
                    "UPDATE book_jobs SET generated_uncached_chunks = generated_uncached_chunks + 1, updated_at = ? WHERE job_id = ?",
                    (now, job_id),
                )
            # Also reuse immediately for any other QUEUED task sharing the same cache_key & engine!
            job_row = self._conn.execute("SELECT engine, status FROM book_jobs WHERE job_id = ?", (job_id,)).fetchone()
            task_row = self._conn.execute("SELECT cache_key FROM chunk_tasks WHERE chunk_task_id = ?", (chunk_task_id,)).fetchone()
            if job_row and task_row:
                dupes = self._conn.execute(
                    """
                    SELECT ct.chunk_task_id, ct.job_id FROM chunk_tasks ct
                    JOIN book_jobs bj ON bj.job_id = ct.job_id
                    WHERE ct.status = 'QUEUED' AND ct.cache_key = ? AND bj.engine = ?
                    """,
                    (task_row["cache_key"], job_row["engine"]),
                ).fetchall()
                for d in dupes:
                    self._conn.execute(
                        """
                        UPDATE chunk_tasks
                        SET status = 'COMPLETED', audio_object_id = ?, text_payload = '', batch_texts_json = '[]',
                            updated_at = ?
                        WHERE chunk_task_id = ?
                        """,
                        (audio_object_id, now, d["chunk_task_id"]),
                    )
                    self._conn.execute(
                        "UPDATE audio_objects SET reference_count = reference_count + 1 WHERE audio_object_id = ?",
                        (audio_object_id,),
                    )
                    self._finalize_job_if_done_locked(d["job_id"])
            if job_row and job_row["status"] == "PAUSING":
                remaining_running = int(
                    self._conn.execute(
                        "SELECT COUNT(*) FROM chunk_tasks WHERE job_id = ? AND status = 'RUNNING'",
                        (job_id,),
                    ).fetchone()[0]
                    or 0
                )
                if remaining_running == 0:
                    self.update_job_status(job_id, "PAUSED", None, "Paused by user")
            else:
                self._finalize_job_if_done_locked(job_id)
            self._conn.commit()

    def mark_chunk_failed(self, chunk_task_id: str, job_id: str, error_code: str, error_message: str, job_status: str = "FAILED") -> None:
        with self._lock:
            now = utc_now_iso()
            task_status = "QUEUED" if job_status in ("PAUSED", "WAITING_PROVIDER", "WAITING_STORAGE", "WAITING_NETWORK") else "FAILED"
            self._conn.execute(
                "UPDATE chunk_tasks SET status = ?, error_code = ?, updated_at = ? WHERE chunk_task_id = ?",
                (task_status, error_code, now, chunk_task_id),
            )
            cur = self._conn.execute("SELECT status FROM book_jobs WHERE job_id = ?", (job_id,)).fetchone()
            if cur and cur["status"] == "PAUSING":
                remaining_running = int(
                    self._conn.execute(
                        "SELECT COUNT(*) FROM chunk_tasks WHERE job_id = ? AND status = 'RUNNING'",
                        (job_id,),
                    ).fetchone()[0]
                    or 0
                )
                if remaining_running == 0:
                    self.update_job_status(job_id, "PAUSED", error_code, error_message)
                else:
                    self._conn.commit()
            else:
                self.update_job_status(job_id, job_status, error_code, error_message)

    def _finalize_job_if_done_locked(self, job_id: str) -> None:
        row = self._conn.execute("SELECT status, batch_id FROM book_jobs WHERE job_id = ?", (job_id,)).fetchone()
        if not row or row["status"] in TERMINAL_STATES:
            return
        pending = self._conn.execute(
            "SELECT COUNT(*) FROM chunk_tasks WHERE job_id = ? AND status IN ('QUEUED', 'RUNNING')",
            (job_id,),
        ).fetchone()[0]
        if int(pending) > 0:
            return
        failed = self._conn.execute(
            "SELECT COUNT(*) FROM chunk_tasks WHERE job_id = ? AND status = 'FAILED'",
            (job_id,),
        ).fetchone()[0]
        if int(failed) > 0:
            self.update_job_status(job_id, "FAILED", "CHUNK_FAILED", f"{failed} chunk(s) failed")
            return
        unimported = self._conn.execute(
            "SELECT COUNT(*) FROM chunk_tasks WHERE job_id = ? AND status = 'COMPLETED' AND imported_on_phone = 0",
            (job_id,),
        ).fetchone()[0]
        next_st = "DOWNLOAD_READY" if int(unimported) > 0 else "COMPLETED"
        self.update_job_status(job_id, next_st, None, None)

    def get_job_manifest(self, job_id: str, device_id: str) -> dict[str, Any] | None:
        with self._lock:
            job = self._conn.execute(
                "SELECT * FROM book_jobs WHERE job_id = ? AND device_id = ?",
                (job_id, device_id),
            ).fetchone()
            if not job:
                return None
            settings = json.loads(job["settings_json"])
            rows = self._conn.execute(
                """
                SELECT ct.*, ao.bytes, ao.sha256, ao.content_type, ao.format, ao.duration_ms
                FROM chunk_tasks ct
                JOIN audio_objects ao ON ao.audio_object_id = ct.audio_object_id
                WHERE ct.job_id = ? AND ct.status = 'COMPLETED'
                ORDER BY ct.chapter_index ASC, ct.part_index ASC
                """,
                (job_id,),
            ).fetchall()
            items = [
                {
                    "cacheKey": r["cache_key"],
                    "audioObjectId": r["audio_object_id"],
                    "bytes": int(r["bytes"]),
                    "sha256": r["sha256"],
                    "contentType": r["content_type"],
                    "chapterId": r["chapter_id"],
                    "chapterIndex": int(r["chapter_index"]),
                    "chapterTitle": r["chapter_title"],
                    "partIndex": int(r["part_index"]),
                    "totalParts": int(r["total_parts"]),
                    "format": r["format"],
                    "durationMs": int(r["duration_ms"]),
                    "imported": bool(r["imported_on_phone"]),
                }
                for r in rows
            ]
            return {
                "jobId": job["job_id"],
                "engine": job["engine"],
                "bookId": job["book_id"],
                "bookTitle": job["book_title"],
                "voiceDisplay": job["voice_display"],
                "modelId": str(settings.get("modelId", "")),
                "settingsSummary": f"{settings.get('format', 'opus').upper()} · {settings.get('bitrateKbps', settings.get('opusBitrate', ''))}",
                "pinCompletedAudio": bool(job["pin_completed_audio"]),
                "items": items,
            }

    def mark_items_imported(self, job_id: str, device_id: str, cache_keys: list[str]) -> dict[str, Any] | None:
        with self._lock:
            job = self._conn.execute("SELECT job_id FROM book_jobs WHERE job_id = ? AND device_id = ?", (job_id, device_id)).fetchone()
            if not job:
                return None
            now_epoch = int(time.time())
            now = utc_now_iso()
            for ck in cache_keys:
                rows = self._conn.execute(
                    "SELECT chunk_task_id, audio_object_id FROM chunk_tasks WHERE job_id = ? AND cache_key = ?",
                    (job_id, ck),
                ).fetchall()
                for r in rows:
                    self._conn.execute(
                        "UPDATE chunk_tasks SET imported_on_phone = 1, updated_at = ? WHERE chunk_task_id = ?",
                        (now, r["chunk_task_id"]),
                    )
                    if r["audio_object_id"]:
                        self._conn.execute(
                            "UPDATE audio_objects SET last_downloaded_epoch = ? WHERE audio_object_id = ?",
                            (now_epoch, r["audio_object_id"]),
                        )
            self._finalize_job_if_done_locked(job_id)
            self._conn.commit()
            return self.get_job_summary(job_id, device_id)

    def delete_job_vm_audio(self, job_id: str, device_id: str) -> tuple[int, int]:
        """Removes a job's references to VM audio objects and deletes unreferenced files."""
        with self._lock:
            job = self._conn.execute("SELECT job_id FROM book_jobs WHERE job_id = ? AND device_id = ?", (job_id, device_id)).fetchone()
            if not job:
                return 0, 0
            rows = self._conn.execute(
                "SELECT chunk_task_id, audio_object_id FROM chunk_tasks WHERE job_id = ? AND audio_object_id IS NOT NULL",
                (job_id,),
            ).fetchall()
            deleted = 0
            freed = 0
            for r in rows:
                obj_id = r["audio_object_id"]
                self._conn.execute("UPDATE chunk_tasks SET audio_object_id = NULL WHERE chunk_task_id = ?", (r["chunk_task_id"],))
                self._conn.execute(
                    "UPDATE audio_objects SET reference_count = MAX(0, reference_count - 1) WHERE audio_object_id = ?",
                    (obj_id,),
                )
                d, f = self._unlink_if_unreferenced_locked(obj_id)
                deleted += d
                freed += f
            self._conn.commit()
            self.record_audit("VM_AUDIO_DELETED", device_id=device_id, detail=f"{job_id} objects={deleted} bytes={freed}")
            return deleted, freed

    def delete_single_audio_object(self, audio_object_id: str, device_id: str) -> tuple[int, int]:
        with self._lock:
            rows = self._conn.execute(
                """
                SELECT ct.chunk_task_id FROM chunk_tasks ct
                JOIN book_jobs bj ON bj.job_id = ct.job_id
                WHERE ct.audio_object_id = ? AND bj.device_id = ?
                """,
                (audio_object_id, device_id),
            ).fetchall()
            if not rows:
                return 0, 0
            for r in rows:
                self._conn.execute("UPDATE chunk_tasks SET audio_object_id = NULL WHERE chunk_task_id = ?", (r["chunk_task_id"],))
                self._conn.execute(
                    "UPDATE audio_objects SET reference_count = MAX(0, reference_count - 1) WHERE audio_object_id = ?",
                    (audio_object_id,),
                )
            d, f = self._unlink_if_unreferenced_locked(audio_object_id)
            self._conn.commit()
            return d, f

    def _unlink_if_unreferenced_locked(self, audio_object_id: str) -> tuple[int, int]:
        obj = self._conn.execute("SELECT * FROM audio_objects WHERE audio_object_id = ?", (audio_object_id,)).fetchone()
        if not obj or int(obj["reference_count"]) > 0 or int(obj["pinned_on_vm"]) == 1:
            return 0, 0
        # Double-check no active/non-terminal job references it
        still_used = self._conn.execute(
            "SELECT COUNT(*) FROM chunk_tasks WHERE audio_object_id = ?",
            (audio_object_id,),
        ).fetchone()[0]
        if int(still_used) > 0:
            return 0, 0
        p = self.objects_dir / obj["storage_rel_path"]
        sz = int(obj["bytes"])
        try:
            if p.is_file():
                p.unlink()
        except OSError:
            pass
        self._conn.execute("DELETE FROM audio_objects WHERE audio_object_id = ?", (audio_object_id,))
        return 1, sz

    def run_retention_cleanup(self, now_epoch: int | None = None) -> tuple[int, int]:
        """Evicts expired downloaded and expired ready audio while never touching active/paused/pinned objects."""
        with self._lock:
            cfg = self.get_runtime_config()
            now = now_epoch if now_epoch is not None else int(time.time())
            dl_cutoff = now - cfg.downloaded_retention_days * 86400
            ready_cutoff = now - cfg.ready_retention_days * 86400
            candidates = self._conn.execute(
                """
                SELECT ao.audio_object_id, ao.created_at_epoch, ao.last_downloaded_epoch
                FROM audio_objects ao
                WHERE ao.pinned_on_vm = 0
                  AND NOT EXISTS (
                      SELECT 1 FROM chunk_tasks ct
                      JOIN book_jobs bj ON bj.job_id = ct.job_id
                      WHERE ct.audio_object_id = ao.audio_object_id
                        AND bj.status IN ('DRAFT','ESTIMATING','AWAITING_CONFIRMATION','QUEUED','RUNNING','PAUSING','PAUSED','WAITING_NETWORK','WAITING_PROVIDER','WAITING_STORAGE','DOWNLOADING')
                  )
                ORDER BY COALESCE(ao.last_downloaded_epoch, ao.created_at_epoch) ASC
                """
            ).fetchall()
            deleted = 0
            freed = 0
            for c in candidates:
                obj_id = c["audio_object_id"]
                last_dl = c["last_downloaded_epoch"]
                created = int(c["created_at_epoch"])
                expired_dl = last_dl is not None and int(last_dl) < dl_cutoff
                expired_ready = last_dl is None and created < ready_cutoff
                if expired_dl or expired_ready:
                    self._conn.execute("UPDATE chunk_tasks SET audio_object_id = NULL WHERE audio_object_id = ?", (obj_id,))
                    self._conn.execute("UPDATE audio_objects SET reference_count = 0 WHERE audio_object_id = ?", (obj_id,))
                    d, f = self._unlink_if_unreferenced_locked(obj_id)
                    deleted += d
                    freed += f
            self._conn.commit()
            return deleted, freed

    def get_today_modal_windows(self) -> int:
        day = datetime.now(timezone.utc).strftime("%Y-%m-%d")
        with self._lock:
            row = self._conn.execute("SELECT windows_generated FROM daily_modal_usage WHERE utc_day = ?", (day,)).fetchone()
            return int(row["windows_generated"]) if row else 0

    def increment_today_modal_windows(self) -> int:
        day = datetime.now(timezone.utc).strftime("%Y-%m-%d")
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO daily_modal_usage (utc_day, windows_generated) VALUES (?, 1)
                ON CONFLICT(utc_day) DO UPDATE SET windows_generated = windows_generated + 1
                """,
                (day,),
            )
            self._conn.commit()
            return self.get_today_modal_windows()
