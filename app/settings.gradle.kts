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
        // Locally published sibling libraries (opencc-kmp, shenzhen-hanzi-animator); see app/README.
        maven { url = uri(rootDir.resolve("local-maven")) }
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
include(":composeApp")
include(":baselineprofile")
include(":recognition")
include(":voice")
// The voice model as an on-demand Play asset pack (VOICE-095).
include(":voicepack")
include(":speech")
// Evaluation harness (ML Kit baseline against the own recogniser); not part of any app.
include(":ocr-baseline")
// Browser evaluation only: runs the production recognition library and worker without the app UI.
include(":ocr-web-benchmark")
