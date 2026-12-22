"""Build local, range-loaded Han fonts from the app's pinned OFL sources."""
import hashlib
import json
from pathlib import Path
import runpy
from tempfile import TemporaryDirectory

from fontTools.ttLib import TTFont

ROOT = Path(__file__).resolve().parents[3]
APP = ROOT / "app"
OUT = ROOT / "pipeline/out/hanzi-review/fonts"
CACHE = APP / "composeApp/build/web/font-cache"
STAGER = APP / "tools/stage-web-fonts.py"


def han(cp):
    return (0x2E80 <= cp <= 0x2FFF or 0x3005 <= cp <= 0x3007 or 0x31C0 <= cp <= 0x31EF
            or 0x3400 <= cp <= 0x4DBF or 0x4E00 <= cp <= 0x9FFF or 0xF900 <= cp <= 0xFAFF
            or 0x20000 <= cp <= 0x3347F)


def build():
    tools = runpy.run_path(str(STAGER))
    version = hashlib.sha256(Path(__file__).read_bytes() + STAGER.read_bytes()).hexdigest()
    index = OUT / "index.json"
    if index.exists():
        info = json.loads(index.read_text())
        if info["version"] == version and all((OUT / f).exists() and tools["sha256"](OUT / f) == digest
                                               for f, digest in info["files"].items()):
            return set(info["points"])
    CACHE.mkdir(parents=True, exist_ok=True)
    OUT.mkdir(parents=True, exist_ok=True)
    noto, directory, *_ = tools["VARIANTS"]["sc"]
    sources = [(noto, tools["HOST"] + directory + "/")]
    sources.extend((f, tools["PLANGOTHIC"]) for f in tools["RARE_SOURCES"])
    with TemporaryDirectory(dir=OUT) as tmp:
        staging = Path(tmp)
        seen, rules, credits = set(), [], []
        for n, (file, url) in enumerate(sources):
            source = str(CACHE / file)
            tools["fetch"](url + file, source)
            with TTFont(source, lazy=True) as original:
                points = {cp for cp in original.getBestCmap() if han(cp)} - seen
                credits.append(file + "\n" + original["name"].getDebugName(0))
            # Each page loads independently. Include characters beyond today's snapshot
            # so pasted text, future reviews and new IDS operands use the same fallback.
            for page in sorted({cp >> 12 for cp in points}):
                subset = {cp for cp in points if cp >> 12 == page}
                if not subset:
                    continue
                raw = staging / ("page" + Path(file).suffix)
                tools["subset"](source, subset, str(raw), family=f"SZDict Review Han {n} {page}")
                with TTFont(raw, recalcTimestamp=False) as face:
                    face.flavor = "woff"
                    target = staging / "page.woff"
                    face.save(target)
                raw.unlink()
                with TTFont(target) as face:
                    if set(face.getBestCmap()) != subset:
                        raise ValueError(f"Coverage changed in {file} page {page}")
                name = "han-" + tools["sha256"](target)[:20] + ".woff"
                target.rename(staging / name)
                ranges = ",".join("U+" + r for r in tools["ranges"](subset).split(","))
                rules.append(f'@font-face{{font-family:"Review Han";src:url("{name}") format("woff");'
                             f'font-display:swap;unicode-range:{ranges}}}')
                seen.update(subset)
                print(file, page, len(subset), flush=True)
        license_file = APP / "composeApp/src/commonMain/composeResources/files/source-sans-3-OFL.md"
        ofl = license_file.read_text().split("\n", 1)[1]
        (staging / "license.txt").write_text("\n\n".join(credits) + "\n" + ofl)
        (staging / "han.css").write_text("\n".join(rules))
        files = {f.name: tools["sha256"](f) for f in staging.iterdir()}
        for name in files:
            (staging / name).replace(OUT / name)
        info = dict(version=version, points=sorted(seen), files=files)
        (staging / "index.json").write_text(json.dumps(info))
        (staging / "index.json").replace(index)
        return seen


if __name__ == "__main__":
    print(len(build()), "covered code points")
