"""Download explicitly selected candidate weights, checking pinned size/SHA-256.

Use --list first. Files are stored under git-ignored data/model-bench/models.
"""
import argparse
import hashlib
import json
import shutil
import urllib.request
from pathlib import Path


def main():
    root = Path(__file__).resolve().parents[1]
    manifest = json.loads((Path(__file__).parent / "candidate_weights.json").read_text())
    models = {m["file"]: m for m in manifest}
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("names", nargs="*", choices=list(models))
    ap.add_argument("--list", action="store_true")
    args = ap.parse_args()
    if args.list:
        for name, m in models.items():
            print(f"{name}\t{m['bytes']/1e6:.3f} MB\t{m['license']}")
        return
    if not args.names:
        ap.error("Choose model filenames explicitly, or use --list")
    for name in args.names:
        record = models[name]
        subdirectory = record.get("target", "models")
        if subdirectory not in ("models", "research"):
            raise ValueError(f"Unsupported artifact directory: {subdirectory}")
        target = root / "data/model-bench" / subdirectory
        target.mkdir(parents=True, exist_ok=True)
        path = target / name
        if not path.exists():
            with urllib.request.urlopen(record["url"], timeout=120) as source, path.with_suffix(".part").open("wb") as out:
                shutil.copyfileobj(source, out)
            downloaded = path.with_suffix(".part")
        else:
            downloaded = path
        if downloaded.stat().st_size != record["bytes"] or hashlib.sha256(downloaded.read_bytes()).hexdigest() != record["sha256"]:
            raise ValueError(f"Model size/checksum mismatch: {downloaded}")
        if downloaded != path:
            downloaded.replace(path)
        print(path)


if __name__ == "__main__":
    main()
