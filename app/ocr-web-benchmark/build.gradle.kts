plugins { id("org.jetbrains.kotlin.multiplatform") }

kotlin {
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser { commonWebpackConfig { outputFileName = "benchmark.js" } }
        binaries.executable()
    }
    sourceSets {
        wasmJsMain.dependencies { implementation(project(":recognition")) }
    }
}
