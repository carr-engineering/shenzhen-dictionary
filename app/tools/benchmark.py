#!/usr/bin/env python3
"""The speed benchmark (PERF-110): every screen and action of the app, several runs, compared with the saved times.

  tools/benchmark.py ios                 build, run 5 times on the SZ iPhone simulator, compare
  tools/benchmark.py android             the same on the connected phone, as an app of its own beside the real one
  tools/benchmark.py ios --save          keep these times as the ones to compare with from now on
  tools/benchmark.py ios --no-build      run the build that is already there

The app drives itself (composeApp/src/benchmark/on, compiled only with -Pbenchmark=true) and prints a line per step.
Exit code 1: a step became slower than the saved time by more than its usual spread, or did not finish.
"""
import argparse, json, os, re, select, statistics, subprocess, sys, time
from pathlib import Path

APP = Path(__file__).resolve().parent.parent
SAVED = APP / "benchmarks"
IPHONE = "26F2B02D-AFCD-497A-8A18-0C99327E3272"   # the SZ iPhone simulator, made once and reused
IOS_ID = "com.szdict.app"
ANDROID_ID = "engineering.carr.szdict.benchmark"
RUN_LIMIT = 300
# Slower by both: noise moves a short step by a few milliseconds and a long one by a few percent.
SLOWER_MS, SLOWER_SHARE = 20, 0.20


def sh(*cmd, check=True, **kw):
    return subprocess.run([str(c) for c in cmd], check=check, text=True, **kw)


class Ios:
    name = "ios"

    def __init__(self, serial):
        self.device = serial or IPHONE
        self.app = APP / "iosApp/build/Build/Products/Release-iphonesimulator/SZDict.app"

    def build(self):
        sh("xcrun", "simctl", "shutdown", self.device, check=False, stderr=subprocess.DEVNULL)
        sh("xcodebuild", "build", "-project", "iosApp/SZDict.xcodeproj", "-scheme", "SZDict", "-configuration", "Release",
           "-destination", f"id={self.device}", "ARCHS=arm64", "-derivedDataPath", "iosApp/build", "-quiet",
           cwd=APP, env={**os.environ, "ORG_GRADLE_PROJECT_benchmark": "true"})
        sh("./gradlew", "--stop", cwd=APP, stdout=subprocess.DEVNULL)

    def install(self):
        sh("xcrun", "simctl", "bootstatus", self.device, "-b", stdout=subprocess.DEVNULL)
        sh("xcrun", "simctl", "install", self.device, self.app)

    def start(self):
        sh("xcrun", "simctl", "terminate", self.device, IOS_ID, check=False, stderr=subprocess.DEVNULL)
        time.sleep(1)
        return subprocess.Popen(["xcrun", "simctl", "launch", "--console-pty", self.device, IOS_ID], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)

    def stop(self):
        sh("xcrun", "simctl", "terminate", self.device, IOS_ID, check=False, stderr=subprocess.DEVNULL)

    def about(self):
        return sh("xcrun", "simctl", "getenv", self.device, "SIMULATOR_MODEL_IDENTIFIER", check=False, capture_output=True).stdout.strip()


class Android:
    name = "android"

    def __init__(self, serial):
        tool = Path.home() / "Library/Android/sdk/platform-tools/adb"
        self.adb = [str(tool if tool.exists() else "adb")] + (["-s", serial] if serial else [])
        self.app = APP / "androidApp/build/outputs/apk/direct/release/androidApp-direct-release.apk"

    def build(self):
        sh("./gradlew", ":androidApp:assembleDirectRelease", "-Pbenchmark=true", "--max-workers=3", "-q", cwd=APP)
        sh("./gradlew", "--stop", cwd=APP, stdout=subprocess.DEVNULL)

    def install(self):
        sh(*self.adb, "install", "-r", self.app)

    def start(self):
        sh(*self.adb, "shell", "am", "force-stop", ANDROID_ID)
        sh(*self.adb, "logcat", "-c", check=False)
        time.sleep(1)
        log = subprocess.Popen([*self.adb, "logcat", "-v", "raw", "-s", "System.out:I"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        sh(*self.adb, "shell", "am", "start", "-n", f"{ANDROID_ID}/com.szdict.app.MainActivity", stdout=subprocess.DEVNULL)
        return log

    def stop(self):
        sh(*self.adb, "shell", "am", "force-stop", ANDROID_ID)

    def about(self):
        return sh(*self.adb, "shell", "getprop", "ro.product.model", capture_output=True).stdout.strip()


def one_run(target):
    """The steps of one start of the app, in order: name -> (ms, longest frame, time lost to late frames)."""
    steps, problems = {}, []
    began = time.monotonic()
    process = target.start()
    buffer = b""
    done = False
    try:
        while not done:
            if time.monotonic() - began > RUN_LIMIT:
                problems.append("the run did not end")
                break
            if not select.select([process.stdout], [], [], 1)[0]:
                continue
            chunk = os.read(process.stdout.fileno(), 65536)
            if not chunk:
                problems.append("the app stopped")
                break
            buffer += chunk
            *lines, buffer = buffer.split(b"\n")
            for line in lines:
                at = line.find(b"SZBENCH|")
                if at < 0:
                    continue
                kind, *rest = line[at + 8:].decode().strip().split("|")
                if kind == "started":
                    # Counted from the launch command: the only step the app cannot time itself.
                    steps["start the app"] = ((time.monotonic() - began - 1) * 1000, 0, 0)
                elif kind == "step":
                    steps[rest[0]] = tuple(float(v) for v in rest[1:4])
                elif kind in ("timeout", "error"):
                    problems.append(f"{kind}: {' '.join(rest)}")
                elif kind == "done":
                    done = True
    finally:
        process.kill()
        target.stop()
    return steps, problems


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("target", choices=["ios", "android"])
    p.add_argument("--runs", type=int, default=5)
    p.add_argument("--no-build", action="store_true")
    p.add_argument("--save", action="store_true")
    p.add_argument("--device", help="simulator id or adb serial")
    a = p.parse_args()
    target = {"ios": Ios, "android": Android}[a.target](a.device)
    if not a.no_build:
        target.build()
    target.install()
    one_run(target)   # the first start after an install prepares files and caches: not counted
    runs, problems = [], []
    for i in range(a.runs):
        steps, bad = one_run(target)
        runs.append(steps)
        problems += [f"run {i + 1}: {b}" for b in bad]
        print(f"run {i + 1} of {a.runs}: {len(steps)} steps", file=sys.stderr)

    names = list(dict.fromkeys(n for r in runs for n in r))
    result = {}
    for n in names:
        values = [r[n] for r in runs if n in r]
        ms = [v[0] for v in values]
        result[n] = {"ms": round(statistics.median(ms), 1), "min": round(min(ms), 1), "max": round(max(ms), 1),
                     "longestFrame": round(statistics.median(v[1] for v in values), 1), "runs": len(ms)}
    device = target.about()
    path = SAVED / f"{a.target}-{re.sub(r'[^A-Za-z0-9]+', '-', device) or 'device'}.json"
    before = json.loads(path.read_text())["steps"] if path.exists() else {}

    slower = []
    print(f"\n{device}, median of {a.runs} runs (ms)\n")
    print(f"{'':52}{'now':>8}{'spread':>16}{'longest frame':>15}{'saved':>9}")
    for n in names:
        r, b = result[n], before.get(n)
        mark = ""
        if b:
            change = r["ms"] - b["ms"]
            # Beyond the slowest of the saved runs too: a step that always varies is not a regression.
            if change > max(SLOWER_MS, b["ms"] * SLOWER_SHARE) and r["ms"] > b["max"]:
                mark = f"  SLOWER by {change:.0f}"
                slower.append(n)
            elif -change > max(SLOWER_MS, b["ms"] * SLOWER_SHARE):
                mark = f"  faster by {-change:.0f}"
        print(f"{n:52}{r['ms']:8.0f}{r['min']:8.0f}-{r['max']:<7.0f}{r['longestFrame']:15.0f}{(str(round(b['ms'])) if b else '-'):>9}{mark}")
    gone = [n for n in before if n not in result]
    for text in problems + [f"missing: {n}" for n in gone]:
        print("PROBLEM", text)
    if a.save:
        SAVED.mkdir(exist_ok=True)
        path.write_text(json.dumps({"device": device, "runs": a.runs, "date": time.strftime("%Y-%m-%d"), "steps": result}, indent=1, ensure_ascii=False) + "\n")
        print(f"\nsaved to {path.relative_to(APP)}")
    print(f"\n{len(slower)} slower, {len(problems) + len(gone)} problems")
    return 1 if slower or problems or gone else 0


if __name__ == "__main__":
    sys.exit(main())
