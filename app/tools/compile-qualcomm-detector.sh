#!/bin/sh
# Compiles the text detector for the NPU of the connected phone's generation (ARCH-201), so that phones
# of that generation need neither Qualcomm's compiler (92 MB) nor the 10 to 50 s it takes per input size:
#
#   ANDROID_SERIAL=<phone> tools/compile-qualcomm-detector.sh
#
# It must be a phone of the generation (SM8635 for v73): Qualcomm's compiler for Android ignores a request
# for another chip. Run it again after a change of ci/qualcomm.lock or of the detector
# (ocr-baseline/tools/pack_npu_detector.py). Writes .ci/ort-out/qualcomm-detector-v73-<version>-<id>.tar.gz
# and prints the lines for ci/qualcomm.lock; upload the file to the release `onnxruntime-reduced`.
# Every result is loaded without the compiler and compared with the CPU first.
#
# The numbers are the NPU memory a model reserves. Chips of one generation differ in how much they have,
# so the least that works is used: 2 MB is enough for 1280x960 only.
set -eu
APP="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=../../ci/qualcomm.lock
. "$APP/../ci/qualcomm.lock"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$SDK/platform-tools/adb"
D8="$(ls -d "$SDK"/build-tools/*/d8 | sort -V | tail -n 1)"
WORK="$APP/recognition/build/qualcomm-detector"
PHONE=/data/local/tmp/szdict-npu
LIBS=src/main/jniLibs/arm64-v8a
MODELS="$APP/qualcomm/compiler/src/main/assets/models/ocr2-npu"
SIZES="1280x960 960x1280 2560x1920 1920x2560"
JOBS="1280x960:det-npu.onnx:2 960x1280:det-npu.onnx:4 2560x1920:det-npu.onnx:4 1920x2560:det-npu-w8.onnx:4"

[ "$("$ADB" shell getprop ro.soc.model | tr -d '\r')" = SM8635 ] || { echo "the connected phone is not an SM8635" >&2; exit 1; }
rm -rf "$WORK"
mkdir -p "$WORK/push/lib" "$WORK/aar" "$WORK/classes" "$WORK/out"
unzip -oq "$APP/recognition/libs/onnxruntime-android.aar" -d "$WORK/aar"
javac -nowarn --release 11 -cp "$WORK/aar/classes.jar" -d "$WORK/classes" "$APP/qualcomm/tools/NpuModels.java"
"$D8" --min-api 26 --output "$WORK/push/npu.jar" "$WORK"/classes/*.class "$WORK/aar/classes.jar"
cp "$WORK"/aar/jni/arm64-v8a/*.so "$APP/qualcomm/runtime/$LIBS/libQnnSystem.so" "$APP/qualcomm/runtime/$LIBS/libonnxruntime_providers_qnn.so" \
  "$APP/qualcomm/npu/$LIBS/libQnnHtp.so" "$APP/qualcomm/compiler/$LIBS/libQnnHtpPrepare.so" "$APP"/qualcomm/v73/$LIBS/*.so "$WORK/push/lib/"
cp "$MODELS"/*.onnx "$APP/recognition/src/androidMain/assets/models/ocr2/det.onnx" "$WORK/push/"
# Photographs to compare on, if there are any: float32 images named <height>x<width>.bin.
for size in $SIZES; do
  image="$APP/ocr-baseline/data/npu-bench/models/det-$size.bin"
  [ ! -f "$image" ] || cp "$image" "$WORK/push/$size.bin"
done

trap '"$ADB" shell rm -rf "$PHONE"' EXIT
"$ADB" shell rm -rf "$PHONE"
"$ADB" push "$WORK/push" "$PHONE" > /dev/null
on_phone() {
  "$ADB" shell "cd $PHONE && LD_LIBRARY_PATH=$PHONE/lib ADSP_LIBRARY_PATH=$PHONE/lib CLASSPATH=$PHONE/npu.jar \
    app_process -Xmx2g -Djava.library.path=$PHONE/lib $PHONE NpuModels $*" 2>&1 | grep -v LIBNATIVE | tee "$WORK/log.txt"
  grep -q '^ALL OK' "$WORK/log.txt"
}
# shellcheck disable=SC2086
on_phone make "$PHONE" $JOBS
"$ADB" shell rm "$PHONE/lib/libQnnHtpPrepare.so"
# shellcheck disable=SC2086
on_phone check "$PHONE" $SIZES
for size in $SIZES; do "$ADB" pull "$PHONE/det-$size.onnx" "$WORK/out/" > /dev/null; done

cd "$WORK/out"
id="$(cat ./*.onnx | shasum -a 256 | cut -c1-8)"
asset="qualcomm-detector-v73-$QNN_RUNTIME_VERSION-$id.tar.gz"
mkdir -p "$APP/../.ci/ort-out"
tar -czf "$APP/../.ci/ort-out/$asset" ./*.onnx
echo
echo "QNN_V73_DETECTOR_ASSET=$asset"
echo "QNN_V73_DETECTOR_SHA256=$(shasum -a 256 "$APP/../.ci/ort-out/$asset" | cut -d' ' -f1)"
