# OCR evaluation

This module is an evaluation harness. ML Kit and the optional native tracer are
confined to `androidTest`; application modules must not depend on this module.
`data/`, `results/`, and `build/` are ignored. Do not commit datasets, model
experiments, captures, or benchmark results.

Use `ANDROID_SERIAL=emulator-5554` for all device commands. Normal paired runs:

```sh
export ANDROID_SERIAL=emulator-5554
tools/run_device.sh data/rects/img results/rects-0-before 500
```

Keep the original `results/rects-0-before/sample.txt` fixed for subsequent runs.
Score with `tools/score.py`; inspect overlays as well as aggregate metrics.

## Native tracing

`tools/native_trace.c` is an optional, process-local diagnostic for the ARM64
native library from `text-recognition-bundled-common:17.0.0`. It checks the target
prologue, preserves ARM64 registers, and restores the original entry point after
the test. It does not modify the library on disk. It has no application runtime
role. Traced runs are diagnostic runs; their timings are not benchmark results.

Build it with the existing Kotlin/Native LLVM. The linker inputs below come from
the existing emulator, so no NDK installation or external download is required:

```sh
export ANDROID_SERIAL=emulator-5554
ADB="$HOME/Library/Android/sdk/platform-tools/adb"
mkdir -p build/native-trace/android-libs
"$ADB" pull /apex/com.android.runtime/lib64/bionic/libc.so build/native-trace/android-libs/libc.so
"$ADB" pull /apex/com.android.runtime/lib64/bionic/libdl.so build/native-trace/android-libs/libdl.so
/opt/homebrew/bin/python3.12 tools/build_native_trace.py
cd ..
./gradlew :ocr-baseline:assembleDebugAndroidTest
"$ADB" install -r ocr-baseline/build/outputs/apk/androidTest/debug/ocr-baseline-debug-androidTest.apk
```

The builder accepts `--llvm` when the local Kotlin/Native LLVM path differs.
Images must already be in the device `imageDir` (default `/data/local/tmp/ocr-eval`).
Enable tracing explicitly using `traceNative=true` and choose `traceMode`:

| Mode | Ghidra address | Captured values |
| --- | --- | --- |
| `geometry` (default) | `0x0052fd50` | Layout boxes, normalization scale, extra features, graph edges |
| `tensors` | `0x00530c50` | Exact completed layout input tensors |
| `detector` | `0x00634d68` | Detector input shape, pixels, output scale/bias |
| `decoder` | `0x0063b930` | RPN heads, decoding parameters, decoded proposals |
| `suppression` | `0x005d15f0` | Cross-scale line candidates, scale IDs, thresholds, retained lines |
| `grouping` | `0x005daa90` | Per-scale proposals, scores, configuration, group membership and boxes |
| `gray-probe` | `0x009cc7b8` | Direct conversion of 4,104 synthetic RGB colors; no hook installed |
| `hough` | `0x005e49f8` | Fallback Hough votes; no calls on the six photos |
| `textflow-components` | `0x005e5590` | Connected components and, at the verified TextFlow call site, graph costs |
| `textflow-clusters` | `0x005e5e10` | Initial overlap-group membership, normalized boxes and cluster features |
| `textflow` | `0x005dd970` | Complete TextFlow inputs and output proposal groups |
| `ransac` | `0x0062e7d0` | Consensus inputs, inliers/outliers, line coefficients and mean height |
| `rectangle-fit` | `0x006317d8` | Fitted-line inputs, final integer rectangle and shape statistics |

Ghidra's image base is `0x00100000`; runtime offsets subtract that base.
Example, from `app/`:

```sh
"$ADB" shell am instrument -w \
  -e class com.szdict.ocrbaseline.BaselineRun \
  -e engines mlkit -e traceNative true -e traceMode geometry \
  -e additionalTestOutputDir /data/user/0/com.szdict.ocrbaseline.test/files/layout-trace \
  com.szdict.ocrbaseline.test/androidx.test.runner.AndroidJUnitRunner
```

The test first performs an unscored warmup, then traces up to 16,384 invocations.
Pull internal results with `adb exec-out run-as ... tar`, into an ignored results
folder. Always compare traced ML Kit JSON with the untraced reference, excluding
timings, before trusting a capture. Separate native runs may enumerate the same
undirected graph edges in different orders and directions.

## Portable layout graph checks

`tools/prepare_layout_models.py <cached-assets> <ignored-output>` converts the
two cached layout graphs without changing weights. Unweighted `Bincount` becomes
`OneHot`/`Sum`/`Cast`; `UnsortedSegmentSum` becomes the builtin operation with
INT32 segment IDs. External node IDs and labels use INT32 because the existing
browser binding does not expose INT64 tensor data. Internal INT64 graph values
are preserved.

`tools/check_layout_traces.py <geometry> <tensors> <cached-assets> <portable>
--out <report>` verifies reconstructed features against native tensors and
compares converted graphs against an independent evaluation of the original
graphs: builtin-only LiteRT fragments plus NumPy implementations of their
custom operators. It also writes portable browser fixtures.

`tools/serve_layout_check.py --models <portable> --out <report>` checks those
fixtures in a browser using the application's exact existing WASM runtime.
It binds loopback only. Neither graph execution nor exact feature agreement
establishes end-to-end OCR accuracy; integration still needs paired dataset and
photo evaluation.

`tools/check_detector_traces.py <decoder-traces> --out <report>` compares the
reconstructed RPN equations with the native decoded output. Current findings
and all image-specific fixtures remain under ignored `results/` and `data/`.

`tools/check_suppression_traces.py <suppression-traces> --out <report>` checks
straight-line cross-scale suppression using independent Shapely intersections.
Both confidence-based IoU suppression and cumulative coverage use earlier
candidates only; processing runs in reverse candidate order. Cumulative
coverage sums pairwise overlap ratios from earlier scales rather than their
union. The captured thresholds are 0.7 IoU and 0.3 cumulative coverage. This
reference matches all 500 fixed dataset captures plus the six photos, including
exact candidate order; it deliberately rejects curved input, whose behavior
needs separate validation before implementation.

The native full-range RGB conversion is `(77*R + 150*G + 29*B + 128) >> 8`.
The scalar/SIMD source inspection and the direct synthetic probe agree. This
pixel contract alone does not imply an end-to-end OCR improvement; evaluate any
application change against the fixed datasets and keep the regression gate.

## TextFlow grouping checks

The six-photo configuration selects geometric TextFlow (`config+0xad=1`,
`config+0xc6=0`). Hough grouping is an inactive fallback on those photos. This
proposal grouping is distinct from the two later learned layout graphs.

`tools/check_textflow_traces.py <textflow-clusters> --out <report>` checks the
initial overlap groups and cluster features. Add `--graphs <textflow-components>
--whole <textflow>` to check graph construction and repeated shortest paths.
The captured graph uses float32 confidence, distance, height and angle terms.
Its overlap helper deliberately ignores rotation when the angles differ by
less than two degrees. The spatial grid queries only the cells touched by the
earlier proposal, which is narrower than a fixed neighborhood search.

`tools/check_full_textflow_traces.py <textflow> --out <report>` reconstructs
orientation normalization, overlap groups, graph costs and shortest paths from
the captured proposals. Group membership matches all 1,971 calls on the fixed
500 images and all 19 calls on the six photos (99,359 proposals). Every final
ML Kit output still matches its original untraced reference, excluding timing.
These checks establish proposal grouping behavior; robust rectangle fitting,
cluster filtering and end-to-end OCR performance need separate validation.

`tools/export_textflow_fixtures.py <textflow> [<textflow> ...] --out <fixture>`
exports an ignored text fixture for checking a pure Kotlin grouping port against
native outputs. Keep the fixture and all trace JSON outside version control.

## Line-fitting checks

`tools/check_fit_traces.py ransac <traces> --out <report>` checks the native
consensus fit. The active Chinese configuration uses a fixed Park–Miller seed
of 301, at most 25 pair samples, a distance threshold of `max(1.5, 0.55*meanHeight)`,
0.9 early consensus and 0.5 minimum consensus. Groups with fewer than five
proposals use the average proposal angle. Early consensus fits the inliers but
preserves the complete group's membership. Float32 products and mixed-precision
accumulation must be preserved when reconstructing the least-squares fit.

`tools/check_fit_traces.py rectangle <traces> --out <report>` checks rectangle
construction and statistics. In all captured cases both padding flags are on:
along padding is `0.6*min(width,meanHeight)`, top padding is zero, bottom padding
is `0.1*meanHeight`. Width and height round upward (`fcvtps`); top-left coordinates
truncate toward zero (`fcvtzs`). These instruction rounding modes are lost in
the schema-free decompiler's C casts. The reference matches all 6,937 RANSAC
selections and all 7,135 rectangle bounds from the fixed 500 images and six
photos. Every traced final ML Kit output remains unchanged from its reference.

`tools/export_fit_fixtures.py --ransac <traces> [<traces> ...] --rectangle
<traces> [<traces> ...] --out <ignored-fixture-directory>` exports the native
oracle for a Kotlin component test. These two checks cover the fitting primitives;
the complete policy is checked separately below.

`traceMode=postfit-nms` captures the candidates and root area-sort order inside
the post-fit filter. `tools/check_postfit_traces.py <traces> <grouping-traces>
--out <report>` checks its independent straight-rectangle suppression against
the earlier complete grouping outputs. It processes small areas first, sums
pairwise coverage from all other surviving boxes, and deletes a candidate when
coverage exceeds 0.65. If any candidate is deleted, survivors follow descending
area order; otherwise the original order is retained. The reference matches all
1,990 captured cases (8,802 candidates, 8,310 survivors) from the fixed 500 images
and six photos. Native unstable sort order matters for output ordering in two
equal-area cases; a stable sort keeps the same sets but reorders those ties.
This is component evidence, not a claim of complete OCR parity.

`traceMode=piecewise-fit` captures the piecewise solver's ordered memberships,
anchors, angles and line coefficients. `tools/check_piecewise_traces.py <traces>
--out <report>` checks all 112 calls from the fixed sample, including 251 segments
(53 singletons) before overlap rejection. Every membership and segment order
matches; maximum coefficient error is 0.000016 pixels. None of the six photos
calls this solver. The hash-set size field is encoded as twice the logical size:
the native header test `>3` enables anchor penalties at two anchors. Groups of
at most five proposals bypass the solver and emit individual proposals. Native
backtracking can also emit a singleton endpoint when selecting one fitted segment;
preserve that behavior when checking parity before considering improvements.

`tools/check_group_filter_traces.py --grouping <complete-grouping-traces>
--textflow <textflow-traces> --postfit <postfit-traces> --recompute-textflow
--recompute-ransac --recompute-area-sort --out <report>` checks the composed
proposal-grouping and fitting stage. The reconstructed TextFlow, consensus fit,
piecewise policy, rectangle bounds, area-sort tie order and overlap rejection
match all 1,990 captured cases from 500 images and six photos: 8,657 initial groups
become 8,802 candidates and 8,310 survivors. `area_order.py` adapts libc++'s
non-branchless introsort; its unobserved heap fallback deliberately raises an
error. The independent reference is Python evaluation code. It has not yet been
ported as a complete common-Kotlin stage or accepted by an end-to-end browser
comparison. All captured final ML Kit outputs remain unchanged, excluding timing.

## Production browser OCR2 evaluation

Android, iOS and Web now select the common `ocr2` PP-OCR pipeline. Its network
interface suspends so Web can await ONNX Runtime Web in the recognition worker;
native session calls remain synchronous internally. Image preparation, detector
postprocessing, perspective crops, orientation, reading order and alternatives
remain common Kotlin. The independent ML Kit reconstruction above remains
evaluation reference code, rather than the application's selected OCR engine.

Restore the ignored, hash-pinned assets before building (these commands download
missing files; obtain permission before installing or downloading large files):

```sh
cd ../recognition
tools/fetch_ocr2_models.sh
tools/fetch_ort_web.sh
cd ..
./gradlew :ocr-web-benchmark:wasmJsBrowserDevelopmentExecutableDistribution
cd ocr-baseline
/opt/homebrew/bin/python3.12 tools/serve_web_benchmark.py --out results/web-N-ocr2
```

Open the printed loopback URL in a browser and wait for `DONE: 506 images`.
Inference runs in the browser using the application's public recogniser factory;
Python serves files and collects JSON only. The same fixed 500-image sample and
six photos are used. Browser decoding applies EXIF orientation, composites alpha
on white and caps the longer side at 2,560 pixels before the common pipeline.
The server captures source/build/model hashes alongside the results. Keep an
existing output directory only when resuming exactly the same build and assets.

Generate labelled overlays with `tools/model_overlays.py` and score with:

```sh
/opt/homebrew/bin/python3.12 tools/report_web_comparison.py \
  --before results/web-0-before --after results/web-N-ocr2 \
  --gt data/rects/gt --sample results/rects-0-before/sample.txt \
  --note 'Actual browser OCR2, ONNX Runtime Web WASM SIMD, one thread'
```

The report verifies identical sample names, dimensions, scales and embedded ML
Kit outputs. Photos have no complete labels: inspect their text and overlays;
do not report invented accuracy percentages. Browser and emulator timings cannot
establish relative engine speed. Shared-interface preservation runs are separate
host measurements (`tools/report_ocr2_interface.py`), not browser evidence.

Run `node --test tools/test_worker_cache.cjs` to check that OCR2 survives an
offline reopen, handwriting use and model updates. For a real-browser cache
check, finish a `--limit 1` run online, stop the server, then serve a new output
directory on the same port with `--limit 1 --offline-models` and reload the page.
Both cases must finish with no model files served, with outputs matching the
online run apart from timings. This simulates unavailable model hosting while
the local harness still serves its page and input images.
