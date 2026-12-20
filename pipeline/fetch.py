#!/usr/bin/env python3
# /// script
# requires-python = ">=3.10"
# dependencies = ["py7zr==1.1.4"]
# ///
"""Fetch the large third-party inputs pinned in sources.lock.json into pipeline/sources/ (PIPE-162).

    uv run pipeline/fetch.py            # download what is missing, verify SHA-256
    uv run pipeline/fetch.py --update   # (re)record size + SHA-256 of what was downloaded

A source with an `extract` entry is an archive: its `member` is unpacked to `extract.file` and
checked against `extract.sha256` (7z through py7zr, the only archive format pinned this way).
"""
from __future__ import annotations

import hashlib
import json
import sys
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
LOCK = HERE / "sources.lock.json"
DEST = HERE / "sources"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while chunk := f.read(1 << 20):
            h.update(chunk)
    return h.hexdigest()


def download(url: str, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(path.suffix + ".part")
    req = urllib.request.Request(url, headers={"User-Agent": "dataset-pipeline-fetch/1"})
    with urllib.request.urlopen(req, timeout=120) as r, open(tmp, "wb") as f:
        while chunk := r.read(1 << 20):
            f.write(chunk)
    tmp.replace(path)


def extract(archive: Path, member: str, path: Path) -> None:
    import shutil
    import tempfile

    import py7zr

    with tempfile.TemporaryDirectory(dir=archive.parent) as tmp:
        with py7zr.SevenZipFile(archive) as z:
            z.extract(path=tmp, targets=[member])
        path.parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(Path(tmp) / member), path)


def check_extract(name: str, src: dict, update: bool) -> bool:
    ex = src["extract"]
    path = DEST / ex["file"]
    if not path.exists() or (not update and ex.get("sha256") and sha256_file(path) != ex["sha256"]):
        print(f"unpack {name}: {ex['member']}", flush=True)
        extract(DEST / src["file"], ex["member"], path)
    digest = sha256_file(path)
    if update or not ex.get("sha256"):
        ex["sha256"] = digest
        ex["size"] = path.stat().st_size
        print(f"pinned {name}/{ex['member']}: {digest}")
    elif digest != ex["sha256"]:
        print(f"HASH MISMATCH {name}/{ex['member']}: expected {ex['sha256']} got {digest}")
        return False
    return True


def main(argv: list[str]) -> int:
    update = "--update" in argv
    lock = json.loads(LOCK.read_text("utf-8"))
    ok = True
    for name, src in sorted(lock["sources"].items()):
        path = DEST / src["file"]
        if not path.exists():
            print(f"fetch  {name}: {src['url']}", flush=True)
            try:
                download(src["url"], path)
            except Exception as e:  # noqa: BLE001
                print(f"FAILED {name}: {e}")
                ok = ok and bool(src.get("optional"))
                continue
        digest = sha256_file(path)
        if update or not src.get("sha256"):
            src["sha256"] = digest
            src["size"] = path.stat().st_size
            print(f"pinned {name}: {digest}")
        elif digest != src["sha256"]:
            print(f"HASH MISMATCH {name}: expected {src['sha256']} got {digest}")
            ok = False
            continue
        else:
            print(f"ok     {name}")
        if "extract" in src:
            ok = check_extract(name, src, update) and ok
    LOCK.write_text(json.dumps(lock, ensure_ascii=False, indent=2, sort_keys=True) + "\n", "utf-8")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
