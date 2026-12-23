# Web speed benchmark

Drives the release build of the web app in a headless Chrome through common use and times each step
from the input event to the frame that shows its answer. Nothing to install: Node 22 and Chrome.

```bash
./gradlew :composeApp:wasmJsBrowserDistribution
node tools/web-bench/snapshot.mjs base                 # keeps the build as build/web-bench/base
node tools/web-bench/bench.mjs base new --profile phone --only type,entry --out /tmp/p.json
node tools/web-bench/compare.mjs /tmp/p-base.json /tmp/p-new.json
```

- **Compare two builds in one run**: they are visited in turn. Numbers of different runs do not
  compare, because the computer's other work moves them by 20–30 %.
- `--profile laptop` slows the CPU 2×, `phone` 5× (412 × 870, touch). `--only` takes `first`, `start`,
  `type`, `entry`, `scroll`, `hsk`, `read`; `--explain <step>` adds a CPU profile and the store's requests.
- Each build is warmed up with one full session, so that Chrome has stored its compiled WebAssembly.
  Without that a start on the phone profile takes about a third longer (seen in traces).
- It waits for a quiet CPU, and refuses to run on a battery below 30 %. On battery everything is slower.
- A step that stands still for 30 s is diagnosed in the log: main thread, frames, open requests.

## Goal

Laptop: every median within the p50 budget of `docs/08-engineering.md` and p95 within its p95. Phone: medians
within the p95 column, p95 within the ceiling. Starts 20 % faster than the baseline; background work of
HSK halved; nothing slower.

## Results against the baseline (commit 4a794d9, 2026-12-23)

Median ms from input to answer, baseline → now, both builds in one run on mains power. For a search the
answer is the first frame with its words (`shown`).

| Step | Laptop | Budget | Phone | Budget |
|---|---|---|---|---|
| Return to the app | 470 → 376 (−20 %) | −20 % | 1374 → 1085 (−21 %) | −20 % |
| Open a word link | 509 → 428 (−16 %) | −20 % | 1663 → 1248 (−25 %) | −20 % |
| Open a search link | 561 → 457 (−19 %) | −20 % | 1759 → 1376 (−22 %) | −20 % |
| Type pinyin, per key | 54 → 51 | 60 | 116 → 110 | 120 |
| Type English, per key | 67 → 50 | 60 | 122 → 101 | 120 |
| Type initials, per key | 64 → 65 | 60 | 120 → 98 | 120 |
| Search "to" | 206 → 82 | 90 | 412 → 147 | 150 |
| Search a sentence | 51 → 52 | 120 | 117 → 98 | 220 |
| Open an entry | 43 → 44 | 60 | 89 → 92 | 120 |
| Open HSK, first time | 104 → 88 | 150 | 255 → 200 | 300 |
| HSK background work | 1114 → 476 (−57 %) | −50 % | 2779 → 1055 (−62 %) | −50 % |
| Read a passage (140 characters) | 113 → 99 | – | 236 → 210 | – |

Slowest keys (p95): pinyin 216 → 167 on the laptop (budget 120) and 343 → 211 on the phone (250); English
217 → 101 and 366 → 214. The complete answer of a key, combinations included, comes 20 % sooner on
the laptop and 13–21 % on the phone.

Still over the goal, all on the laptop: links (−16 and −19 % of −20 %), initials (65 of 60 ms), and the first key
of a pinyin query, which matches the most. Runs: four per build for the starts, two sessions for the rest;
differences of a few ms are noise. The phone's starts were measured on a busy computer, so take their
percentages, not their times.

## What was slow

1. **Database rows crossed from the worker value by value.** They now arrive as one string per query
   (`StoreWorkerDriver.kt`, `sqlite-worker.js`), and entry texts are unpacked in the worker.
2. **Fonts were copied byte by byte** into Skia: one block now (`fetchFont`). The four Latin files
   still go through Compose, about 60 ms in a phone profile; Compose has no way to take them ready-made
   as one family with several weights.
3. **Unchanged result cards were drawn again** after every key (`compose-stability.conf`).
4. **Common English words loaded every match** ("to": 37,152) to show ten. SQLite ranks them now.
5. **Tables built at each start**: Material's texts in every language (one 300 KB function, 43 ms to
   compile in a phone trace, pulled in by the empty snackbar host), the interface translations and the
   audio catalogue. Each is now built when first needed. Code that runs once per start is never in
   Chrome's store of compiled code, so big tables are worth keeping out of the start.

Found on the way: a search cancelled just as it was handed the only database connection lost it, and
every later search waited for ever. Fixed in `Db` (`DictionaryStore.kt`), with `ConnectionPoolTest`.
