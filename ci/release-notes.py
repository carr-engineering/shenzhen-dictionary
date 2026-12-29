#!/usr/bin/env python3
"""Writes the release notes of one release from the commits since the previous release tag.

    python3 ci/release-notes.py <previous tag or ""> <out dir>

Each commit subject is one note. A store gets only the commits that change what it ships, judged
by the files a commit touches:

- commits touching only CI, docs, tests, the store folder or other repositories' inputs are left out
  of every store's notes (they stay in the GitHub release);
- Android-only changes (androidMain, the Android manifest, the voice module) are left out of the
  App Store notes, iOS-only changes (iosMain, iosApp) out of the Play notes, and Web-only changes
  (wasmJsMain) out of both.

Hand-written store notes replace the generated ones for one release: put them in
store/release-notes/after-<previous tag>/play-en-US.txt and appstore-en-US.txt. They apply only to the
release that follows that tag.

Writes:
  <out>/github.md            every commit since the previous release (GitHub Release body)
  <out>/play-en-US.txt       Play "What's new", at most 500 characters
  <out>/appstore-en-US.txt   App Store "What's New in This Version", at most 4000 characters
"""
import subprocess
import sys
from pathlib import Path

PLAY_LIMIT = 500
APPSTORE_LIMIT = 4000
GENERIC = "Improvements and fixes."

# Paths that never change what a store ships.
NOT_SHIPPED = (".github/", "ci/", "docs/", "store/", "contract/", "pipeline/sources/", "README", "LICENSE",
               ".gitignore", "app/ocr-baseline/", "app/speech/")
ANDROID_ONLY = ("/androidMain/", "/androidUnitTest/", "/androidInstrumentedTest/",
                "/androidHostTest/", "/androidDeviceTest/", "app/androidApp/", "app/core-native/", "app/voice/")
IOS_ONLY = ("/iosMain/", "/iosTest/", "app/iosApp/")
WEB_ONLY = ("/wasmJsMain/", "/wasmJsTest/", "app/tools/serve-web.mjs", "app/tools/web-precompress.mjs",
            "app/tools/stage-web-fonts.py")
TEST = ("/commonTest/", "/jvmTest/", "/test/", "test_")


def git(*args: str) -> str:
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout


def commits(previous: str) -> list[tuple[str, list[str]]]:
    span = f"{previous}..HEAD" if previous else "HEAD"
    out = git("log", "--no-merges", "--reverse", "--format=%x00%s", "--name-only", span)
    result = []
    for block in out.split("\x00")[1:]:
        lines = [line for line in block.splitlines() if line.strip()]
        if lines:
            result.append((lines[0].strip(), lines[1:]))
    return result


def ships_to(files: list[str], platform: str) -> bool:
    shipped = [f for f in files if not f.startswith(NOT_SHIPPED) and not any(t in f for t in TEST)]
    if not shipped:
        return False
    def only(kind: tuple[str, ...]) -> bool:
        return all(any(k in f or f.startswith(k) for k in kind) for f in shipped)
    if only(WEB_ONLY):
        return False
    if platform == "ios" and only(ANDROID_ONLY):
        return False
    if platform == "android" and only(IOS_ONLY):
        return False
    return True


def bullets(subjects: list[str], limit: int) -> str:
    """As many notes as fit in [limit] characters, then how many more there are."""
    if not subjects:
        return GENERIC
    lines: list[str] = []
    for i, subject in enumerate(subjects):
        line = f"• {subject.rstrip('.')}."
        rest = len(subjects) - i - 1
        tail = f"\n…and {rest} more improvement{'s' if rest != 1 else ''}." if rest else ""
        candidate = "\n".join(lines + [line])
        if len(candidate + tail) > limit:
            more = len(subjects) - i
            return "\n".join(lines + [f"…and {more} more improvement{'s' if more != 1 else ''}."]) if lines else GENERIC
        lines.append(line)
    return "\n".join(lines)


def main() -> None:
    previous, out = sys.argv[1], Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    log = commits(previous)
    github = ["## Changes", ""] + [f"- {subject}" for subject, _ in log]
    if previous:
        github += ["", f"Since {previous}."]
    (out / "github.md").write_text("\n".join(github) + "\n", encoding="utf-8")
    play = bullets([s for s, files in log if ships_to(files, "android")], PLAY_LIMIT)
    appstore = bullets([s for s, files in log if ships_to(files, "ios")], APPSTORE_LIMIT)
    written = Path(__file__).resolve().parent.parent / "store" / "release-notes" / f"after-{previous}"
    if previous and (written / "play-en-US.txt").is_file():
        play = (written / "play-en-US.txt").read_text(encoding="utf-8").strip()
    if previous and (written / "appstore-en-US.txt").is_file():
        appstore = (written / "appstore-en-US.txt").read_text(encoding="utf-8").strip()
    assert len(play) <= PLAY_LIMIT and len(appstore) <= APPSTORE_LIMIT, "store notes too long"
    (out / "play-en-US.txt").write_text(play, encoding="utf-8")
    (out / "appstore-en-US.txt").write_text(appstore, encoding="utf-8")
    for name in ("github.md", "play-en-US.txt", "appstore-en-US.txt"):
        print(f"--- {name}\n{(out / name).read_text(encoding='utf-8')}\n")


if __name__ == "__main__":
    main()
