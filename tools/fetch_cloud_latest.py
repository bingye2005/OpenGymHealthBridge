#!/usr/bin/env python3
"""Fetch latest synced training snapshot, prompt, and 7-day diagnostic dump
from the user's private Cloudflare Worker into synced_data/.
"""

import json
import os
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CRED_PATH = os.path.join(ROOT, "cloud-sync", ".sync-credentials.json")
OUT_DIR = os.path.join(ROOT, "synced_data")


def fetch(url: str, token: str) -> str:
    req = urllib.request.Request(
        url,
        headers={
            "Authorization": f"Bearer {token}",
            "User-Agent": "OpenGymHealthBridge-Fetcher/1.0",
        },
    )
    with urllib.request.urlopen(req, timeout=20) as resp:
        return resp.read().decode("utf-8")


def main() -> None:
    with open(CRED_PATH, "r", encoding="utf-8-sig") as f:
        cred = json.load(f)
    base = cred["syncUrl"].rstrip("/")
    token = cred["syncToken"]
    os.makedirs(OUT_DIR, exist_ok=True)

    for endpoint, fname in [
        ("/latest/meta", "latest_meta.json"),
        ("/latest/prompt", "latest_prompt.md"),
        ("/latest/diagnostic", "latest_diagnostic.txt"),
        ("/latest", "latest_snapshot.json"),
    ]:
        try:
            data = fetch(base + endpoint, token)
            out_path = os.path.join(OUT_DIR, fname)
            with open(out_path, "w", encoding="utf-8") as f:
                f.write(data)
            print(f"OK {endpoint} -> {out_path} ({len(data)} chars)")
        except Exception as exc:
            print(f"SKIP {endpoint}: {exc}")


if __name__ == "__main__":
    main()
