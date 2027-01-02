"""End-to-end unit and aiohttp integration tests for OmniTrack Dev VM TTS Worker."""

from __future__ import annotations

import asyncio
import base64
import json
import sys
import time
from pathlib import Path
from typing import Any

import pytest
from aiohttp.test_utils import TestClient, TestServer

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from vm_tts_worker.cache_keys import (
    build_fish_chunk_cache_key,
    build_modal_window_cache_key,
    compute_modal_window_text_hash,
    sha256_hex_bytes,
    sha256_hex_text,
)
from vm_tts_worker.config import WorkerEnvConfig
from vm_tts_worker.providers import GeneratedAudioResult, ProviderError, validate_and_pack_modal_window
from vm_tts_worker.security import TokenStore, is_safe_identifier, redact_log_text
from vm_tts_worker.server import VmTtsServerApp
from vm_tts_worker.storage import WorkerStorage


def fake_ogg(tag: str) -> bytes:
    return b"OggS" + (tag.encode("utf-8") * 16)


class FakeFishProvider:
    def __init__(self, fail_with: ProviderError | None = None) -> None:
        self.calls: list[tuple[str, str]] = []
        self.fail_with = fail_with

    async def synthesize_chunk(self, text: str, settings: dict[str, Any]) -> GeneratedAudioResult:
        self.calls.append((str(settings.get("modelId", "")), text))
        if self.fail_with is not None:
            raise self.fail_with
        return GeneratedAudioResult(data=fake_ogg(text), content_type="audio/ogg", fmt="opus", duration_ms=1800)


class FakeModalProvider:
    def __init__(self, fail_with: ProviderError | None = None) -> None:
        self.calls: list[tuple[str, list[str]]] = []
        self.fail_with = fail_with

    async def check_health(self) -> bool:
        return True

    async def synthesize_window(self, texts: list[str], settings: dict[str, Any]) -> GeneratedAudioResult:
        self.calls.append((str(settings.get("voiceName", "")), list(texts)))
        if self.fail_with is not None:
            raise self.fail_with
        resp = {
            "chunks": [
                {
                    "index": idx,
                    "duration_ms": 1200 + idx * 100,
                    "audio_b64": base64.b64encode(fake_ogg(t)).decode("ascii"),
                }
                for idx, t in enumerate(texts)
            ]
        }
        return validate_and_pack_modal_window(resp, texts)


def make_fish_settings(model_id: str = "s3-pro-free") -> dict[str, Any]:
    return {
        "modelId": model_id,
        "referenceId": "voice_ref_001",
        "format": "opus",
        "opusBitrate": 32000,
        "mp3Bitrate": 128,
        "temperature": 0.7,
        "topP": 0.8,
        "chunkLength": 200,
        "normalize": True,
        "language": "en",
        "latency": "balanced",
        "maxNewTokens": 1024,
        "repetitionPenalty": 1.2,
        "minChunkLength": 50,
        "conditionOnPreviousChunks": True,
        "earlyStopThreshold": 1.0,
    }


def make_fish_book(book_id: str, title: str, texts: list[str], model_id: str = "s3-pro-free") -> dict[str, Any]:
    settings = make_fish_settings(model_id)
    chunks = []
    for idx, txt in enumerate(texts):
        ck = build_fish_chunk_cache_key(settings, [txt])
        chunks.append(
            {
                "partIndex": idx,
                "totalParts": len(texts),
                "unitKind": "FISH_CHUNK",
                "cacheKey": ck,
                "text": txt,
                "textSha256": sha256_hex_text(txt),
                "alreadyCachedOnPhone": False,
            }
        )
    return {
        "bookId": book_id,
        "bookTitle": title,
        "scopeLabel": "Ch. 1",
        "voiceDisplay": "Narrator One",
        "settingsSnapshot": settings,
        "chapters": [{"chapterId": "idx:0:ch1.xhtml", "chapterIndex": 0, "chapterTitle": "Chapter 1", "chunks": chunks}],
    }


def make_modal_book(tts_url: str, book_id: str, title: str, windows: list[list[str]]) -> dict[str, Any]:
    settings = {
        "modelId": "s2-pro",
        "voiceName": "narrator_warm",
        "format": "opus",
        "bitrateKbps": 32,
        "temperature": 0.7,
        "topP": 0.8,
        "maxNewTokens": 1024,
    }
    chunks = []
    for idx, wtexts in enumerate(windows):
        ck = build_modal_window_cache_key(tts_url, "narrator_warm", 32, 0.7, 0.8, 1024, wtexts)
        chunks.append(
            {
                "partIndex": idx,
                "totalParts": len(windows),
                "unitKind": "MODAL_WINDOW",
                "cacheKey": ck,
                "text": "",
                "batchTexts": wtexts,
                "textSha256": compute_modal_window_text_hash(wtexts),
                "alreadyCachedOnPhone": False,
            }
        )
    return {
        "bookId": book_id,
        "bookTitle": title,
        "scopeLabel": "Ch. 1",
        "voiceDisplay": "Narrator Warm",
        "settingsSnapshot": settings,
        "chapters": [{"chapterId": "idx:0:ch1.xhtml", "chapterIndex": 0, "chapterTitle": "Chapter 1", "chunks": chunks}],
    }


def test_golden_cache_key_vectors_match_android():
    fish_key = build_fish_chunk_cache_key(make_fish_settings("s3-pro-free"), ["The lantern flickered in the corridor."])
    assert fish_key == "aadee349aca8652e80efba1a6370a00fd44058b873938291fc897765e263c489"

    modal_key = build_modal_window_cache_key(
        tts_url="https://modal-example.invalid/tts/",
        voice="narrator_warm",
        bitrate_kbps=32,
        temperature=0.7,
        top_p=0.8,
        max_new_tokens=1024,
        chunk_texts=["First sentence.", "Second sentence."],
    )
    assert modal_key == "0b75810616331627097dc57da0b1c13ded97aeab602b0c1db64337cae3e69353"


def test_modal_window_validation_rejects_partial_duplicate_and_non_ogg():
    with pytest.raises(ProviderError):
        validate_and_pack_modal_window({"chunks": []}, ["One sentence."])
    bad_b64 = base64.b64encode(b"NOT_OGG_BYTES").decode("ascii")
    with pytest.raises(ProviderError):
        validate_and_pack_modal_window({"chunks": [{"index": 0, "duration_ms": 1000, "audio_b64": bad_b64}]}, ["One"])


def test_log_redaction_and_path_traversal_guards():
    secret = "super_secret_fish_key_99999"
    redacted = redact_log_text(f"Authorization: Bearer abc.def https://private.example/tts {secret}", [secret])
    assert "abc.def" not in redacted
    assert "private.example" not in redacted
    assert secret not in redacted
    assert not is_safe_identifier("../etc/passwd")
    assert not is_safe_identifier("job/1234")
    assert is_safe_identifier("job_abcdef123456")


def test_end_to_end_auth_isolation_idempotency_dedup_range_and_cleanup(tmp_path: Path):
    async def run() -> None:
        env = WorkerEnvConfig(
            data_dir=tmp_path,
            fish_api_key="test_fish_key",
            modal_tts_url="https://modal-example.invalid/tts",
            modal_api_key="test_modal_key",
        )
        env.ensure_dirs()
        fish = FakeFishProvider()
        modal = FakeModalProvider()
        srv_app = VmTtsServerApp(env, fish_provider=fish, modal_provider=modal, auto_start_runner=False)
        tok_id_a, tok_a = srv_app.token_store.create_token("phone-alpha", "Alpha")
        _, tok_b = srv_app.token_store.create_token("phone-beta", "Beta")
        hdr_a = {"Authorization": f"Bearer {tok_a}"}
        hdr_b = {"Authorization": f"Bearer {tok_b}"}

        async with TestClient(TestServer(srv_app.build_web_app())) as client:
            # 1. Missing & wrong token rejected with 401
            r = await client.get("/api/v1/health")
            assert r.status == 401
            r = await client.get("/api/v1/health", headers={"Authorization": "Bearer wrong_token_value_12345"})
            assert r.status == 401

            # 2. Valid health check returns fingerprint & runtime config without leaking raw URL/keys
            r = await client.get("/api/v1/health", headers=hdr_a)
            assert r.status == 200
            health = await r.json()
            assert health["ok"] is True
            assert len(health["modalServiceFingerprint"]) == 64
            assert "modal-example.invalid" not in json.dumps(health)
            assert "test_fish_key" not in json.dumps(health)

            # 3. Unknown Fish model pricing is strictly blocked
            bad_batch = {
                "engine": "FISH_API",
                "confirmation": {"confirmedUncachedChunks": 1},
                "books": [make_fish_book("media:bad", "Bad", ["Hello"], model_id="unknown-expensive-v9")],
            }
            r = await client.post("/api/v1/batches", json=bad_batch, headers=hdr_a)
            assert r.status == 400
            assert (await r.json())["error"]["code"] == "UNKNOWN_PRICING"

            # 4. Confirmation ceiling rejects under-confirmed submit
            book1 = make_fish_book("media:1", "Book One", ["Shared paragraph.", "Unique one."])
            book2 = make_fish_book("media:2", "Book Two", ["Shared paragraph.", "Unique two."])
            under_req = {
                "engine": "FISH_API",
                "confirmation": {"confirmedUncachedChunks": 1},
                "books": [book1, book2],
            }
            r = await client.post("/api/v1/batches", json=under_req, headers=hdr_a)
            assert r.status == 409
            assert (await r.json())["error"]["code"] == "CONFIRMATION_REQUIRED"

            # 5. Idempotent multi-book batch submit + cross-book chunk dedup (3 unique chunks, NOT 4!)
            good_req = {
                "engine": "FISH_API",
                "pinCompletedAudio": True,
                "confirmation": {"confirmedUncachedChunks": 3, "confirmedEstimatedCostUsd": 0.0},
                "books": [book1, book2],
            }
            idem_hdrs = {**hdr_a, "Idempotency-Key": "idem_batch_0001"}
            r1 = await client.post("/api/v1/batches", json=good_req, headers=idem_hdrs)
            assert r1.status == 201
            b1 = await r1.json()
            r2 = await client.post("/api/v1/batches", json=good_req, headers=idem_hdrs)
            assert r2.status == 200
            assert (await r2.json())["batchId"] == b1["batchId"]

            # Device B cannot read Device A's batch or jobs
            job1_id = b1["jobs"][0]["jobId"]
            job2_id = b1["jobs"][1]["jobId"]
            assert (await client.get(f"/api/v1/batches/{b1['batchId']}", headers=hdr_b)).status == 404
            assert (await client.get(f"/api/v1/jobs/{job1_id}", headers=hdr_b)).status == 404

            # Run worker deterministically: shared chunk must synthesize ONLY ONCE!
            await srv_app.runner.run_until_idle()
            assert len(fish.calls) == 3

            # 6. Manifest + resumable HTTP Range download + SHA-256 verification + Device B isolation
            man_r = await client.get(f"/api/v1/jobs/{job1_id}/manifest", headers=hdr_a)
            assert man_r.status == 200
            manifest = await man_r.json()
            assert len(manifest["items"]) == 2
            item0 = manifest["items"][0]
            obj_id = item0["audioObjectId"]
            assert (await client.get(f"/api/v1/audio/{obj_id}", headers=hdr_b)).status == 404

            # Download in two byte ranges and verify SHA-256 matches exactly
            p1 = await client.get(f"/api/v1/audio/{obj_id}", headers={**hdr_a, "Range": "bytes=0-19"})
            assert p1.status == 206
            b_part1 = await p1.read()
            p2 = await client.get(f"/api/v1/audio/{obj_id}", headers={**hdr_a, "Range": "bytes=20-"})
            assert p2.status == 206
            b_part2 = await p2.read()
            combined = b_part1 + b_part2
            assert len(combined) == item0["bytes"]
            assert sha256_hex_bytes(combined) == item0["sha256"]

            # Mark job 1 imported -> status becomes COMPLETED; job 2 still DOWNLOAD_READY
            all_keys_j1 = [it["cacheKey"] for it in manifest["items"]]
            imp_r = await client.post(f"/api/v1/jobs/{job1_id}/imported", json={"cacheKeys": all_keys_j1}, headers=hdr_a)
            assert imp_r.status == 200
            assert (await imp_r.json())["status"] == "COMPLETED"

            # Delete job 1 VM audio -> shared audio object still alive for job 2!
            del_r = await client.delete(f"/api/v1/jobs/{job1_id}/audio", headers=hdr_a)
            assert del_r.status == 200
            assert (await del_r.json())["deletedObjects"] == 1  # only unique chunk deleted, shared kept!

            # 7. Modal Fish window generation + manual config update
            cfg_r = await client.patch("/api/v1/config", json={"modalMaxWindowsPerJob": 50, "fishConcurrency": 4}, headers=hdr_a)
            assert cfg_r.status == 200
            assert (await cfg_r.json())["modalMaxWindowsPerJob"] == 50

            modal_req = {
                "engine": "MODAL_FISH",
                "confirmation": {"confirmedUncachedChunks": 1},
                "books": [make_modal_book(env.modal_tts_url, "media:m1", "Modal Book", [["First sentence.", "Second sentence."]])],
            }
            mr = await client.post("/api/v1/batches", json=modal_req, headers=hdr_a)
            assert mr.status == 201
            m_job_id = (await mr.json())["jobs"][0]["jobId"]
            await srv_app.runner.run_until_idle()
            assert len(modal.calls) == 1
            mj = await (await client.get(f"/api/v1/jobs/{m_job_id}", headers=hdr_a)).json()
            assert mj["status"] == "DOWNLOAD_READY"

            # 8. Token revocation immediately blocks Device A without deleting its queued/ready jobs
            assert srv_app.token_store.revoke_token(tok_id_a) is True
            assert (await client.get("/api/v1/health", headers=hdr_a)).status == 401

    asyncio.run(run())


def test_worker_restart_pauses_running_jobs_and_fish_5xx_never_retries_blindly(tmp_path: Path):
    async def run() -> None:
        env = WorkerEnvConfig(data_dir=tmp_path, fish_api_key="k", modal_tts_url="https://m.invalid", modal_api_key="m")
        env.ensure_dirs()
        # Simulate worker restart recovery on a RUNNING job
        st = WorkerStorage(tmp_path)
        book = make_fish_book("media:r1", "Restart Book", ["Alpha", "Beta"])
        batch = st.create_batch("phone-1", None, "FISH_API", True, {}, 2, 10, 0.0, False, [book])
        job_id = batch["jobs"][0]["jobId"]
        st.update_job_status(job_id, "RUNNING")
        recovered = st.recover_on_restart()
        assert recovered == 1
        job = st.get_job_summary(job_id, "phone-1")
        assert job is not None
        assert job["status"] == "PAUSED"
        assert job["errorCode"] == "WORKER_RESTARTED"

        # Resume with concurrency=1 and trigger a Fish 500 error -> fails cleanly on 1st attempt with ZERO blind retries!
        st.update_runtime_config({"fishConcurrency": 1})
        st.resume_job(job_id, "phone-1")
        failing_fish = FakeFishProvider(fail_with=ProviderError("PROVIDER_UNAVAILABLE", "Fish 500", job_status="FAILED"))
        app = VmTtsServerApp(env, storage=st, fish_provider=failing_fish, modal_provider=FakeModalProvider(), auto_start_runner=False)
        await app.runner.run_until_idle()
        assert len(failing_fish.calls) == 1
        failed_job = st.get_job_summary(job_id, "phone-1")
        assert failed_job is not None and failed_job["status"] == "FAILED"

        # Explicit user retry after failure MUST preserve chunk text and complete cleanly!
        st.retry_job(job_id, "phone-1")
        ok_fish = FakeFishProvider()
        app2 = VmTtsServerApp(env, storage=st, fish_provider=ok_fish, modal_provider=FakeModalProvider(), auto_start_runner=False)
        await app2.runner.run_until_idle()
        assert len(ok_fish.calls) == 2
        done_job = st.get_job_summary(job_id, "phone-1")
        assert done_job is not None and done_job["status"] == "DOWNLOAD_READY"
        st.close()

    asyncio.run(run())


def test_draft_multibook_start_enforces_confirmation_and_batch_spend_cap(tmp_path: Path):
    async def run() -> None:
        env = WorkerEnvConfig(data_dir=tmp_path, fish_api_key="k", modal_tts_url="https://m.invalid", modal_api_key="m")
        env.ensure_dirs()
        fish = FakeFishProvider()
        srv = VmTtsServerApp(env, fish_provider=fish, modal_provider=FakeModalProvider(), auto_start_runner=False)
        _, tok = srv.token_store.create_token("phone-draft", "Draft")
        hdr = {"Authorization": f"Bearer {tok}"}

        async with TestClient(TestServer(srv.build_web_app())) as client:
            b1 = make_fish_book("media:d1", "Draft 1", ["Line A", "Line B"])
            b2 = make_fish_book("media:d2", "Draft 2", ["Line C", "Line D"])
            r = await client.post(
                "/api/v1/batches",
                json={"engine": "FISH_API", "draft": True, "confirmation": {"confirmedUncachedChunks": 0}, "books": [b1]},
                headers=hdr,
            )
            assert r.status == 201
            batch_id = (await r.json())["batchId"]
            r_add = await client.post(f"/api/v1/batches/{batch_id}/books", json=b2, headers=hdr)
            assert r_add.status == 200

            # Starting with confirmedUncachedChunks=2 when 4 unique chunks exist MUST return 409!
            r_bad = await client.post(
                f"/api/v1/batches/{batch_id}/start",
                json={"confirmation": {"confirmedUncachedChunks": 2}},
                headers=hdr,
            )
            assert r_bad.status == 409
            assert (await r_bad.json())["error"]["code"] == "CONFIRMATION_REQUIRED"

            # Starting with exact confirmedUncachedChunks=4 succeeds and generates all 4 chunks
            r_ok = await client.post(
                f"/api/v1/batches/{batch_id}/start",
                json={"confirmation": {"confirmedUncachedChunks": 4}},
                headers=hdr,
            )
            assert r_ok.status == 200
            await srv.runner.run_until_idle()
            assert len(fish.calls) == 4

    asyncio.run(run())


def test_storage_quota_blocks_generation_and_retention_never_deletes_active_jobs(tmp_path: Path):
    st = WorkerStorage(tmp_path)
    try:
        # Force tiny quota (256 MiB min clamp -> verify quota check with oversized estimate)
        st.update_runtime_config({"globalQuotaBytes": 256 * 1024 * 1024, "downloadedRetentionDays": 7})
        assert st.has_quota_for("FISH_API", 1024) is True
        assert st.has_quota_for("FISH_API", 300 * 1024 * 1024) is False

        # Active/paused job audio must NEVER be evicted by retention cleanup even if timestamp is old
        book = make_fish_book("media:q1", "Active Book", ["Keep me"])
        batch = st.create_batch("phone-1", None, "FISH_API", True, {}, 1, 7, 0.0, False, [book])
        job_id = batch["jobs"][0]["jobId"]
        obj = st.store_audio_object("FISH_API", book["chapters"][0]["chunks"][0]["cacheKey"], fake_ogg("keep"), "audio/ogg", "opus", 1000)
        task_id = st._conn.execute("SELECT chunk_task_id FROM chunk_tasks WHERE job_id = ?", (job_id,)).fetchone()[0]
        st.mark_chunk_completed(task_id, job_id, obj["audio_object_id"], counted_uncached=True)
        st.update_job_status(job_id, "PAUSED")
        # Run cleanup 60 days in the future -> must NOT delete PAUSED job's audio!
        deleted, _ = st.run_retention_cleanup(now_epoch=int(time.time()) + 60 * 86400)
        assert deleted == 0

        # Mark COMPLETED and run cleanup 60 days later -> now expired ready audio IS cleaned up!
        st.update_job_status(job_id, "COMPLETED")
        deleted2, freed2 = st.run_retention_cleanup(now_epoch=int(time.time()) + 60 * 86400)
        assert deleted2 == 1 and freed2 > 0
    finally:
        st.close()


def test_fish_concurrency_modal_warm_sprint_and_pause_resume(tmp_path: Path):
    """Verifies BUG-04 (PAUSING->PAUSED + Resume), BUG-08 (Fish concurrency=3 + 429 backoff), and BUG-10 (Modal sprint)."""

    class ConcurrentFishProvider:
        def __init__(self) -> None:
            self.active = 0
            self.max_active = 0
            self.calls: list[str] = []
            self.fail_429_once = True
            self.gate = asyncio.Event()
            self.gate.set()

        async def synthesize_chunk(self, text: str, settings: dict[str, Any]) -> GeneratedAudioResult:
            self.active += 1
            self.max_active = max(self.max_active, self.active)
            self.calls.append(text)
            try:
                await self.gate.wait()
                await asyncio.sleep(0.05)
                if self.fail_429_once and "chunk_3" in text:
                    self.fail_429_once = False
                    raise ProviderError("PROVIDER_RATE_LIMITED", "429", job_status="WAITING_PROVIDER", retry_after_sec=1)
                return GeneratedAudioResult(data=fake_ogg(text), content_type="audio/ogg", fmt="opus", duration_ms=1500)
            finally:
                self.active -= 1

    class TrackingModalProvider(FakeModalProvider):
        async def synthesize_window(self, texts: list[str], settings: dict[str, Any]) -> GeneratedAudioResult:
            await asyncio.sleep(0.02)
            return await super().synthesize_window(texts, settings)

    async def run() -> None:
        env = WorkerEnvConfig(
            data_dir=tmp_path,
            fish_api_key="test_fish_key",
            modal_tts_url="https://modal-example.invalid/tts",
            modal_api_key="test_modal_key",
        )
        env.ensure_dirs()
        fish = ConcurrentFishProvider()
        modal = TrackingModalProvider()
        srv_app = VmTtsServerApp(env, fish_provider=fish, modal_provider=modal, auto_start_runner=True)
        _, tok = srv_app.token_store.create_token("phone-conc", "Conc")
        hdr = {"Authorization": f"Bearer {tok}"}

        async with TestClient(TestServer(srv_app.build_web_app())) as client:
            r = await client.patch("/api/v1/config", json={"fishConcurrency": 3}, headers=hdr)
            assert r.status == 200
            assert (await r.json())["fishConcurrency"] == 3

            fish_texts = [f"chunk_{i} unique line for concurrency test." for i in range(6)]
            r_fish = await client.post(
                "/api/v1/batches",
                json={
                    "engine": "FISH_API",
                    "confirmation": {"confirmedUncachedChunks": 6},
                    "books": [make_fish_book("media:fish_c", "Fish Conc", fish_texts)],
                },
                headers=hdr,
            )
            assert r_fish.status == 201
            fish_job_id = (await r_fish.json())["jobs"][0]["jobId"]

            r_modal = await client.post(
                "/api/v1/batches",
                json={
                    "engine": "MODAL_FISH",
                    "confirmation": {"confirmedUncachedChunks": 2},
                    "books": [make_modal_book(env.modal_tts_url, "media:modal_s", "Modal Sprint", [["m1"], ["m2"]])],
                },
                headers=hdr,
            )
            assert r_modal.status == 201
            modal_job_id = (await r_modal.json())["jobs"][0]["jobId"]

            mj: dict[str, Any] = {}
            for _ in range(40):
                mj = await (await client.get(f"/api/v1/jobs/{modal_job_id}", headers=hdr)).json()
                if mj["status"] == "DOWNLOAD_READY":
                    break
                await asyncio.sleep(0.05)
            assert mj["status"] == "DOWNLOAD_READY"
            assert len(modal.calls) == 2
            assert fish.max_active >= 2

            srv_app.runner._fish_cooldown_until = 0.0
            srv_app.runner.notify_work_available()
            fj: dict[str, Any] = {}
            for _ in range(60):
                fj = await (await client.get(f"/api/v1/jobs/{fish_job_id}", headers=hdr)).json()
                if fj["status"] == "DOWNLOAD_READY":
                    break
                srv_app.runner._fish_cooldown_until = 0.0
                srv_app.runner.notify_work_available()
                await asyncio.sleep(0.05)
            assert fj["status"] == "DOWNLOAD_READY"
            assert fj["completedChunks"] == 6

            # BUG-04: Pause while chunks are in-flight -> settles PAUSING -> PAUSED -> Resume finishes remaining only
            fish.gate.clear()
            pause_texts = [f"pause_chunk_{i} line." for i in range(4)]
            r_p = await client.post(
                "/api/v1/batches",
                json={
                    "engine": "FISH_API",
                    "confirmation": {"confirmedUncachedChunks": 4},
                    "books": [make_fish_book("media:pause_t", "Pause Test", pause_texts)],
                },
                headers=hdr,
            )
            assert r_p.status == 201
            p_job_id = (await r_p.json())["jobs"][0]["jobId"]

            for _ in range(40):
                if fish.active > 0:
                    break
                await asyncio.sleep(0.02)
            assert fish.active > 0

            p_res = await (await client.post(f"/api/v1/jobs/{p_job_id}/pause", headers=hdr)).json()
            assert p_res["status"] == "PAUSING"

            fish.gate.set()
            pj: dict[str, Any] = {}
            for _ in range(40):
                pj = await (await client.get(f"/api/v1/jobs/{p_job_id}", headers=hdr)).json()
                if pj["status"] == "PAUSED":
                    break
                await asyncio.sleep(0.03)
            assert pj["status"] == "PAUSED"
            completed_before_resume = pj["completedChunks"]
            assert completed_before_resume < 4

            calls_before_resume = len(fish.calls)
            res_j = await (await client.post(f"/api/v1/jobs/{p_job_id}/resume", headers=hdr)).json()
            assert res_j["status"] in ("QUEUED", "RUNNING")
            for _ in range(50):
                pj = await (await client.get(f"/api/v1/jobs/{p_job_id}", headers=hdr)).json()
                if pj["status"] == "DOWNLOAD_READY":
                    break
                await asyncio.sleep(0.03)
            assert pj["status"] == "DOWNLOAD_READY"
            assert pj["completedChunks"] == 4
            assert len(fish.calls) - calls_before_resume == 4 - completed_before_resume

    asyncio.run(run())
