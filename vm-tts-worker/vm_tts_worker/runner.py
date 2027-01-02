"""Async spend-safe background execution loop with single-flight deduplication and fair round-robin."""

from __future__ import annotations

import asyncio
import json
import logging
from typing import Any

from .providers import FishProvider, ModalProvider, ProviderError
from .storage import WorkerStorage

logger = logging.getLogger("vm_tts_worker.runner")


class WorkerRunner:
    """Processes queued Fish & Modal book jobs with strict spend, quota, and deduplication guards."""

    def __init__(
        self,
        storage: WorkerStorage,
        fish_provider: FishProvider,
        modal_provider: ModalProvider,
    ) -> None:
        self.storage = storage
        self.fish_provider = fish_provider
        self.modal_provider = modal_provider
        self._wake_event = asyncio.Event()
        self._stop_event = asyncio.Event()
        self._loop_task: asyncio.Task[None] | None = None
        self._in_flight: dict[tuple[str, str], asyncio.Future[str]] = {}
        self._last_job_id: str | None = None

    def start(self) -> None:
        if self._loop_task is None or self._loop_task.done():
            self._stop_event.clear()
            self._loop_task = asyncio.create_task(self._run_loop())

    async def stop(self) -> None:
        self._stop_event.set()
        self._wake_event.set()
        if self._loop_task is not None:
            try:
                await asyncio.wait_for(self._loop_task, timeout=5.0)
            except asyncio.TimeoutError:
                self._loop_task.cancel()

    def notify_work_available(self) -> None:
        self._wake_event.set()

    async def run_until_idle(self, max_steps: int = 500) -> int:
        """Deterministic helper for unit/integration tests."""
        steps = 0
        while steps < max_steps:
            processed = await self.process_one_step()
            if not processed:
                break
            steps += 1
        return steps

    async def _run_loop(self) -> None:
        while not self._stop_event.is_set():
            did_work = await self.process_one_step()
            if not did_work:
                self._wake_event.clear()
                try:
                    await asyncio.wait_for(self._wake_event.wait(), timeout=2.0)
                except asyncio.TimeoutError:
                    pass

    async def process_one_step(self) -> bool:
        picked = self.storage.pick_next_runnable_chunk(self._last_job_id)
        if picked is None:
            return False
        job, task = picked
        self._last_job_id = job["job_id"]
        await self._execute_task(job, task)
        return True

    async def _execute_task(self, job: dict[str, Any], task: dict[str, Any]) -> None:
        job_id = job["job_id"]
        engine = job["engine"]
        chunk_task_id = task["chunk_task_id"]
        cache_key = task["cache_key"]
        cfg = self.storage.get_runtime_config()

        # 1. Reuse if object already exists on VM (zero duplicate spend!)
        existing = self.storage.get_audio_object_by_key(engine, cache_key)
        if existing is not None:
            self.storage.mark_chunk_completed(chunk_task_id, job_id, existing["audio_object_id"], counted_uncached=False)
            return

        # 2. Enforce confirmed uncached ceiling (job + batch-wide) BEFORE any provider call
        if not self.storage.can_spend_uncached_for_job(job_id):
            self.storage.mark_chunk_failed(
                chunk_task_id,
                job_id,
                "CONFIRMATION_REQUIRED",
                "Uncached work exceeds confirmed limit — confirm again in OmniTrack.",
                job_status="PAUSED",
            )
            return

        # 3. Enforce Modal per-job and daily window limits
        if engine == "MODAL_FISH":
            if int(job["generated_uncached_chunks"]) >= cfg.modal_max_windows_per_job:
                self.storage.mark_chunk_failed(
                    chunk_task_id,
                    job_id,
                    "CONFIRMATION_REQUIRED",
                    f"Reached per-job Modal limit ({cfg.modal_max_windows_per_job} windows). Raise limit in VM Settings or resume.",
                    job_status="PAUSED",
                )
                return
            if self.storage.get_today_modal_windows() >= cfg.modal_max_windows_per_day:
                self.storage.mark_chunk_failed(
                    chunk_task_id,
                    job_id,
                    "CONFIRMATION_REQUIRED",
                    f"Reached daily Modal safety cap ({cfg.modal_max_windows_per_day} windows/day).",
                    job_status="PAUSED",
                )
                return

        # 4. Enforce VM storage quota BEFORE calling provider
        est_bytes = 256 * 1024 if engine == "FISH_API" else 2 * 1024 * 1024
        if not self.storage.has_quota_for(engine, est_bytes):
            self.storage.mark_chunk_failed(
                chunk_task_id,
                job_id,
                "STORAGE_QUOTA_EXCEEDED",
                "VM TTS storage quota reached. Free space or increase quota in VM Settings.",
                job_status="WAITING_STORAGE",
            )
            return

        # 5. Single-flight deduplication per (engine, cache_key)
        flight_key = (engine, cache_key)
        existing_future = self._in_flight.get(flight_key)
        if existing_future is not None:
            try:
                obj_id = await existing_future
                self.storage.mark_chunk_completed(chunk_task_id, job_id, obj_id, counted_uncached=False)
            except ProviderError as err:
                self.storage.mark_chunk_failed(chunk_task_id, job_id, err.code, err.message, job_status=err.job_status)
            return

        loop = asyncio.get_running_loop()
        future: asyncio.Future[str] = loop.create_future()
        self._in_flight[flight_key] = future
        try:
            settings = json.loads(job["settings_json"])
            if engine == "FISH_API":
                result = await self.fish_provider.synthesize_chunk(task["text_payload"], settings)
            else:
                batch_texts = json.loads(task["batch_texts_json"] or "[]")
                result = await self.modal_provider.synthesize_window(batch_texts, settings)
                self.storage.increment_today_modal_windows()

            stored = self.storage.store_audio_object(
                engine=engine,
                cache_key=cache_key,
                data=result.data,
                content_type=result.content_type,
                fmt=result.fmt,
                duration_ms=result.duration_ms,
            )
            obj_id = stored["audio_object_id"]
            if not future.done():
                future.set_result(obj_id)
            self.storage.mark_chunk_completed(chunk_task_id, job_id, obj_id, counted_uncached=True)
        except ProviderError as err:
            if not future.done():
                future.set_exception(err)
                future.exception()
            self.storage.mark_chunk_failed(chunk_task_id, job_id, err.code, err.message, job_status=err.job_status)
        except Exception:
            err = ProviderError("INTERNAL_ERROR", "Unexpected worker error while generating chunk.", job_status="FAILED")
            if not future.done():
                future.set_exception(err)
                future.exception()
            self.storage.mark_chunk_failed(chunk_task_id, job_id, err.code, err.message, job_status="FAILED")
        finally:
            self._in_flight.pop(flight_key, None)
