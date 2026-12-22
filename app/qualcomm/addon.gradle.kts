// The build script of every add-on for Qualcomm phones (ARCH-201, settings.gradle.kts):
//
//   :qualcomm_runtime          ONNX Runtime's QNN plugin and the Adreno GPU library
//   :qualcomm_npu              the Hexagon NPU library, its compiler and the detector for it
//   :qualcomm_v73 ... _v81     the NPU's code for one chip generation; a phone gets one of them
//
// Google Play installs them with the app on the chips each manifest names, and on no other phone. The
// libraries are Qualcomm's binaries, restored by tools/fetch-qualcomm.sh into src/main/jniLibs (not in
// git); without them the modules are left out of the build.
plugins {
    id("com.android.dynamic-feature")
}

android {
    namespace = "com.szdict.${project.name}"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    // The flavours of :composeApp.
    flavorDimensions += "distribution"
    productFlavors {
        create("play") { dimension = "distribution" }
        create("direct") { dimension = "distribution" }
    }
    androidResources { noCompress += listOf("onnx") }
    // The NPU only runs code with Qualcomm's signature, which stripping would break.
    packaging { jniLibs.keepDebugSymbols += "**/*.so" }
}

dependencies { implementation(project(":composeApp")) }
