# OmniTrack Dev — Oracle VM Background TTS Worker

Self-hosted, spend-safe background audio worker for **Fish Audio (hosted API)** and **Modal Fish (S2 Pro)** running 24/7 on your Oracle free-tier VM (no Surface required after setup).

## Security & Cost Guarantees
- Listens on `127.0.0.1:8787` only — expose strictly through your existing private HTTPS reverse proxy or tailnet (do not open new public Oracle ports).
- Every `/api/v1` endpoint requires a revocable per-device `Authorization: Bearer <token>` stored as salted PBKDF2-SHA256 hashes (`0600`).
- Provider secrets (`FISH_API_KEY`, `MODAL_TTS_URL`, `MODAL_VOICES_URL`, `MODAL_API_KEY`) live only in owner-only `config/worker.env` on the VM — never in Git, OmniTrack backups, or API responses.
- Enforces explicit Fish `model` headers, zero blind POST retries on ambiguous errors, zero silent model fallbacks, single-flight deduplication across books, and pauses running jobs on restart (`WORKER_RESTARTED`).

## Quick Setup on Oracle VM
1. Copy `vm-tts-worker/` to `/opt/omnitrack-tts-worker` and install in a venv:
   ```bash
   python3 -m venv /opt/omnitrack-tts-worker/.venv
   /opt/omnitrack-tts-worker/.venv/bin/pip install -r /opt/omnitrack-tts-worker/requirements.txt
   ```
2. Create the private data directory and `config/worker.env` (`chmod 600`) with your provider credentials:
   ```env
   VM_TTS_BIND_HOST=127.0.0.1
   VM_TTS_PORT=8787
   FISH_API_KEY=<your-fish-api-key>
   MODAL_TTS_URL=<your-modal-tts-https-url>
   MODAL_VOICES_URL=<your-modal-voices-https-url>
   MODAL_API_KEY=<your-modal-api-key>
   ```
3. Generate a device bearer token for your phone:
   ```bash
   VM_TTS_DATA_DIR=/var/lib/omnitrack-tts-worker /opt/omnitrack-tts-worker/.venv/bin/python -m vm_tts_worker.cli token-create --device-id phone-main --label "Main Phone"
   ```
4. Install and start `systemd/omnitrack-tts-worker.service`, then enter your private HTTPS proxy URL and bearer token inside **OmniTrack+ Dev -> TTS Audio Cache -> VM Worker Settings**.
