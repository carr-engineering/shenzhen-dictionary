#!/usr/bin/env python3
"""Copy the grammar lessons and the HSK grammar points from a checkout of hsk-syllabus-vocabulary-parser
into pipeline/sources-pinned/grammar/, the committed input of `build_packs.py --only grammar`.

    <parser>/.venv/bin/python pipeline/packs/pin_grammar.py ../hsk-syllabus-vocabulary-parser

The lessons that AI wrote stay behind (user decision 2026-12-25): the app has only lessons adapted from a source.
It needs the parser's own package (its lesson reader), so run it with the parser's interpreter.
"""
from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from datetime import date
from pathlib import Path

DEST = Path(__file__).resolve().parents[1] / "sources-pinned" / "grammar"
LESSON_FIELDS = ("lesson_id", "title", "hsk_levels", "hsk_grammar_point_ids", "author", "source",
                 "show_for_word_ids", "see_also", "patterns", "explanation", "examples")
AI_WRITTEN = "Original editorial draft"     # how the author of a lesson without a source begins


def main() -> None:
    parser = Path(sys.argv[1]).resolve()
    sys.path.insert(0, str(parser / "src"))
    from hsk_pipeline.library.source_sample import read_sample

    lessons = sorted((read_sample(p) for p in (parser / "lessons").glob("*.md")), key=lambda s: s["lesson_id"])
    drafts = [s for s in lessons if s["author"].startswith(AI_WRITTEN)]
    lessons = [s for s in lessons if s not in drafts]
    points = json.loads((parser / "hsk_grammar_points_localized.json").read_text("utf-8"))["points"]
    DEST.mkdir(parents=True, exist_ok=True)
    files = {
        "lessons.jsonl": "".join(json.dumps({k: s[k] for k in LESSON_FIELDS}, ensure_ascii=False, sort_keys=True) + "\n"
                                 for s in lessons),
        "points.jsonl": "".join(json.dumps(p, ensure_ascii=False, sort_keys=True) + "\n" for p in points),
    }

    def git(*args: str) -> str:
        return subprocess.run(["git", "-C", str(parser), *args], capture_output=True, text=True, check=True).stdout.strip()

    dirty = " (working tree had uncommitted changes)" if git("status", "--porcelain") else ""
    note = ["HSK parser repository https://github.com/Punpuf/hsk-syllabus-vocabulary-parser",
            f"commit {git('rev-parse', 'HEAD')}{dirty}, copied on {date.today().isoformat()} by pipeline/packs/pin_grammar.py"]
    for name, text in files.items():
        (DEST / name).write_text(text, "utf-8")
        note.append(f"{hashlib.sha256(text.encode()).hexdigest()}  {name}")
    (DEST / "VERSION.txt").write_text("\n".join(note) + "\n", "utf-8")
    print(f"{len(lessons)} lessons, {len(points)} points -> {DEST} ({len(drafts)} AI-written lessons left out)")


if __name__ == "__main__":
    main()
