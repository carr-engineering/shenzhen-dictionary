// Kotlin 2.4.0 supports the Android Gradle plugin up to 9.1 and Gradle up to 9.5: raise Kotlin first.
plugins {
    id("com.android.application") version "9.1.1" apply false
    id("com.android.kotlin.multiplatform.library") version "9.1.1" apply false
    id("com.android.library") version "9.1.1" apply false
    id("com.android.asset-pack") version "9.1.1" apply false
    id("com.android.test") version "9.1.1" apply false
    id("androidx.baselineprofile") version "1.5.0" apply false
    id("org.jetbrains.kotlin.multiplatform") version "2.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.0" apply false
    id("org.jetbrains.compose") version "1.11.1" apply false
}

// Kotlin/Wasm toolchain (Node.js, Yarn, Binaryen): resolved from the repositories declared in
// settings.gradle.kts, so the Kotlin plugin must not add its own per-project ones.
allprojects {
    plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsPlugin> {
        the<org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec>().downloadBaseUrl.set(null as String?)
    }
    plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnPlugin> {
        the<org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootEnvSpec>().downloadBaseUrl.set(null as String?)
    }
    plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenPlugin> {
        the<org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenEnvSpec>().downloadBaseUrl.set(null as String?)
    }
}

// `-Pszdict.wasm.names`: keeps function names in the optimised web build, so a CPU profile of it is
// readable (tools/web-bench, `--explain`). Never for a release: the names add several MB.
if (providers.gradleProperty("szdict.wasm.names").isPresent) subprojects {
    tasks.withType<org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenExec>().configureEach { binaryenArguments.add("-g") }
}
