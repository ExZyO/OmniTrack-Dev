"""Authenticated aiohttp `/api/v1` server for OmniTrack Dev VM Background Audio."""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any

from aiohttp import web

from . import __version__
from .cache_keys import (
    compute_modal_window_text_hash,
    fish_model_price_usd_per_m_bytes,
    is_valid_cache_key,
    sha256_hex_text,
)
from .config import WorkerEnvConfig
from .providers import FishProvider, HttpFishProvider, HttpModalProvider, ModalProvider
from .runner import WorkerRunner
from .security import AuthFailureRateLimiter, DevicePrincipal, TokenStore, is_safe_identifier
from .storage import WorkerStorage

RANGE_HEADER_RE = re.compile(r"^bytes=(\d*)-(\d*)$")
PRINCIPAL_KEY: web.RequestKey[DevicePrincipal] = web.RequestKey("principal", DevicePrincipal)


def json_error(status: int, code: str, message: str, retryable: bool = False) -> web.Response:
    return web.json_response(
        {"error": {"code": code, "message": message, "retryable": retryable, "details": {}}},
        status=status,
    )


def _validate_book_submission(engine: str, book: Any) -> tuple[list[str], int, str | None]:
    if not isinstance(book, dict):
        return [], 0, "Invalid book payload."
    chapters = book.get("chapters")
    if not isinstance(chapters, list) or not chapters:
        return [], 0, "Book must include at least one chapter."
    settings = book.get("settingsSnapshot")
    if not isinstance(settings, dict):
        return [], 0, "Missing settingsSnapshot."
    if engine == "FISH_API":
        model_id = str(settings.get("modelId", "")).strip()
        if fish_model_price_usd_per_m_bytes(model_id) is None:
            return [], 0, f"UNKNOWN_PRICING: Unsupported Fish model '{model_id}'."
    elif engine == "MODAL_FISH":
        if not str(settings.get("voiceName", "")).strip():
            return [], 0, "Missing Modal voiceName in settingsSnapshot."

    uncached_keys: list[str] = []
    total_chunks = 0
    for ch in chapters:
        if not isinstance(ch, dict):
            return [], 0, "Invalid chapter entry."
        chunks = ch.get("chunks")
        if not isinstance(chunks, list):
            return [], 0, "Chapter missing chunks list."
        for item in chunks:
            if not isinstance(item, dict):
                return [], 0, "Invalid chunk entry."
            ck = str(item.get("cacheKey", ""))
            if not is_valid_cache_key(ck):
                return [], 0, "Invalid cacheKey format."
            unit_kind = str(item.get("unitKind", ""))
            expected_hash = str(item.get("textSha256", "")).lower()
            if engine == "FISH_API":
                if unit_kind != "FISH_CHUNK":
                    return [], 0, "Fish jobs require unitKind=FISH_CHUNK."
                txt = str(item.get("text", ""))
                if not item.get("alreadyCachedOnPhone", False):
                    if not txt.strip():
                        return [], 0, "Empty Fish chunk text."
                    if sha256_hex_text(txt) != expected_hash:
                        return [], 0, "Chunk textSha256 mismatch."
                    uncached_keys.append(ck)
            else:
                if unit_kind != "MODAL_WINDOW":
                    return [], 0, "Modal jobs require unitKind=MODAL_WINDOW."
                btexts = item.get("batchTexts", [])
                if not item.get("alreadyCachedOnPhone", False):
                    if not isinstance(btexts, list) or not btexts:
                        return [], 0, "Empty Modal window batchTexts."
                    if compute_modal_window_text_hash(btexts) != expected_hash:
                        return [], 0, "Modal window textSha256 mismatch."
                    uncached_keys.append(ck)
            total_chunks += 1
    return uncached_keys, total_chunks, None


class VmTtsServerApp:
    def __init__(
        self,
        env_cfg: WorkerEnvConfig,
        storage: WorkerStorage | None = None,
        token_store: TokenStore | None = None,
        fish_provider: FishProvider | None = None,
        modal_provider: ModalProvider | None = None,
        auto_start_runner: bool = True,
    ) -> None:
        self.env_cfg = env_cfg
        self.storage = storage or WorkerStorage(env_cfg.data_dir)
        self.token_store = token_store or TokenStore(env_cfg.data_dir / "config" / "tokens.json")
        self.rate_limiter = AuthFailureRateLimiter()
        self.fish_provider: FishProvider = fish_provider or HttpFishProvider(env_cfg.fish_api_key)
        self.modal_provider: ModalProvider = modal_provider or HttpModalProvider(
            env_cfg.modal_tts_url, env_cfg.modal_voices_url, env_cfg.modal_api_key
        )
        self.runner = WorkerRunner(self.storage, self.fish_provider, self.modal_provider)
        self.auto_start_runner = auto_start_runner

    def build_web_app(self) -> web.Application:
        app = web.Application(
            client_max_size=self.env_cfg.max_request_bytes,
            middlewares=[self._auth_middleware],
        )
        app.router.add_get("/api/v1/health", self.handle_health)
        app.router.add_get("/api/v1/config", self.handle_get_config)
        app.router.add_patch("/api/v1/config", self.handle_patch_config)
        app.router.add_post("/api/v1/estimates", self.handle_estimates)
        app.router.add_post("/api/v1/batches", self.handle_create_batch)
        app.router.add_post("/api/v1/batches/{batchId}/books", self.handle_append_book)
        app.router.add_post("/api/v1/batches/{batchId}/start", self.handle_start_draft_batch)
        app.router.add_get("/api/v1/batches", self.handle_list_batches)
        app.router.add_get("/api/v1/batches/{batchId}", self.handle_get_batch)
        app.router.add_post("/api/v1/batches/{batchId}/pause", self.handle_batch_action("pause"))
        app.router.add_post("/api/v1/batches/{batchId}/resume", self.handle_batch_action("resume"))
        app.router.add_post("/api/v1/batches/{batchId}/cancel", self.handle_batch_action("cancel"))
        app.router.add_get("/api/v1/jobs/{jobId}", self.handle_get_job)
        app.router.add_post("/api/v1/jobs/{jobId}/pause", self.handle_job_action("pause"))
        app.router.add_post("/api/v1/jobs/{jobId}/resume", self.handle_job_action("resume"))
        app.router.add_post("/api/v1/jobs/{jobId}/cancel", self.handle_job_action("cancel"))
        app.router.add_post("/api/v1/jobs/{jobId}/retry", self.handle_job_action("retry"))
        app.router.add_post("/api/v1/jobs/{jobId}/priority", self.handle_job_priority)
        app.router.add_get("/api/v1/jobs/{jobId}/manifest", self.handle_job_manifest)
        app.router.add_post("/api/v1/jobs/{jobId}/imported", self.handle_mark_imported)
        app.router.add_delete("/api/v1/jobs/{jobId}/audio", self.handle_delete_job_audio)
        app.router.add_get("/api/v1/audio/{audioObjectId}", self.handle_download_audio)
        app.router.add_delete("/api/v1/audio/{audioObjectId}", self.handle_delete_audio_object)
        app.router.add_post("/api/v1/maintenance/cleanup", self.handle_cleanup)

        async def _on_startup(_app: web.Application) -> None:
            self.storage.recover_on_restart()
            if self.auto_start_runner:
                self.runner.start()

        async def _on_cleanup(_app: web.Application) -> None:
            await self.runner.stop()
            close_fn = getattr(self.fish_provider, "close", None)
            if callable(close_fn):
                await close_fn()
            self.storage.close()

        app.on_startup.append(_on_startup)
        app.on_cleanup.append(_on_cleanup)
        return app

    @web.middleware
    async def _auth_middleware(self, request: web.Request, handler: Any) -> web.StreamResponse:
        client_key = request.remote or "unknown"
        if self.rate_limiter.is_blocked(client_key):
            return json_error(429, "UNAUTHORIZED", "Too many authentication failures. Wait and try again.", retryable=True)
        principal = self.token_store.authenticate(request.headers.get("Authorization"))
        if principal is None:
            self.rate_limiter.record_failure(client_key)
            self.storage.record_audit("AUTH_FAILED", detail=f"path={request.path}")
            return json_error(401, "UNAUTHORIZED", "Unauthorized.")
        self.rate_limiter.clear(client_key)
        request[PRINCIPAL_KEY] = principal
        return await handler(request)

    def _principal(self, request: web.Request) -> DevicePrincipal:
        return request[PRINCIPAL_KEY]

    async def handle_health(self, request: web.Request) -> web.Response:
        p = self._principal(request)
        return web.json_response(
            {
                "ok": True,
                "workerVersion": __version__,
                "modalServiceFingerprint": self.env_cfg.modal_fingerprint,
                "activeFishWorkers": self.runner.active_fish_workers,
                "activeModalWorkers": self.runner.active_modal_workers,
                "effectiveFishConcurrency": self.runner.effective_fish_concurrency(),
                "engines": {
                    "fishApi": {"configured": self.env_cfg.fish_configured, "healthy": self.env_cfg.fish_configured},
                    "modalFish": {"configured": self.env_cfg.modal_configured, "healthy": self.env_cfg.modal_configured},
                },
                "storage": self.storage.get_storage_snapshot(),
                "queue": self.storage.get_queue_counts(p.device_id),
                "config": self.storage.get_runtime_config().to_api_dict(),
            }
        )

    async def handle_get_config(self, _request: web.Request) -> web.Response:
        return web.json_response(self.storage.get_runtime_config().to_api_dict())

    async def handle_patch_config(self, request: web.Request) -> web.Response:
        try:
            patch = await request.json()
        except Exception:
            return json_error(400, "VALIDATION_FAILED", "Invalid JSON body.")
        if not isinstance(patch, dict):
            return json_error(400, "VALIDATION_FAILED", "Config body must be a JSON object.")
        updated = self.storage.update_runtime_config(patch)
        self.storage.record_audit("CONFIG_UPDATED", device_id=self._principal(request).device_id)
        self.runner.notify_work_available()
        return web.json_response(updated.to_api_dict())

    async def handle_estimates(self, request: web.Request) -> web.Response:
        try:
            body = await request.json()
        except web.HTTPRequestEntityTooLarge:
            return json_error(413, "PAYLOAD_TOO_LARGE", "Request body too large — split chapters into smaller batches.")
        except Exception:
            return json_error(400, "VALIDATION_FAILED", "Invalid JSON body.")
        engine = str(body.get("engine", "")).upper()
        if engine not in ("FISH_API", "MODAL_FISH"):
            return json_error(400, "VALIDATION_FAILED", "Unsupported engine.")
        keys = body.get("cacheKeys", [])
        if not isinstance(keys, list) or len(keys) > self.env_cfg.max_chunks_per_batch:
            return json_error(400, "VALIDATION_FAILED", "Invalid cacheKeys list.")
        valid_keys = [str(k) for k in keys if is_valid_cache_key(str(k))]
        available = self.storage.find_existing_cache_keys(engine, valid_keys)
        missing = [k for k in valid_keys if k not in available]
        return web.json_response(
            {
                "engine": engine,
                "availableCacheKeys": sorted(available),
                "missingCacheKeys": missing,
                "storage": self.storage.get_storage_snapshot(),
            }
        )

    async def handle_create_batch(self, request: web.Request) -> web.Response:
        p = self._principal(request)
        idem_key = (request.headers.get("Idempotency-Key") or "").strip()
        if idem_key:
            if not is_safe_identifier(idem_key):
                return json_error(400, "VALIDATION_FAILED", "Invalid Idempotency-Key.")
            existing = self.storage.get_idempotent_batch(p.device_id, idem_key)
            if existing is not None:
                return web.json_response(existing, status=200)
        try:
            body = await request.json()
        except web.HTTPRequestEntityTooLarge:
            return json_error(413, "PAYLOAD_TOO_LARGE", "Request body too large — split chapters into smaller batches.")
        except Exception:
            return json_error(400, "VALIDATION_FAILED", "Invalid JSON body.")
        engine = str(body.get("engine", "")).upper()
        if engine not in ("FISH_API", "MODAL_FISH"):
            return json_error(400, "VALIDATION_FAILED", "Unsupported engine.")
        draft = bool(body.get("draft", False))
        books = body.get("books", [])
        if not isinstance(books, list) or (not draft and not books):
            return json_error(400, "VALIDATION_FAILED", "At least one book is required.")

        all_uncached_keys: list[str] = []
        total_chunks = 0
        for book in books:
            keys, count, err = _validate_book_submission(engine, book)
            if err:
                code = "UNKNOWN_PRICING" if err.startswith("UNKNOWN_PRICING:") else "VALIDATION_FAILED"
                return json_error(400, code, err.removeprefix("UNKNOWN_PRICING:").strip())
            all_uncached_keys.extend(keys)
            total_chunks += count
        if total_chunks > self.env_cfg.max_chunks_per_batch:
            return json_error(400, "VALIDATION_FAILED", "Batch exceeds maximum chunk limit.")

        conf = body.get("confirmation") or {}
        confirmed_uncached = int(conf.get("confirmedUncachedChunks", 0))
        confirmed_bytes = int(conf.get("confirmedUncachedUtf8Bytes", 0))
        confirmed_cost = float(conf.get("confirmedEstimatedCostUsd", 0.0))

        # Check how many unique missing keys actually need provider generation
        unique_candidate_keys = list(dict.fromkeys(all_uncached_keys))
        already_on_vm = self.storage.find_existing_cache_keys(engine, unique_candidate_keys)
        missing_count = sum(1 for k in unique_candidate_keys if k not in already_on_vm)
        if not draft and missing_count > confirmed_uncached:
            return json_error(
                409,
                "CONFIRMATION_REQUIRED",
                f"Uncached work ({missing_count}) exceeds confirmed amount ({confirmed_uncached}).",
            )
        if not draft and missing_count > 0:
            est_disk = missing_count * (256 * 1024 if engine == "FISH_API" else 2 * 1024 * 1024)
            if not self.storage.has_quota_for(engine, est_disk):
                return json_error(507, "STORAGE_QUOTA_EXCEEDED", "VM TTS storage quota would be exceeded.")

        batch = self.storage.create_batch(
            device_id=p.device_id,
            idem_key=idem_key or None,
            engine=engine,
            pin_completed_audio=bool(body.get("pinCompletedAudio", True)),
            download_options=body.get("downloadOptions") or {},
            confirmed_uncached_chunks=confirmed_uncached,
            confirmed_utf8_bytes=confirmed_bytes,
            confirmed_cost_usd=confirmed_cost,
            draft=draft,
            books=books,
        )
        if not draft:
            self.runner.notify_work_available()
        return web.json_response(batch, status=201)

    async def handle_append_book(self, request: web.Request) -> web.Response:
        p = self._principal(request)
        batch_id = request.match_info["batchId"]
        if not is_safe_identifier(batch_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid batchId.")
        existing = self.storage.get_batch_summary(batch_id, p.device_id)
        if existing is None:
            return json_error(404, "JOB_NOT_FOUND", "Batch not found.")
        try:
            book = await request.json()
        except Exception:
            return json_error(400, "VALIDATION_FAILED", "Invalid JSON body.")
        _, _, err = _validate_book_submission(existing["engine"], book)
        if err:
            return json_error(400, "VALIDATION_FAILED", err)
        updated = self.storage.append_book_to_draft_batch(batch_id, p.device_id, book)
        if updated is None:
            return json_error(409, "CONFLICT", "Batch is no longer a draft.")
        return web.json_response(updated)

    async def handle_start_draft_batch(self, request: web.Request) -> web.Response:
        p = self._principal(request)
        batch_id = request.match_info["batchId"]
        if not is_safe_identifier(batch_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid batchId.")
        try:
            body = await request.json()
        except web.HTTPRequestEntityTooLarge:
            return json_error(413, "PAYLOAD_TOO_LARGE", "Request body too large — split chapters into smaller batches.")
        except Exception:
            return json_error(400, "VALIDATION_FAILED", "Invalid JSON body.")
        conf = body.get("confirmation") or {}
        started, err = self.storage.start_draft_batch(
            batch_id=batch_id,
            device_id=p.device_id,
            confirmed_uncached_chunks=int(conf.get("confirmedUncachedChunks", 0)),
            confirmed_utf8_bytes=int(conf.get("confirmedUncachedUtf8Bytes", 0)),
            confirmed_cost_usd=float(conf.get("confirmedEstimatedCostUsd", 0.0)),
        )
        if err is not None:
            if err.startswith("CONFIRMATION_REQUIRED:"):
                return json_error(409, "CONFIRMATION_REQUIRED", err.split(":", 1)[1])
            if err.startswith("STORAGE_QUOTA_EXCEEDED:"):
                return json_error(507, "STORAGE_QUOTA_EXCEEDED", err.split(":", 1)[1])
            return json_error(404, "JOB_NOT_FOUND", "Draft batch not found.")
        self.runner.notify_work_available()
        return web.json_response(started)

    async def handle_list_batches(self, request: web.Request) -> web.Response:
        p = self._principal(request)
        status_q = request.query.get("status", "").strip()
        status_filter = {s.strip().upper() for s in status_q.split(",") if s.strip()} if status_q else None
        return web.json_response(
            {
                "batches": self.storage.list_batches(p.device_id, status_filter),
                "storage": self.storage.get_storage_snapshot(),
            }
        )

    async def handle_get_batch(self, request: web.Request) -> web.Response:
        batch_id = request.match_info["batchId"]
        if not is_safe_identifier(batch_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid batchId.")
        batch = self.storage.get_batch_summary(batch_id, self._principal(request).device_id)
        if batch is None:
            return json_error(404, "JOB_NOT_FOUND", "Batch not found.")
        return web.json_response(batch)

    def handle_batch_action(self, action: str):
        async def _handler(request: web.Request) -> web.Response:
            batch_id = request.match_info["batchId"]
            if not is_safe_identifier(batch_id):
                return json_error(400, "VALIDATION_FAILED", "Invalid batchId.")
            res = self.storage.control_batch(batch_id, self._principal(request).device_id, action)
            if res is None:
                return json_error(404, "JOB_NOT_FOUND", "Batch not found.")
            if action == "resume":
                self.runner.notify_work_available()
            return web.json_response(res)
        return _handler

    async def handle_get_job(self, request: web.Request) -> web.Response:
        job_id = request.match_info["jobId"]
        if not is_safe_identifier(job_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid jobId.")
        job = self.storage.get_job_summary(job_id, self._principal(request).device_id)
        if job is None:
            return json_error(404, "JOB_NOT_FOUND", "Job not found.")
        return web.json_response(job)

    def handle_job_action(self, action: str):
        async def _handler(request: web.Request) -> web.Response:
            job_id = request.match_info["jobId"]
            if not is_safe_identifier(job_id):
                return json_error(400, "VALIDATION_FAILED", "Invalid jobId.")
            dev_id = self._principal(request).device_id
            if action == "pause":
                res = self.storage.pause_job(job_id, dev_id)
            elif action == "resume":
                res = self.storage.resume_job(job_id, dev_id)
            elif action == "retry":
                res = self.storage.retry_job(job_id, dev_id)
            else:
                res = self.storage.cancel_job(job_id, dev_id)
            if res is None:
                return json_error(404, "JOB_NOT_FOUND", "Job not found.")
            if action in ("resume", "retry"):
                self.runner.notify_work_available()
            return web.json_response(res)
        return _handler

    async def handle_job_priority(self, request: web.Request) -> web.Response:
        job_id = request.match_info["jobId"]
        if not is_safe_identifier(job_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid jobId.")
        try:
            body = await request.json()
        except web.HTTPRequestEntityTooLarge:
            return json_error(413, "PAYLOAD_TOO_LARGE", "Request body too large — split chapters into smaller batches.")
        except Exception:
            return json_error(400, "VALIDATION_FAILED", "Invalid JSON body.")
        direction = str(body.get("direction", "")).upper()
        if direction not in ("UP", "DOWN"):
            return json_error(400, "VALIDATION_FAILED", "direction must be UP or DOWN.")
        res = self.storage.change_job_priority(job_id, self._principal(request).device_id, direction)
        if res is None:
            return json_error(404, "JOB_NOT_FOUND", "Job not found.")
        return web.json_response(res)

    async def handle_job_manifest(self, request: web.Request) -> web.Response:
        job_id = request.match_info["jobId"]
        if not is_safe_identifier(job_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid jobId.")
        manifest = self.storage.get_job_manifest(job_id, self._principal(request).device_id)
        if manifest is None:
            return json_error(404, "JOB_NOT_FOUND", "Job not found.")
        return web.json_response(manifest)

    async def handle_download_audio(self, request: web.Request) -> web.StreamResponse:
        obj_id = request.match_info["audioObjectId"]
        if not is_safe_identifier(obj_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid audioObjectId.")
        found = self.storage.get_audio_object_for_device(obj_id, self._principal(request).device_id)
        if found is None:
            return json_error(404, "AUDIO_NOT_FOUND", "Audio object not found.")
        obj, file_path = found
        total_size = file_path.stat().st_size
        etag = f"\"{obj['sha256']}\""
        range_hdr = request.headers.get("Range")
        start = 0
        end = total_size - 1
        status = 200
        if range_hdr:
            m = RANGE_HEADER_RE.match(range_hdr.strip())
            if not m:
                return json_error(416, "VALIDATION_FAILED", "Invalid Range header.")
            s_raw, e_raw = m.group(1), m.group(2)
            if s_raw:
                start = int(s_raw)
                end = int(e_raw) if e_raw else total_size - 1
            elif e_raw:
                suffix = int(e_raw)
                start = max(0, total_size - suffix)
                end = total_size - 1
            if start >= total_size or start > end:
                return web.Response(status=416, headers={"Content-Range": f"bytes */{total_size}"})
            end = min(end, total_size - 1)
            status = 206

        length = end - start + 1
        headers = {
            "Accept-Ranges": "bytes",
            "ETag": etag,
            "Content-Type": obj["content_type"],
            "Content-Length": str(length),
        }
        if status == 206:
            headers["Content-Range"] = f"bytes {start}-{end}/{total_size}"

        resp = web.StreamResponse(status=status, headers=headers)
        await resp.prepare(request)
        with open(file_path, "rb") as f:
            f.seek(start)
            remaining = length
            while remaining > 0:
                chunk = f.read(min(64 * 1024, remaining))
                if not chunk:
                    break
                await resp.write(chunk)
                remaining -= len(chunk)
        await resp.write_eof()
        return resp

    async def handle_mark_imported(self, request: web.Request) -> web.Response:
        job_id = request.match_info["jobId"]
        if not is_safe_identifier(job_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid jobId.")
        try:
            body = await request.json()
        except web.HTTPRequestEntityTooLarge:
            return json_error(413, "PAYLOAD_TOO_LARGE", "Request body too large — split chapters into smaller batches.")
        except Exception:
            return json_error(400, "VALIDATION_FAILED", "Invalid JSON body.")
        keys = [str(k) for k in body.get("cacheKeys", []) if is_valid_cache_key(str(k))]
        updated = self.storage.mark_items_imported(job_id, self._principal(request).device_id, keys)
        if updated is None:
            return json_error(404, "JOB_NOT_FOUND", "Job not found.")
        return web.json_response(updated)

    async def handle_delete_job_audio(self, request: web.Request) -> web.Response:
        job_id = request.match_info["jobId"]
        if not is_safe_identifier(job_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid jobId.")
        deleted, freed = self.storage.delete_job_vm_audio(job_id, self._principal(request).device_id)
        return web.json_response({"deletedObjects": deleted, "freedBytes": freed, "storage": self.storage.get_storage_snapshot()})

    async def handle_delete_audio_object(self, request: web.Request) -> web.Response:
        obj_id = request.match_info["audioObjectId"]
        if not is_safe_identifier(obj_id):
            return json_error(400, "VALIDATION_FAILED", "Invalid audioObjectId.")
        deleted, freed = self.storage.delete_single_audio_object(obj_id, self._principal(request).device_id)
        return web.json_response({"deletedObjects": deleted, "freedBytes": freed, "storage": self.storage.get_storage_snapshot()})

    async def handle_cleanup(self, _request: web.Request) -> web.Response:
        deleted, freed = self.storage.run_retention_cleanup()
        return web.json_response({"deletedObjects": deleted, "freedBytes": freed, "storage": self.storage.get_storage_snapshot()})
