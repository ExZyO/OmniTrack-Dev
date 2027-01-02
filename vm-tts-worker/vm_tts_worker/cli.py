"""Admin CLI for running the OmniTrack VM TTS worker and managing per-device tokens on the Oracle VM."""

from __future__ import annotations

import argparse
import json
import logging
import sys

from aiohttp import web

from .config import load_worker_env
from .security import TokenStore
from .server import VmTtsServerApp
from .storage import WorkerStorage


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="omnitrack-tts-worker")
    parser.add_argument("--data-dir", default=None, help="Path to private worker data directory")
    sub = parser.add_subparsers(dest="cmd", required=True)

    sub.add_parser("run", help="Start the localhost HTTPS-proxied VM TTS worker")
    sub.add_parser("status", help="Show local storage and configuration summary (no secrets)")

    tc = sub.add_parser("token-create", help="Create a new per-device bearer token (shown once)")
    tc.add_argument("--device-id", default="phone-main")
    tc.add_argument("--label", default="OmniTrack Phone")

    sub.add_parser("token-list", help="List device tokens (hashes and raw values are never shown)")

    tr = sub.add_parser("token-revoke", help="Revoke a device token without deleting its queued jobs")
    tr.add_argument("token_id")

    args = parser.parse_args(argv)
    env_cfg = load_worker_env(args.data_dir)
    tokens = TokenStore(env_cfg.data_dir / "config" / "tokens.json")

    if args.cmd == "token-create":
        token_id, raw = tokens.create_token(args.device_id, args.label)
        print(f"Created token {token_id} for device '{args.device_id}'.")
        print("Copy this token into OmniTrack VM Worker Settings now — it will not be shown again:")
        print(raw)
        return 0

    if args.cmd == "token-list":
        print(json.dumps(tokens.list_tokens(), indent=2))
        return 0

    if args.cmd == "token-revoke":
        ok = tokens.revoke_token(args.token_id)
        print("Revoked." if ok else "Token not found or already revoked.")
        return 0 if ok else 1

    if args.cmd == "status":
        st = WorkerStorage(env_cfg.data_dir)
        try:
            print(
                json.dumps(
                    {
                        "bind": f"{env_cfg.bind_host}:{env_cfg.bind_port}",
                        "fishConfigured": env_cfg.fish_configured,
                        "modalConfigured": env_cfg.modal_configured,
                        "storage": st.get_storage_snapshot(),
                        "config": st.get_runtime_config().to_api_dict(),
                    },
                    indent=2,
                )
            )
        finally:
            st.close()
        return 0

    if args.cmd == "run":
        logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
        server = VmTtsServerApp(env_cfg)
        web.run_app(server.build_web_app(), host=env_cfg.bind_host, port=env_cfg.bind_port)
        return 0

    return 1


if __name__ == "__main__":
    sys.exit(main())
