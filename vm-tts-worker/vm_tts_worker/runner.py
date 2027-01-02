"""Async spend-safe background execution loops with real Fish concurrency, Modal GPU-warm sprinting, and single-flight dedup."""

from __future__ import annotations

import asyncio
import json
import logging
import time
from typing import Any

from .providers import FishProvider, ModalProvider, ProviderError
from .storage import WorkerStorage

logger = logging.getLogger("vm_tts_worker.runner")


class WorkerRunner:
    """
    Processes queued Fish & Modal book jobs with strict spend, quota, and deduplication guards:
    - Fish loop honors `cfg.fish_concurrency` (1..4 concurrent workers) with adaptive 429 shared
      cooldown & step-up so overnight chapters progress fast without triggering rate-limit loops.
    - Modal loop runs independently from Fish and sprints warm GPU windows consecutively on the
      same job unless a strictly higher-priority Modal job is waiting.
    - Single-flight dedup per `(engine, cache_key)` guarantees zero duplicate provider spend.
    """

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
        self._fish_loop_task: asyncio.Task[None] | None = None
        self._modal_loop_task: asyncio.Task[None] | None = None
        self._fish_active_tasks: set[asyncio.Task[None]] = set()
        self._modal_active_tasks: set[asyncio.Task[None]] = set()
        self._in_flight: dict[tuple[str, str], asyncio.Future[str]] = {}
        self._last_fish_job_id: str | None = None
        self._last_modal_job_id: str | None = None
        # Adaptive Fish 429 backoff state
        self._fish_cooldown_until: float = 0.0
        self._fish_throttled_cap: int | None = None
        self._fish_clean_streak: int = 0

    @property
    def active_fish_workers(self) -> int:
        return sum(1 for t in self._fish_active_tasks if not t.done())

    @property
    def active_modal_workers(self) -> int:
        return sum(1 for t in self._modal_active_tasks if not t.done())

    def effective_fish_concurrency(self) -> int:
        configured = max(1, min(4, int(self.storage.get_runtime_config().fish_concurrency)))
        if self._fish_throttled_cap is not None:
            return max(1, min(configured, self._fish_throttled_cap))
        return configured

    def start(self) -> None:
        self._stop_event.clear()
        if self._fish_loop_task is None or self._fish_loop_task.done():
            self._fish_loop_task = asyncio.create_task(self._run_fish_loop())
        if self._modal_loop_task is None or self._modal_loop_task.done():
            self._modal_loop_task = asyncio.create_task(self._run_modal_loop())

    async def stop(self) -> None:
        self._stop_event.set()
        self._wake_event.set()
        loops = [t for t in (self._fish_loop_task, self._modal_loop_task) if t is not None]
        if loops:
            _, pending = await asyncio.wait(loops, timeout=5.0)
            for t in pending:
                t.cancel()
        active = [t for t in (*self._fish_active_tasks, *self._modal_active_tasks) if not t.done()]
        if active:
            _, pending = await asyncio.wait(active, timeout=5.0)
            for t in pending:
                t.cancel()

    def notify_work_available(self) -> None:
        self._wake_event.set()

    async def run_until_idle(self, max_steps: int = 500) -> int:
        """Deterministic helper for unit/integration tests covering both Fish and Modal."""
        steps = 0
        while steps < max_steps:
            self.storage.reconcile_stalled_pausing_jobs()
            did_any = False
            # Drain Modal first (warm sprint) then Fish concurrently up to configured concurrency
            modal_picked = self.storage.pick_next_runnable_chunk(
                self._last_modal_job_id, engine="MODAL_FISH", prefer_same_job=True
            )
            if modal_picked is not None:
                job, task = modal_picked
                self._last_modal_job_id = job["job_id"]
                await self._execute_task(job, task)
                steps += 1
                did_any = True
                continue

            if time.monotonic() >= self._fish_cooldown_until:
                self.storage.requeue_waiting_provider_jobs("FISH_API")
                cap = self.effective_fish_concurrency()
                fish_batch: list[tuple[dict[str, Any], dict[str, Any]]] = []
                while len(fish_batch) < cap and steps + len(fish_batch) < max_steps:
                    picked = self.storage.pick_next_runnable_chunk(
                        self._last_fish_job_id, engine="FISH_API", prefer_same_job=False
                    )
                    if picked is None:
                        break
                    self._last_fish_job_id = picked[0]["job_id"]
                    fish_batch.append(picked)
                if fish_batch:
                    await asyncio.gather(*(self._execute_task(j, t) for j, t in fish_batch))
                    steps += len(fish_batch)
                    did_any = True

            if not did_any:
                break
        return steps

    async def _run_fish_loop(self) -> None:
        while not self._stop_event.is_set():
            self.storage.reconcile_stalled_pausing_jobs()
            now = time.monotonic()
            if now < self._fish_cooldown_until:
                wait_s = min(2.0, max(0.05, self._fish_cooldown_until - now))
                self._wake_event.clear()
                try:
                    await asyncio.wait_for(self._wake_event.wait(), timeout=wait_s)
                except asyncio.TimeoutError:
                    pass
                continue

            # Shared cooldown elapsed: auto-requeue any WAITING_PROVIDER Fish jobs
            self.storage.requeue_waiting_provider_jobs("FISH_API")

            cap = self.effective_fish_concurrency()
            spawned = 0
            while not self._stop_event.is_set() and self.active_fish_workers < cap:
                if time.monotonic() < self._fish_cooldown_until:
                    break
                picked = self.storage.pick_next_runnable_chunk(
                    self._last_fish_job_id, engine="FISH_API", prefer_same_job=False
                )
                if picked is None:
                    break
                job, task = picked
                self._last_fish_job_id = job["job_id"]
                t = asyncio.create_task(self._execute_task(job, task))
                self._fish_active_tasks.add(t)
                t.add_done_callback(self._on_fish_task_done)
                spawned += 1

            if spawned == 0:
                self._wake_event.clear()
                try:
                    await asyncio.wait_for(self._wake_event.wait(), timeout=1.5)
                except asyncio.TimeoutError:
                    pass

    def _on_fish_task_done(self, task: asyncio.Task[None]) -> None:
        self._fish_active_tasks.discard(task)
        self._wake_event.set()

    async def _run_modal_loop(self) -> None:
        while not self._stop_event.is_set():
            self.storage.reconcile_stalled_pausing_jobs()
            picked = self.storage.pick_next_runnable_chunk(
                self._last_modal_job_id, engine="MODAL_FISH", prefer_same_job=True
            )
            if picked is None:
                self._wake_event.clear()
                try:
                    await asyncio.wait_for(self._wake_event.wait(), timeout=1.5)
                except asyncio.TimeoutError:
                    pass
                continue
            job, task = picked
            self._last_modal_job_id = job["job_id"]
            t = asyncio.create_task(self._execute_task(job, task))
            self._modal_active_tasks.add(t)
            try:
                await t
            finally:
                self._modal_active_tasks.discard(t)

    def _record_fish_success(self) -> None:
        if self._fish_throttled_cap is not None:
            self._fish_clean_streak += 1
            if self._fish_clean_streak >= 4:
                self._fish_clean_streak = 0
                configured = max(1, min(4, int(self.storage.get_runtime_config().fish_concurrency)))
                if self._fish_throttled_cap < configured:
                    self._fish_throttled_cap += 1
                if self._fish_throttled_cap >= configured:
                    self._fish_throttled_cap = None

    def _record_fish_rate_limit(self, retry_after_sec: int | None) -> None:
        self._fish_clean_streak = 0
        current = self.effective_fish_concurrency()
        self._fish_throttled_cap = max(1, current - 1)
        wait_s = max(5.0, min(120.0, float(retry_after_sec or 15)))
        self._fish_cooldown_until = max(self._fish_cooldown_until, time.monotonic() + wait_s)
        logger.warning(
            "Fish 429 rate-limit: stepping concurrency -> %d, cooldown %.1fs",
            self._fish_throttled_cap,
            wait_s,
        )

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
                self._record_fish_success()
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
            if engine == "FISH_API" and err.code == "PROVIDER_RATE_LIMITED":
                self._record_fish_rate_limit(err.retry_after_sec)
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
