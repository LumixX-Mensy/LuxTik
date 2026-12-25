#!/usr/bin/env python3
"""Write patches-bundle.json, the file Morphe Manager reads to find the newest LuxTik patches.

    python scripts/luxtik-index.py 1.0.0 LumixX-Mensy/LuxTik [--notes notes.md]

The description and the release notes are the version's section of CHANGELOG.md. A version without
one stops the run, so an update never comes out without saying what's new.
"""

import argparse
import json
import re
import sys
from datetime import UTC, datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def section(changelog: str, version: str) -> str:
    found = re.search(rf"^## {re.escape(version)}(?: [^\n]*)?\n(.*?)(?=^## |\Z)", changelog, re.M | re.S)
    if not found or not found[1].strip():
        raise SystemExit(f"CHANGELOG.md says nothing about {version}.")
    return found[1].strip()


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("version")
    parser.add_argument("repository")
    parser.add_argument("--notes")
    given = parser.parse_args()
    if not re.fullmatch(r"\d+\.\d+\.\d+", given.version):
        raise SystemExit(f"Not a version: {given.version}")
    news = section((ROOT / "CHANGELOG.md").read_text(encoding="utf-8").replace("\r\n", "\n"), given.version)
    head = ("Patches for TikTok 48.3.3 (com.zhiliaoapp.musically). Needs Morphe Manager 2.12.0 or newer. "
            "Keep the signing key you already use, or Android won't install the update over your LuxTik.")
    index = {
        "created_at": datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%S"),
        "description": f"LuxTik {given.version}\n\n{head}\n\n{news}",
        "download_url": f"https://github.com/{given.repository}/releases/download/v{given.version}/patches-{given.version}.mpp",
        "signature_download_url": "",
        "version": given.version,
    }
    (ROOT / "patches-bundle.json").write_text(json.dumps(index, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    if given.notes:
        Path(given.notes).write_text(f"{news}\n\n{head}\n", encoding="utf-8", newline="\n")
    print(f"patches-bundle.json: {given.version}", file=sys.stderr)


if __name__ == "__main__":
    main()
