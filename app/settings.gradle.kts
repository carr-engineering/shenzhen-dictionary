pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id.startsWith("com.android.")) {
                useModule("com.android.tools.build:gradle:${requested.version}")
            }
        }
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // opencc-kmp (ARCH-196) is consumed from its own local publication until it is on Maven Central;
        // -Popencc.repository=<dir> points elsewhere (CI checks opencc-kmp out inside the workspace).
        maven {
            url = uri(providers.gradleProperty("opencc.repository").orNull?.let { file(it) } ?: rootDir.resolve("../../opencc-kmp/.cache/maven"))
            content { includeGroup("io.github.opencckmp") }
        }
        google()
        mavenCentral()
        // Kotlin/Wasm toolchain (Node.js, Yarn, Binaryen): the Kotlin plugin would add these per
        // project, which FAIL_ON_PROJECT_REPOS forbids.
        ivy("https://nodejs.org/dist/") {
            name = "Node.js distributions"
            patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
        ivy("https://github.com/yarnpkg/yarn/releases/download") {
            name = "Yarn distributions"
            patternLayout { artifact("v[revision]/[artifact](-v[revision]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.yarnpkg", "yarn") }
        }
        ivy("https://github.com/WebAssembly/binaryen/releases/download") {
            name = "Binaryen distributions"
            patternLayout { artifact("version_[revision]/[module]-version_[revision]-[classifier].[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.github.webassembly", "binaryen") }
        }
    }
}

rootProject.name = "ShenzhenDictionary"
include(":core")
// The native file layer of :core on Android (DATA-146).
include(":core-native")
// The screens and everything shared; :androidApp and iosApp make the apps of it.
include(":composeApp")
include(":androidApp")
include(":baselineprofile")
include(":recognition")
include(":voice")
// The voice model as an on-demand Play asset pack (VOICE-095).
include(":voicepack")
// The voices for books, delivered the same way (ARCH-210).
include(":bookvoice")
include(":bookvoices")
// Add-ons that Google Play installs on Qualcomm phones only (ARCH-201); all share one build script. Left
// out where tools/fetch-qualcomm.sh was not run: the app then reads on the CPU everywhere.
val qualcomm = file("qualcomm")
if (qualcomm.resolve("runtime/src/main/jniLibs/arm64-v8a/libonnxruntime_providers_qnn.so").isFile) {
    for (addon in listOf("runtime", "npu", "compiler", "v73", "v75", "v79", "v81")) {
        include(":qualcomm_$addon")
        project(":qualcomm_$addon").projectDir = qualcomm.resolve(addon)
        project(":qualcomm_$addon").buildFileName = "../addon.gradle.kts"
    }
}
include(":speech")
// Evaluation harness (ML Kit baseline against the own recogniser); not part of any app.
include(":ocr-baseline")
// Browser evaluation only: runs the production recognition library and worker without the app UI.
include(":ocr-web-benchmark")
