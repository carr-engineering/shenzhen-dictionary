#!/usr/bin/env bash
# Builds the reduced ONNX Runtime the app links: only the kernels of the operators the shipped
# models use (app/recognition/ort/<platform>.config, written by
# app/recognition/tools/ort_ops_config.py), no traditional-ML operators and no execution provider
# the app does not use. Run by .github/workflows/onnxruntime.yml; the assets it writes to <out> are
# published as release assets and pinned in ci/onnxruntime.lock.
#
#   ci/build-onnxruntime.sh ios <out>      onnxruntime.xcframework (static; device arm64,
#                                          simulator arm64 + x86_64; CPU and Core ML providers)
#                                          -> <out>/onnxruntime-ios-<version>-<config>.zip
#   ci/build-onnxruntime.sh android <out>  the Java AAR (arm64-v8a, CPU + XNNPACK providers)
#                                          -> <out>/onnxruntime-android-<version>-<config>.aar
#                                          and sherpa-onnx's JNI library linked against that
#                                          runtime instead of its own static copy
#                                          -> <out>/sherpa-onnx-jni-<sherpa>-ort-<version>-<config>.tar.gz
#
# Needs: git, Python 3 with the flatbuffers module (--include_ops_by_config), CMake 3.28+, Ninja,
# pkg-config (vcpkg, which the upstream AAR build uses); for iOS Xcode; for Android ANDROID_HOME and
# ANDROID_NDK_HOME (NDK r27 or newer) and JAVA_HOME a JDK 17 (the upstream AAR build's AGP 7.4 fails
# on JDK 21).
set -euo pipefail
PLATFORM="${1:?usage: build-onnxruntime.sh ios|android <out>}"
OUT="$(mkdir -p "${2:?usage: build-onnxruntime.sh ios|android <out>}" && cd "$2" && pwd)"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=onnxruntime.lock
. "$ROOT/ci/onnxruntime.lock"
CONFIG="$ROOT/app/recognition/ort/$PLATFORM.config"
CONFIG_ID="$(shasum -a 256 "$CONFIG" | cut -c1-8)"
WORK="${ORT_WORK:-$ROOT/.ci/onnxruntime}"
mkdir -p "$WORK"

checkout() { # url tag dir
  if [ ! -d "$3/.git" ]; then
    git clone -q --depth 1 --branch "$2" --recurse-submodules --shallow-submodules "$1" "$3"
  fi
  echo "$(basename "$1" .git) at $(git -C "$3" describe --tags)"
}

# settings <upstream settings json> <out json> <python edit>: the upstream build settings of the
# packaging script, edited, so the remaining flags follow the pinned release.
settings() {
  python3 - "$1" "$2" "$3" <<'EOF'
import json, sys
src, dst, edit = sys.argv[1:4]
s = json.load(open(src))
exec(edit)
json.dump(s, open(dst, "w"), indent=2)
print(json.dumps(s, indent=2))
EOF
}

case "$PLATFORM" in
  ios)
    VERSION="$ORT_IOS_VERSION"
    SRC="$WORK/onnxruntime-$VERSION"
    checkout https://github.com/microsoft/onnxruntime.git "v$VERSION" "$SRC"
    settings "$SRC/tools/ci_build/github/apple/default_full_apple_framework_build_settings.json" "$WORK/ios.json" "
keep = {'iphoneos': ['arm64'], 'iphonesimulator': ['arm64', 'x86_64']}
s['build_osx_archs'] = keep
# Core ML runs the text detector (ARCH-201).
drop = ('--use_xnnpack', '--use_webgpu')
p = s['build_params']
for k in list(p):
    if k not in ('base', *keep):
        del p[k]
    else:
        p[k] = [f for f in p[k] if not f.startswith(drop)]
p['base'] += ['--disable_ml_ops', '--include_ops_by_config=$CONFIG']
"
    rm -rf "$WORK/ios-build"
    python3 "$SRC/tools/ci_build/github/apple/build_apple_framework.py" \
      --config MinSizeRel --build_static_framework --build_dir "$WORK/ios-build" "$WORK/ios.json"
    FRAMEWORK="$(find "$WORK/ios-build" -maxdepth 3 -name onnxruntime.xcframework -type d | head -1)"
    [ -n "$FRAMEWORK" ] || { echo "onnxruntime.xcframework not produced" >&2; exit 1; }
    # The slice names the app's build expects (app/recognition/build.gradle.kts).
    [ -d "$FRAMEWORK/ios-arm64" ] && [ -d "$FRAMEWORK/ios-arm64_x86_64-simulator" ] \
      || { ls "$FRAMEWORK"; echo "unexpected xcframework slices" >&2; exit 1; }
    cp "$ROOT/app/recognition/tools/ONNXRUNTIME-LICENSE" "$WORK/LICENSE" 2>/dev/null || true
    ZIP="$OUT/onnxruntime-ios-$VERSION-$CONFIG_ID.zip"
    (cd "$(dirname "$FRAMEWORK")" && zip -qry "$ZIP" onnxruntime.xcframework)
    ls -la "$ZIP"
    ;;

  android)
    VERSION="$ORT_ANDROID_VERSION"
    SRC="$WORK/onnxruntime-$VERSION"
    checkout https://github.com/microsoft/onnxruntime.git "v$VERSION" "$SRC"
    settings "$SRC/tools/ci_build/github/android/default_full_aar_build_settings.json" "$WORK/android.json" "
s['build_abis'] = ['arm64-v8a']
s['android_min_sdk_version'] = max(int(s.get('android_min_sdk_version', 24)), 26)
s['build_params'] = [f for f in s['build_params'] if not f.startswith(('--use_nnapi', '--use_qnn', '--use_webgpu'))]
if '--use_xnnpack' not in s['build_params']:
    s['build_params'].append('--use_xnnpack')
# No unit tests: they need the operators the reduced build leaves out, and do not link.
s['build_params'] += ['--disable_ml_ops', '--include_ops_by_config=$CONFIG', '--cmake_extra_defines=onnxruntime_BUILD_UNIT_TESTS=OFF']
"
    rm -rf "$WORK/android-build"
    python3 "$SRC/tools/ci_build/github/android/build_aar_package.py" \
      --config MinSizeRel --android_sdk_path "$ANDROID_HOME" --android_ndk_path "$ANDROID_NDK_HOME" \
      --build_dir "$WORK/android-build" "$WORK/android.json"
    AAR="$(find "$WORK/android-build" -name "onnxruntime-android-*.aar" | head -1)"
    [ -n "$AAR" ] || { echo "onnxruntime AAR not produced" >&2; exit 1; }
    cp "$AAR" "$OUT/onnxruntime-android-$VERSION-$CONFIG_ID.aar"

    # sherpa-onnx's JNI library against this runtime (shared), so the APK has one ONNX Runtime.
    ORT_DIR="$WORK/ort-android"
    rm -rf "$ORT_DIR" && mkdir -p "$ORT_DIR/lib" "$ORT_DIR/include"
    unzip -q -o "$AAR" 'jni/arm64-v8a/*' 'headers/*' -d "$ORT_DIR/aar"
    cp "$ORT_DIR/aar/jni/arm64-v8a/libonnxruntime.so" "$ORT_DIR/lib/"
    cp "$ORT_DIR/aar/headers/"*.h "$ORT_DIR/include/"
    SHERPA="$WORK/sherpa-onnx-$SHERPA_VERSION"
    checkout https://github.com/k2-fsa/sherpa-onnx.git "v$SHERPA_VERSION" "$SHERPA"
    (
      cd "$SHERPA"
      rm -rf build-android-arm64-v8a
      SHERPA_ONNXRUNTIME_LIB_DIR="$ORT_DIR/lib" SHERPA_ONNXRUNTIME_INCLUDE_DIR="$ORT_DIR/include" \
        ANDROID_NDK="$ANDROID_NDK_HOME" SHERPA_ONNX_ENABLE_TTS=OFF SHERPA_ONNX_ENABLE_SPEAKER_DIARIZATION=OFF \
        ./build-android-arm64-v8a.sh
    )
    LIBS="$SHERPA/build-android-arm64-v8a/install/lib"
    [ -f "$LIBS/libsherpa-onnx-jni.so" ] || { ls -R "$SHERPA/build-android-arm64-v8a/install" >&2; exit 1; }
    # Refuse a library that still carries its own runtime.
    if "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-nm -D --defined-only "$LIBS/libsherpa-onnx-jni.so" | grep -q OrtGetApiBase; then
      echo "libsherpa-onnx-jni.so defines OrtGetApiBase: it links ONNX Runtime statically" >&2
      exit 1
    fi
    "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-readelf -d "$LIBS/libsherpa-onnx-jni.so" | grep NEEDED
    STAGE="$WORK/sherpa-stage/arm64-v8a"
    rm -rf "$WORK/sherpa-stage" && mkdir -p "$STAGE"
    for so in "$LIBS"/*.so; do
      case "$(basename "$so")" in libonnxruntime.so) ;; *) cp "$so" "$STAGE/" ;; esac
    done
    tar -czf "$OUT/sherpa-onnx-jni-$SHERPA_VERSION-ort-$VERSION-$CONFIG_ID.tar.gz" -C "$WORK/sherpa-stage" arm64-v8a
    ls -la "$OUT"
    ;;

  *) echo "unknown platform: $PLATFORM" >&2; exit 2 ;;
esac
