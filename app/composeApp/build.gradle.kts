import java.awt.Color
import java.awt.LinearGradientPaint
import java.awt.Paint
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.security.MessageDigest
import java.util.Locale
import javax.imageio.ImageIO
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Everything the Web build serves next to the app shell (never committed): one root per stageWeb* task.
val webStaticDir = layout.buildDirectory.dir("web/static")
// REL-001: one version YYYY.MM.DD-X for every platform. The release workflow passes -PappVersionName
// (.github/workflows/release.yml); local builds use the literal.
val appVersionName = providers.gradleProperty("appVersionName").orNull ?: "2026.12.01-3"
// REL-002: versionCode = YYYYMMDD × 100 + X, unless -PappVersionCode overrides it.
val appVersionCode = providers.gradleProperty("appVersionCode").orNull?.toInt()
    ?: requireNotNull(Regex("""(\d{4})\.(\d{2})\.(\d{2})-(\d{1,2})""").matchEntire(appVersionName)) {
        "appVersionName must be YYYY.MM.DD-X (REL-001), was $appVersionName"
    }.destructured.let { (y, m, d, x) -> "$y$m$d".toInt() * 100 + x.toInt() }
val strokesVersion = providers.gradleProperty("strokesVersion").get()
val webStaticRoots = listOf("data", "opencc", "strokes", "sqlite3", "fonts", "models", "pwa", "cjk").map { name -> webStaticDir.map { it.dir(name) } }

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
    id("androidx.baselineprofile")
}

// The app version for the Web build (Android reads it from BuildConfig).
val generateWebBuild by tasks.registering {
    val version = appVersionName
    val dir = layout.buildDirectory.dir("generated/webBuild/kotlin")
    inputs.property("version", version)
    outputs.dir(dir)
    doLast {
        val file = dir.get().file("com/szdict/app/WebBuild.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package com.szdict.app\n\ninternal object WebBuild {\n    const val VERSION_NAME = \"$version\"\n}\n")
    }
}

// The app version for the iOS build (also CFBundleShortVersionString, see iosApp/Config.xcconfig).
val generateIosBuild by tasks.registering {
    val version = appVersionName
    val dir = layout.buildDirectory.dir("generated/iosBuild/kotlin")
    inputs.property("version", version)
    outputs.dir(dir)
    doLast {
        val file = dir.get().file("com/szdict/app/IosBuild.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package com.szdict.app\n\ninternal object IosBuild {\n    const val VERSION_NAME = \"$version\"\n}\n")
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

kotlin {
    androidTarget { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    // iOS (PROD-020): a static framework hosted by the Xcode project in ../iosApp, whose first build
    // phase runs `:composeApp:embedAndSignAppleFrameworkForXcode`.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "ComposeApp"
            binaryOption("bundleId", "com.szdict.app.ComposeApp")
            isStatic = true
        }
    }

    // Web (PROD-020): Compose on a canvas; `wasmJsBrowserDevelopmentRun` serves http://localhost:8081.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("szdict")
        browser {
            commonWebpackConfig {
                outputFileName = "szdict.js"
                devServer = (devServer ?: org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig.DevServer()).apply {
                    port = 8081
                    open = false
                    // Datasets, packs, audio, OpenCC dictionaries, stroke data and the SQLite worker files.
                    static = (static ?: mutableListOf()).apply { webStaticRoots.forEach { add(it.get().asFile.absolutePath) } }
                }
            }
        }
        binaries.executable()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core"))
            // OCR with per-character alternatives and handwriting recognition (bundled models).
            implementation(project(":recognition"))
            implementation(compose.components.resources)
            implementation(compose.foundation)
            implementation(compose.materialIconsExtended)
            implementation(compose.material3)
            implementation(compose.runtime)
            implementation(compose.ui)
            implementation("org.jetbrains.compose.ui:ui-backhandler:1.11.1")
            // Stroke order, practice quiz and stroke geometry (docs/04 MED-060…): the Shenzhen Strokes
            // library, `strokesVersion` in gradle.properties.
            implementation("engineering.carr:shenzhen-strokes-compose:$strokesVersion")
            implementation("engineering.carr:shenzhen-strokes-bundled-data:$strokesVersion")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
            // Script conversion and detection (ARCH-196); dictionaries are staged by stageOpenccData.
            implementation("io.github.opencckmp:opencc-core:0.1.0-SNAPSHOT")
            implementation("io.github.opencckmp:opencc-detect:0.1.0-SNAPSHOT")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
        }
        wasmJsMain { kotlin.srcDir(generateWebBuild) }
        wasmJsMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-browser:0.5.0")
            // SQLite compiled to WebAssembly, run by the store worker (ARCH-026); copied by stageWebSqlite.
            implementation(npm("@sqlite.org/sqlite-wasm", "3.54.1-build1"))
        }
        iosMain { kotlin.srcDir(generateIosBuild) }
        androidMain.dependencies {
            // Voice destination: sherpa-onnx engine and the bundled speech model (ARCH-095).
            implementation(project(":voice"))
            // The voices that read books aloud (MED-100): NeuTTS through JNI, or a stub when it is not staged.
            implementation(project(":bookvoice"))
            implementation("androidx.activity:activity-compose:1.12.2")
            // OCR destination: camera preview/capture (CAM-020…) and EXIF orientation of picked images (CAM-041).
            implementation("androidx.camera:camera-core:1.5.3")
            implementation("androidx.camera:camera-camera2:1.5.3")
            implementation("androidx.camera:camera-extensions:1.5.3")
            implementation("androidx.camera:camera-lifecycle:1.5.3")
            implementation("androidx.camera:camera-view:1.5.3")
            // camera-view (through appcompat 1.1.0) and Play services ask only for fragment 1.1.0, which
            // Play Console reports as outdated; the app itself uses no fragments. 1.8.9 needs nothing
            // newer than activity and lifecycle already resolve to.
            implementation("androidx.fragment:fragment:1.8.9")
            implementation("androidx.exifinterface:exifinterface:1.4.1")
            implementation("androidx.datastore:datastore-preferences:1.2.1")
            implementation("androidx.glance:glance-appwidget:1.1.1")
            // PERF-010: installs the baseline profile on devices that did not get it from the store.
            implementation("androidx.profileinstaller:profileinstaller:1.4.1")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
        }
    }
}

// Compose resources (`src/commonMain/composeResources`): the Latin font (ui/theme/AppTypography.kt).
compose.resources {
    packageOfResClass = "com.szdict.app.resources"
    publicResClass = false
}

android {
    namespace = "com.szdict.app"
    compileSdk = 36

    defaultConfig {
        // The package of the existing Play Store listing, so releases update it; the Kotlin namespace stays com.szdict.app.
        applicationId = "engineering.carr.szdict"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    buildFeatures { buildConfig = true }
    // VOICE-095, ARCH-142: how the voice model reaches the device. `play` (the Play bundle) leaves it
    // to the on-demand asset pack :voicepack, which the Play Store downloads when Voice asks; `direct`
    // (the APK of the GitHub release) packages the same files as assets. Release outputs:
    // bundlePlayRelease for Google Play, assembleDirectRelease for the direct APK.
    flavorDimensions += "distribution"
    productFlavors {
        create("play") { dimension = "distribution" }
        create("direct") { dimension = "distribution" }
    }
    assetPacks += listOf(":voicepack", ":bookvoicepack")
    // ARCH-201: the add-ons for Qualcomm phones (settings.gradle.kts) and the chips that get them.
    val qualcomm = rootProject.childProjects.keys.filter { it.startsWith("qualcomm_") }
    if (qualcomm.isNotEmpty()) {
        dynamicFeatures += qualcomm.map { ":$it" }
        bundle { deviceTargetingConfig = file("device_targeting_config.xml") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Uncompressed, so they are read in place: datasets and SQLite packs (DATA-146), models, audio.
    androidResources {
        noCompress += listOf("db", "bin", "onnx", "opus", "m4a", "hzb", "otf", "gguf", "mtv")
        // GLB-103: only the three UI languages ship; translations bundled by libraries are removed.
        // The locale config (res/xml/locales_config.xml) is maintained by hand, so it is not generated.
        localeFilters += listOf("en", "b+zh+Hans", "b+zh+Hant")
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // REL-041: the release workflow signs with the Play upload key, supplied through the environment.
    // Without ANDROID_KEYSTORE_FILE, release builds stay signed with the debug key (local builds).
    signingConfigs {
        val keystore = System.getenv("ANDROID_KEYSTORE_FILE")
        if (!keystore.isNullOrBlank()) {
            create("release") {
                storeFile = file(keystore)
                storeType = "pkcs12"
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
}

// The direct APK packages the voice model the Play bundle delivers as an asset pack (VOICE-095),
// and its manifest removes the foreground-service permissions only the Play flavour needs (ARCH-107).
// The Kotlin Multiplatform layout does not pick a flavour's manifest up by itself.
android.sourceSets.getByName("direct").assets.srcDir(rootProject.file("voicepack/src/main/assets"))
android.sourceSets.getByName("direct").assets.srcDir(rootProject.file("bookvoicepack/src/main/assets"))
android.sourceSets.getByName("direct").manifest.srcFile("src/androidDirect/AndroidManifest.xml")
dependencies {
    // PERF-010: the baseline profile comes from :baselineprofile.
    baselineProfile(project(":baselineprofile"))
}
// PERF-010: one profile for both flavours, kept in src/main/generated/baselineProfiles.
baselineProfile { mergeIntoMain = true }
// The Kotlin Multiplatform layout does not add the plugin's folder to the source set by itself.
android.sourceSets.getByName("main").baselineProfiles.srcDir("src/main/generated/baselineProfiles")
dependencies {
    // Play Asset Delivery for the voice pack (VOICE-095); the Play flavour only.
    "playImplementation"("com.google.android.play:asset-delivery:2.3.0")
}

// Dataset, packs and audio come from the pipeline output (PROD-090); they are copied into the
// (gitignored) Android assets so the APK installs everything except the voice model (PROD-070).
val syncDatasetAssets by tasks.registering(Sync::class) {
    val out = rootProject.file("../pipeline/out")
    from(out) {
        include("mandarin.db", "mandarin-lm.db", "cantonese.db", "cantonese-lm.db")
        include("mandarin-widget.json", "cantonese-widget.json")
        include("packs/**")
        // The English word list feeds the web host's clip generator only (DATA-179).
        exclude("packs/en/**")
        into("data")
    }
    into(layout.projectDirectory.dir("src/androidMain/assets"))
    preserve { include("models/**") }
}
tasks.named("preBuild") { dependsOn(syncDatasetAssets) }

// OpenCC dictionaries and configs for script conversion (ARCH-196, DATA-195): unpacked from the
// opencc-kmp data publication into generated assets (`opencc/…`), without the Jieba and Japanese
// resources the app never uses. The same directory is on the unit-test classpath for host tests.
val openccData by configurations.creating {
    isTransitive = false
    isCanBeConsumed = false
}
dependencies { add(openccData.name, "io.github.opencckmp:opencc-data:0.1.0-SNAPSHOT:resources@zip") }
val openccAssetsDir = layout.buildDirectory.dir("generated/opencc/assets")
val openccConfigs = listOf("t2s", "tw2s", "hk2s", "s2t", "tw2t", "hk2t", "s2hk", "t2hk", "s2tw", "t2tw", "s2twp", "tw2sp", "s2hkp", "hk2sp")
val stageOpenccData by tasks.registering(Sync::class) {
    // Gradle takes the whole zip as the input, so a change of this list alone would not be seen.
    inputs.property("configs", openccConfigs)
    from({ openccData.files.map { zipTree(it) } }) {
        include("opencc/*.ocd2", "opencc/NOTICE", "opencc/LICENSE", "opencc/AUTHORS")
        openccConfigs.forEach { include("opencc/$it.json") }
        exclude("opencc/JP*")
    }
    into(openccAssetsDir)
}
android.sourceSets.getByName("main").assets.srcDir(openccAssetsDir)
android.sourceSets.getByName("test").resources.srcDir(openccAssetsDir)
tasks.named("preBuild") { dependsOn(stageOpenccData) }

// GLB-008: a release without the rare-character fonts is a build error. CI passes -PrequireAppFonts;
// a developer build only warns. A task of its own, because Gradle skips a copy that finds no files,
// together with any check inside it.
fun registerFontCheck(name: String, platform: String, fontsDir: Provider<Directory>) = tasks.register(name) {
    val dir = fontsDir.map { it.asFile }
    val strict = providers.gradleProperty("requireAppFonts").isPresent
    doLast {
        val missing = listOf("regular", "medium", "semibold", "bold").map { "sans-$it.otf" }.filter { !dir.get().resolve(it).isFile }
        if (missing.isNotEmpty()) {
            val message = "$platform fonts not staged ($missing); rare characters will show as boxes " +
                "(run: uv run --no-project --with fonttools --with cffsubr tools/stage-app-fonts.py)"
            if (strict) throw GradleException(message) else logger.warn("WARNING: $message")
        }
    }
}

// The interface font with the rare characters Android's system CJK font lacks (GLB-008,
// AndroidAppFonts.kt), written by tools/stage-app-fonts.py and packaged as assets `fonts/`.
// Without it the app uses the Source Sans resources and rare characters show as boxes.
val androidFontsDir = layout.buildDirectory.dir("android/fonts")
val androidFontAssetsDir = layout.buildDirectory.dir("generated/appfonts/assets")
val checkAndroidFonts = registerFontCheck("checkAndroidFonts", "Android", androidFontsDir)
val stageAndroidFonts by tasks.registering(Sync::class) {
    dependsOn(checkAndroidFonts)
    from(androidFontsDir) {
        include("sans-*.otf")
        into("fonts")
    }
    into(androidFontAssetsDir)
}
android.sourceSets.getByName("main").assets.srcDir(androidFontAssetsDir)
tasks.named("preBuild") { dependsOn(stageAndroidFonts) }

// ---- iOS bundle assets (ARCH-141) ----
// Everything the iOS app reads in place from its bundle, staged into one directory that the Xcode
// project copies as the folder `assets/` (never committed): `data/` (datasets, packs, recorded
// audio), `opencc/`, `strokes/` + `licenses/` (the stroke library's iOS data), `models/` (OCR and
// handwriting graphs), and `fonts/` when tools/stage-app-fonts.py was run. iOS manages speech assets.
val strokeNoticesDir = layout.buildDirectory.dir("stroke-notices")
val stageStrokeNotices by tasks.registering(Sync::class) {
    // What this dictionary contributed to the drawings; the library's own packages carry the rest.
    from(rootProject.layout.projectDirectory.dir("../pipeline/strokes")) {
        include("MODIFICATIONS.txt")
        rename { "Cantonese-strokes.txt" }
        into("licenses")
    }
    from(rootProject.layout.projectDirectory.dir("../pipeline/strokes/expansion")) {
        include("NOTICE.txt", "AnimCJK-COPYING.txt", "GlyphWiki-LICENSE.txt")
        rename { "Stroke-expansion-$it" }
        into("licenses")
    }
    into(strokeNoticesDir)
}
android.sourceSets.getByName("main").assets.srcDir(strokeNoticesDir)
tasks.named("preBuild") { dependsOn(stageStrokeNotices) }
val strokeIosData by configurations.creating {
    isTransitive = false
    isCanBeConsumed = false
}
dependencies { add(strokeIosData.name, "engineering.carr:shenzhen-strokes-bundled-data:$strokesVersion:ios-data@zip") }
val iosAssetsDir = layout.buildDirectory.dir("ios/assets")
val iosFontsDir = layout.buildDirectory.dir("ios/fonts")
val checkIosFonts = registerFontCheck("checkIosFonts", "iOS", iosFontsDir)
val bookVoiceHostedMarker by tasks.registering {
    val marker = layout.buildDirectory.file("ios/hosted/book-voice-hosted")
    outputs.file(marker)
    doLast { marker.get().asFile.writeText("") }
}
val stageIosAssets by tasks.registering(Sync::class) {
    dependsOn(checkIosFonts)
    from(rootProject.file("../pipeline/out")) {
        include("mandarin.db", "mandarin-lm.db", "cantonese.db", "cantonese-lm.db")
        include("mandarin-widget.json", "cantonese-widget.json")
        include("packs/**")
        exclude("packs/packs-report.json")
        exclude("packs/en/**")  // the web host's English clip list (DATA-179)
        into("data")
    }
    from(stageOpenccData)
    from({ strokeIosData.files.map { zipTree(it) } }) { include("strokes/**", "licenses/**") }
    from(stageStrokeNotices)
    // All platforms read with the same ONNX OCR models (ocr2/).
    from(project(":recognition").file("src/androidMain/assets/models")) {
        include("ocr2/*.onnx", "ocr2/rec-labels.txt", "ink/*.tflite", "ink/labels.txt", "ink/script-classes.txt")
        into("models")
    }
    // The interface font with the rare characters is bundled when staged; without it they show as boxes.
    from(iosFontsDir) {
        include("sans-*.otf")
        into("fonts")
    }
    // The voices for books (ARCH-210), when staged. NeuTTS on a Mac leaves its own caches beside the model.
    // With -PhostedBookVoice Apple hosts them instead (ARCH-212) and only a marker is staged; the property is for
    // TestFlight and the App Store, since no other build can download them.
    if (providers.gradleProperty("hostedBookVoice").orNull == "true") from(bookVoiceHostedMarker)
    else from(rootProject.file("bookvoicepack/src/main/assets")) { exclude("**/*.neutts-*") }
    into(iosAssetsDir)
}
tasks.matching { it.name == "embedAndSignAppleFrameworkForXcode" }.configureEach { dependsOn(stageIosAssets) }

// ---- Web static files (ARCH-143, ARCH-145) ----
// `data/` is the pipeline output with a manifest of sizes and content tags: the store worker keeps
// each SQLite file in OPFS under its tag and downloads it again only when the tag changes.
// `data/packs/en/audio-words.txt` (DATA-179) rides along for the server's English clip generator.
val stageWebData by tasks.registering(Sync::class) {
    val out = rootProject.file("../pipeline/out")
    from(out) {
        include("mandarin.db", "mandarin-lm.db", "cantonese.db", "cantonese-lm.db")
        include("mandarin-widget.json", "cantonese-widget.json")
        include("packs/**")
        exclude("packs/packs-report.json")
        into("data")
    }
    into(webStaticRoots[0])
    preserve { include("data/manifest.json") }
    doLast {
        // ARCH-145: the dataset version, and per file its size and SHA-256 — the store worker verifies
        // every download against it and compares it with what is installed to find an update.
        val dir = destinationDir.resolve("data")
        val files = dir.walkTopDown().filter { it.isFile && it.extension == "db" }.sortedBy { it.path }.toList()
        val report = out.resolve("build-report.json").takeIf { it.isFile }?.let { groovy.json.JsonSlurper().parse(it) as? Map<*, *> }
        fun version(dataset: String): String? = ((report?.get(dataset) as? Map<*, *>)?.get("meta") as? Map<*, *>)?.get("dataset_version") as? String
        val versions = listOf("mandarin", "cantonese").associateWith { version(it) }
        val digest = MessageDigest.getInstance("SHA-256")
        val entries = files.joinToString(",") { f ->
            f.inputStream().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            val sha = digest.digest().joinToString("") { b -> "%02x".format(b) }
            val path = f.relativeTo(dir).invariantSeparatorsPath
            // Packs are shared by both modes and built with the Mandarin dataset.
            val fileVersion = versions[if (path.startsWith("cantonese")) "cantonese" else "mandarin"]
            "\"$path\":{\"size\":${f.length()},\"sha256\":\"$sha\"" + (fileVersion?.let { ",\"dataset_version\":\"$it\"" } ?: "") + "}"
        }
        val overall = versions.values.filterNotNull().distinct().joinToString("/").ifEmpty { "unversioned" }
        dir.resolve("manifest.json").writeText("{\"dataset_version\":\"$overall\",\"files\":{$entries}}")
    }
}

// OpenCC dictionaries (ARCH-196), fetched on first use; `index.json` lists them.
val stageWebOpencc by tasks.registering(Sync::class) {
    from(stageOpenccData)
    into(webStaticRoots[1])
    doLast {
        val dir = destinationDir.resolve("opencc")
        val names = dir.listFiles().orEmpty().filter { it.extension == "json" || it.extension == "ocd2" }.map { it.name }.sorted()
        dir.resolve("index.json").writeText(names.joinToString(",", "[", "]") { "\"$it\"" })
    }
}

// Stroke graphics: the app's pack (`strokes/strokes.hzp`, from the library) and the shards of the site's
// word pages and practice sheets (`strokes/<shard>.hzb`), which tools/stage-strokes.sh draws from the same pack.
val strokeWebData by configurations.creating {
    isTransitive = false
    isCanBeConsumed = false
}
dependencies { add(strokeWebData.name, "engineering.carr:shenzhen-strokes-bundled-data:$strokesVersion:web-data@zip") }
val strokeShardsDir = rootProject.layout.projectDirectory.dir("web-strokes/$strokesVersion")
val stageWebStrokes by tasks.registering(Sync::class) {
    from({ strokeWebData.files.map { zipTree(it) } }) { include("strokes/*.hzp", "licenses/**") }
    from(strokeShardsDir) { include("strokes/*.hzb") }
    from(stageStrokeNotices)
    val shards = strokeShardsDir.dir("strokes").asFile
    doFirst {
        if (!shards.resolve("4095.hzb").isFile) throw GradleException("$shards holds no word page strokes: run app/tools/stage-strokes.sh")
    }
    into(webStaticRoots[2])
}

// sqlite-wasm's ES module and binary, loaded by the store worker (wasmJsMain/resources/sqlite-worker.js).
val stageWebSqlite by tasks.registering(Sync::class) {
    dependsOn(rootProject.tasks.named("kotlinWasmNpmInstall"))
    from(rootProject.layout.buildDirectory.dir("wasm/node_modules/@sqlite.org/sqlite-wasm/dist")) {
        include("index.mjs", "sqlite3.wasm", "sqlite3-opfs-async-proxy.js")
        into("sqlite3")
    }
    into(webStaticRoots[3])
}

// The CJK font (ARCH-005) is not built here: `tools/stage-web-fonts.py` cuts Noto Sans CJK into
// frequency subsets under `cjk/fonts/` (see stageWebStatic); without them the app fetches the
// complete font from the font host. Nothing stages a single complete font any more, so the
// `fonts` root stays empty.
val stageWebFont by tasks.registering(Sync::class) {
    into(webStaticRoots[4])
}

// Recognition models and their runtime for the recognition worker (ARCH-093, ARCH-197): the same
// graph files as the Android assets plus ONNX Runtime Web (OCR) and TFLite Web (ink), with `models/manifest.json` naming
// each file's size and SHA-256 and the files of each set. The worker downloads a set on first use,
// verifies it against the manifest and keeps it in Cache Storage (CAM-134). The ink model and the
// runtimes are not in git: recognition/tools/fetch_models.sh, fetch_ocr2_models.sh and fetch_ort_web.sh restore them.
val stageWebModels by tasks.registering(Sync::class) {
    val assets = project(":recognition").file("src/androidMain/assets/models")
    val runtime = project(":recognition").file("web-runtime")
    val ortRuntime = project(":recognition").file("web-ort-runtime")
    val ortFiles = listOf("ort.wasm.min.js", "ort-wasm-simd-threaded.mjs", "ort-wasm-simd-threaded.wasm", "LICENSE")
    val required = listOf(assets.resolve("ink/chinese_lstm_4x192.tflite"), runtime.resolve("tflite_web_api_cc_simd.wasm"), runtime.resolve("tflite_web_api_cc_simd.js")) +
        ortFiles.map { ortRuntime.resolve(it) } + listOf("det.onnx", "cls.onnx", "rec.onnx", "rec-labels.txt").map { assets.resolve("ocr2/$it") }
    from(assets) {
        include("ocr2/*.onnx", "ocr2/rec-labels.txt", "ink/*.tflite", "ink/labels.txt", "ink/script-classes.txt")
        into("models")
    }
    from(runtime) {
        include("tflite_web_api_cc_simd.js", "tflite_web_api_cc_simd.wasm")
        into("models/runtime")
    }
    from(ortRuntime) {
        include(ortFiles)
        into("models/ort-runtime")
    }
    into(webStaticRoots[5])
    preserve { include("models/manifest.json") }
    doFirst {
        required.filterNot { it.isFile }.let { missing ->
            if (missing.isNotEmpty()) throw GradleException("Missing ${missing.joinToString { it.name }}: restore models with :recognition:fetchModels, :recognition:fetchOcr2Models and recognition/tools/fetch_ort_web.sh")
        }
    }
    doLast {
        val dir = destinationDir.resolve("models")
        val files = dir.walkTopDown().filter { it.isFile && it.name != "manifest.json" }.sortedBy { it.relativeTo(dir).invariantSeparatorsPath }.toList()
        fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { b -> "%02x".format(b) }
        val hashes = files.associate { it.relativeTo(dir).invariantSeparatorsPath to (it.length() to sha256(it.readBytes())) }
        val version = sha256(hashes.entries.joinToString("\n") { "${it.key}:${it.value.second}" }.toByteArray()).take(16)
        fun set(vararg folders: String) = hashes.keys.filter { path -> folders.any { path.startsWith("$it/") } }.joinToString(",") { "\"$it\"" }
        val entries = hashes.entries.joinToString(",") { (path, value) -> "\"$path\":{\"size\":${value.first},\"sha256\":\"${value.second}\"}" }
        dir.resolve("manifest.json").writeText("{\"version\":\"$version\",\"sets\":{\"ocr2\":[${set("ort-runtime", "ocr2")}],\"ink\":[${set("runtime", "ink")}]},\"files\":{$entries}}")
    }
}

val stageWebStatic by tasks.registering {
    dependsOn(stageWebData, stageWebOpencc, stageWebStrokes, stageWebSqlite, stageWebFont, stageWebModels)
}
tasks.matching { it.name == "wasmJsBrowserDevelopmentRun" || it.name == "wasmJsBrowserProductionRun" }.configureEach {
    dependsOn(stageWebStatic)
}
// The distribution carries the static files beside the app shell.
tasks.matching { it.name == "wasmJsBrowserDistribution" || it.name == "wasmJsBrowserDevelopmentExecutableDistribution" }.configureEach {
    dependsOn(stageWebStatic)
    webStaticRoots.forEach { (this as AbstractCopyTask).from(it) }
}

// ---- PWA shell (ARCH-145, ARCH-199, GLB-114) ----
// The web app manifest, its icons (drawn from the vector drawables of the Android adaptive icon) and
// the static privacy page, rendered from the policy sources the apps bundle so the two can never differ.

/** One `<path>` of a vector drawable: its outline and a flat colour or a gradient (colour stops in path space). */
class IconPath(val data: String, val evenOdd: Boolean, val color: String?, val gradient: IconGradient?, val name: String = "")
class IconGradient(val radial: Boolean, val numbers: Map<String, Float>, val stops: List<Pair<Float, String>>)
class IconGroup(val rotation: Double, val scale: Double, val translateX: Double, val translateY: Double, val paths: List<IconPath>)

/** The groups of a vector drawable (`M L H V C Z` paths, group rotation / scale / translation, gradients). */
fun readVectorDrawable(file: File): List<IconGroup> {
    val document = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
    fun org.w3c.dom.Element.number(name: String, default: Double) = getAttribute("android:$name").toDoubleOrNull() ?: default
    fun org.w3c.dom.Element.children(tag: String): List<org.w3c.dom.Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<org.w3c.dom.Element>().filter { it.tagName == tag }
    return document.documentElement.children("group").map { group ->
        IconGroup(
            group.number("rotation", 0.0), group.number("scaleX", 1.0), group.number("translateX", 0.0), group.number("translateY", 0.0),
            group.children("path").map { path ->
                val gradient = path.children("aapt:attr").firstOrNull()?.children("gradient")?.firstOrNull()?.let { g ->
                    IconGradient(
                        radial = g.getAttribute("android:type") == "radial",
                        numbers = listOf("startX", "startY", "endX", "endY", "centerX", "centerY", "gradientRadius")
                            .mapNotNull { name -> g.getAttribute("android:$name").toFloatOrNull()?.let { name to it } }.toMap(),
                        stops = g.children("item").map { it.getAttribute("android:offset").toFloat() to it.getAttribute("android:color") },
                    )
                }
                IconPath(
                    path.getAttribute("android:pathData"), path.getAttribute("android:fillType") == "evenOdd",
                    path.getAttribute("android:fillColor").takeIf { it.startsWith("#") }, gradient,
                    path.getAttribute("android:name"),
                )
            },
        )
    }
}

fun iconOutline(path: IconPath): Path2D.Double {
    val out = Path2D.Double(if (path.evenOdd) Path2D.WIND_EVEN_ODD else Path2D.WIND_NON_ZERO)
    val tokens = Regex("[MLHVCZ]|-?[0-9]*\\.?[0-9]+(?:[eE][-+]?[0-9]+)?").findAll(path.data).map { it.value }.toList()
    var i = 0
    var command = ' '
    fun next() = tokens[i++].toDouble()
    while (i < tokens.size) {
        if (tokens[i].length == 1 && tokens[i][0] in "MLHVCZ") command = tokens[i++][0]
        when (command) {
            'M' -> { out.moveTo(next(), next()); command = 'L' }
            'L' -> out.lineTo(next(), next())
            'H' -> out.lineTo(next(), out.currentPoint.y)
            'V' -> out.lineTo(out.currentPoint.x, next())
            'C' -> out.curveTo(next(), next(), next(), next(), next(), next())
            'Z' -> out.closePath()
            else -> throw GradleException("launcher icon: unsupported path command in ${path.data.take(40)}")
        }
    }
    return out
}

fun iconGroupTransform(group: IconGroup): AffineTransform = AffineTransform().apply {
    translate(group.translateX, group.translateY)
    rotate(Math.toRadians(group.rotation))
    scale(group.scale, group.scale)
}

/**
 * One icon of the Web set, as placed on the 1024-unit canvas of the drawables: the mark (the
 * foreground) scaled about its own centre to [markSize] of the square and centred, over the
 * background, the whole clipped to a rounded square of [corner] (a fraction of the side; 0 = none).
 */
class WebIcon(val foreground: List<IconGroup>, val background: List<IconGroup>, val markSize: Double, val corner: Double) {
    private val bounds = foreground.flatMap { group -> group.paths.map { iconGroupTransform(group).createTransformedShape(iconOutline(it)).bounds2D } }
        .reduce { a, b -> a.createUnion(b) }
    /** Fits the mark's bounding box, or — for a circular safe zone — its half diagonal, into [markSize]. */
    private val scale = markSize * 1024.0 / maxOf(bounds.width, bounds.height)
    val markTransform: AffineTransform = AffineTransform().apply {
        translate(512.0, 512.0)
        scale(scale, scale)
        translate(-bounds.centerX, -bounds.centerY)
    }

    private fun paint(path: IconPath): Paint {
        val g = path.gradient ?: return Color.decode(path.color ?: "#000000")
        val fractions = g.stops.map { it.first }.toFloatArray()
        // Java2D wants strictly increasing fractions.
        for (k in 1 until fractions.size) if (fractions[k] <= fractions[k - 1]) fractions[k] = fractions[k - 1] + 1e-4f
        val colors = g.stops.map { Color.decode(it.second) }.toTypedArray()
        val n = g.numbers
        return if (g.radial) RadialGradientPaint(n.getValue("centerX"), n.getValue("centerY"), n.getValue("gradientRadius"), fractions, colors)
        else LinearGradientPaint(n.getValue("startX"), n.getValue("startY"), n.getValue("endX"), n.getValue("endY"), fractions, colors)
    }

    fun png(size: Int, target: File) {
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.scale(size / 1024.0, size / 1024.0)
        val square = RoundRectangle2D.Double(0.0, 0.0, 1024.0, 1024.0, 2048 * corner, 2048 * corner)
        fun draw(groups: List<IconGroup>, outer: AffineTransform?) = groups.forEach { group ->
            val saved = g.transform
            outer?.let(g::transform)
            g.transform(iconGroupTransform(group))
            group.paths.forEach { path -> g.paint = paint(path); g.fill(iconOutline(path)) }
            g.transform = saved
        }
        // The background is filled through the rounded outline itself, so its edge is anti-aliased.
        background.forEach { group -> group.paths.forEach { path -> g.paint = paint(path); g.fill(square) } }
        draw(foreground, markTransform)
        g.dispose()
        ImageIO.write(image, "png", target)
    }

    private fun gradientSvg(name: String, g: IconGradient): String {
        val n = g.numbers
        val stops = g.stops.joinToString("") { (offset, color) -> "<stop offset=\"$offset\" stop-color=\"$color\"/>" }
        return if (g.radial) "<radialGradient id=\"$name\" gradientUnits=\"userSpaceOnUse\" cx=\"${n["centerX"]}\" cy=\"${n["centerY"]}\" r=\"${n["gradientRadius"]}\">$stops</radialGradient>"
        else "<linearGradient id=\"$name\" gradientUnits=\"userSpaceOnUse\" x1=\"${n["startX"]}\" y1=\"${n["startY"]}\" x2=\"${n["endX"]}\" y2=\"${n["endY"]}\">$stops</linearGradient>"
    }
    private fun number(value: Double) = "%.4f".format(Locale.ROOT, value).trimEnd('0').trimEnd('.')
    private fun matrix(t: AffineTransform) =
        "matrix(${number(t.scaleX)} ${number(t.shearY)} ${number(t.shearX)} ${number(t.scaleY)} ${number(t.translateX)} ${number(t.translateY)})"

    /** One foreground path alone on the full 1024 canvas, where it sits in the whole mark: a layer of the iOS icon. */
    fun layerSvg(group: IconGroup, path: IconPath): String {
        val transform = AffineTransform(markTransform).apply { concatenate(iconGroupTransform(group)) }
        val defs = path.gradient?.let { gradientSvg("g0", it) } ?: ""
        val fill = if (path.gradient != null) "url(#g0)" else path.color ?: "#000"
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1024\" height=\"1024\" viewBox=\"0 0 1024 1024\">\n<defs>$defs</defs>\n" +
            "<path transform=\"${matrix(transform)}\" d=\"${path.data}\" fill=\"$fill\"${if (path.evenOdd) " fill-rule=\"evenodd\"" else ""}/>\n</svg>\n"
    }

    fun svg(): String {
        val defs = StringBuilder()
        val body = StringBuilder()
        var id = 0
        fun fill(path: IconPath): String {
            val g = path.gradient ?: return path.color ?: "#000"
            val name = "g${id++}"
            defs.append(gradientSvg(name, g))
            return "url(#$name)"
        }
        background.forEach { group ->
            group.paths.forEach { path -> body.append("<rect width=\"1024\" height=\"1024\" rx=\"${number(1024 * corner)}\" fill=\"${fill(path)}\"/>\n") }
        }
        foreground.forEach { group ->
            val transform = AffineTransform(markTransform).apply { concatenate(iconGroupTransform(group)) }
            body.append("<g transform=\"${matrix(transform)}\">\n")
            group.paths.forEach { path ->
                body.append("<path d=\"${path.data}\" fill=\"${fill(path)}\"${if (path.evenOdd) " fill-rule=\"evenodd\"" else ""}/>\n")
            }
            body.append("</g>\n")
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1024 1024\">\n<defs>$defs</defs>\n$body</svg>\n"
    }
}

val stageWebPwa by tasks.registering {
    val drawables = layout.projectDirectory.dir("src/androidMain/res/drawable")
    val iconForeground = drawables.file("ic_launcher_foreground.xml")
    val iconBackground = drawables.file("ic_launcher_background.xml")
    val policyDir = layout.projectDirectory.dir("src/commonMain/kotlin/com/szdict/app/feature/settings")
    val policySources = listOf("PrivacyPolicy.kt", "PrivacyPolicyEn.kt", "PrivacyPolicyZhHans.kt", "PrivacyPolicyZhHant.kt").map { policyDir.file(it) }
    // The app's English names (short for `short_name`, full for `name` and the privacy page title).
    val appNameSource = layout.projectDirectory.file("src/commonMain/kotlin/com/szdict/app/AppName.kt")
    val target = webStaticRoots[6]
    inputs.files(iconForeground, iconBackground)
    inputs.files(policySources)
    inputs.file(appNameSource)
    inputs.property("layout", 4)
    outputs.dir(target)
    doLast {
        val dir = target.get().asFile
        dir.deleteRecursively()
        dir.resolve("icons").mkdirs()

        // Icons, all square and drawn from the vectors at their own size (nothing is upscaled):
        // the tab and install icons are the mark filling a rounded square of the icon's paper; the
        // Apple icon is the same on a full square (iOS rounds it); the maskable icon is a full
        // square with the mark inside the central safe zone (a circle of 80 % of the side).
        System.setProperty("java.awt.headless", "true")
        val foreground = readVectorDrawable(iconForeground.asFile)
        val background = readVectorDrawable(iconBackground.asFile)
        val tab = WebIcon(foreground, background, markSize = 0.86, corner = 0.22)
        val apple = WebIcon(foreground, background, markSize = 0.80, corner = 0.0)
        val maskable = WebIcon(foreground, background, markSize = 0.66, corner = 0.0)
        dir.resolve("icons/favicon.svg").writeText(tab.svg())
        tab.png(32, dir.resolve("icons/favicon-32.png"))
        tab.png(192, dir.resolve("icons/icon-192.png"))
        tab.png(512, dir.resolve("icons/icon-512.png"))
        apple.png(180, dir.resolve("icons/apple-touch-icon.png"))
        maskable.png(192, dir.resolve("icons/icon-maskable-192.png"))
        maskable.png(512, dir.resolve("icons/icon-maskable-512.png"))

        val appNames = appNameSource.asFile.readText()
        fun appName(key: String) = Regex("const val $key = \"([^\"]+)\"").find(appNames)?.groupValues?.get(1)
            ?: throw GradleException("AppName.kt: $key not found")
        val shortName = appName("EN_SHORT")
        val fullName = appName("EN_FULL")
        dir.resolve("manifest.webmanifest").writeText(
            """{
  "name": "$fullName",
  "short_name": "$shortName",
  "description": "Offline Chinese–English dictionary for Mandarin and Cantonese",
  "id": "/",
  "start_url": "/?app=1",
  "scope": "/",
  "display": "standalone",
  "background_color": "#FAF7F1",
  "theme_color": "#FAF7F1",
  "lang": "en",
  "categories": ["education", "reference"],
  "icons": [
    { "src": "icons/favicon.svg", "sizes": "any", "type": "image/svg+xml", "purpose": "any" },
    { "src": "icons/icon-192.png", "sizes": "192x192", "type": "image/png", "purpose": "any" },
    { "src": "icons/icon-512.png", "sizes": "512x512", "type": "image/png", "purpose": "any" },
    { "src": "icons/icon-maskable-192.png", "sizes": "192x192", "type": "image/png", "purpose": "maskable" },
    { "src": "icons/icon-maskable-512.png", "sizes": "512x512", "type": "image/png", "purpose": "maskable" }
  ]
}
""",
        )

        // The privacy page: the literals of the three policy sources, in source order.
        fun literal(text: String): String {
            val out = StringBuilder()
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\\' && i + 1 < text.length) {
                    when (val e = text[i + 1]) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'u' -> { out.append(text.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 }
                        else -> out.append(e)
                    }
                    i += 2
                } else {
                    out.append(c)
                    i++
                }
            }
            return out.toString()
        }
        fun html(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val string = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
        fun strings(text: String) = string.findAll(text).map { literal(it.groupValues[1]) }.toList()
        val updated = Regex("PRIVACY_LAST_UPDATED: String = \"([0-9-]+)\"").find(policySources[0].asFile.readText())?.groupValues?.get(1)
            ?: throw GradleException("PRIVACY_LAST_UPDATED not found in PrivacyPolicy.kt")
        val languages = listOf("en" to "English", "zh-Hans" to "简体中文", "zh-Hant" to "繁體中文")
        val body = StringBuilder()
        var pageTitle = ""
        policySources.drop(1).forEachIndexed { index, file ->
            val text = file.asFile.readText()
            if (text.contains("\"\"\"") || Regex("\"\\s*\\+").containsMatchIn(text) || Regex("(?<!\\\\)\\$[a-zA-Z{]").containsMatchIn(text)) {
                throw GradleException("${file.asFile.name}: only plain string literals can be rendered into the privacy page")
            }
            val title = Regex("title = (\"(?:[^\"\\\\]|\\\\.)*\")").find(text)?.let { strings(it.groupValues[1]).single() }
            val lastUpdated = Regex("lastUpdated = (\"(?:[^\"\\\\]|\\\\.)*\")").find(text)?.let { strings(it.groupValues[1]).single() }
            val summaryStart = text.indexOf("summary = listOf(")
            val sectionsStart = text.indexOf("sections = listOf(")
            if (title == null || lastUpdated == null || summaryStart < 0 || sectionsStart < summaryStart) {
                throw GradleException("${file.asFile.name}: unexpected shape; update stageWebPwa with the policy sources")
            }
            val summary = strings(text.substring(summaryStart, sectionsStart))
            val sections = text.substring(sectionsStart).split("PolicySection(").drop(1).map { part ->
                val all = strings(part)
                all.first() to all.drop(1)
            }
            if (summary.isEmpty() || sections.isEmpty() || sections.any { it.second.isEmpty() }) {
                throw GradleException("${file.asFile.name}: no policy text found")
            }
            val (tag, _) = languages[index]
            if (index == 0) pageTitle = title
            body.append("<article id=\"$tag\" lang=\"$tag\">\n<h1>${html(title)}</h1>\n<p class=\"updated\">${html(lastUpdated)}</p>\n")
            summary.forEach { body.append("<p class=\"summary\">${html(it)}</p>\n") }
            sections.forEach { (heading, paragraphs) ->
                body.append("<h2>${html(heading)}</h2>\n")
                paragraphs.forEach { body.append("<p>${html(it)}</p>\n") }
            }
            body.append("</article>\n")
        }
        val nav = languages.joinToString(" · ") { (tag, name) -> "<a href=\"#$tag\" lang=\"$tag\" hreflang=\"$tag\">$name</a>" }
        dir.resolve("privacy.html").writeText(
            """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="light dark">
<title>${html(pageTitle)} — ${html(fullName)}</title>
<meta name="description" content="Privacy policy of Shenzhen Dictionary (SZ Dict, 深圳词典): no accounts, no advertising, no telemetry.">
<link rel="canonical" href="https://szdict.com/privacy">
<meta name="robots" content="index, follow">
<meta name="date" content="$updated">
<link rel="icon" type="image/svg+xml" href="/icons/favicon.svg">
<link rel="icon" type="image/png" sizes="32x32" href="/icons/favicon-32.png">
<style>
:root { --bg: #faf7f1; --fg: #2b2925; --muted: #6b665c; --accent: #a53a2b; --border: #ddd7c9; }
@media (prefers-color-scheme: dark) { :root { --bg: #17140f; --fg: #ece8df; --muted: #a39d90; --accent: #e08a78; --border: #37342f; } }
html { background: var(--bg); color: var(--fg); font: 16px/1.6 system-ui, -apple-system, "Segoe UI", Roboto, "Noto Sans", "PingFang SC", "PingFang HK", "Microsoft YaHei", "Noto Sans CJK SC", sans-serif; }
body { max-width: 44rem; margin: 0 auto; padding: 1.5rem 1.25rem 4rem; }
header { display: flex; flex-wrap: wrap; gap: .5rem 1.5rem; justify-content: space-between; align-items: baseline; padding-bottom: 1rem; border-bottom: 1px solid var(--border); }
header .app { font-weight: 600; font-size: 1.15rem; color: var(--fg); text-decoration: none; }
a { color: var(--accent); }
article { padding-top: 1rem; border-bottom: 1px solid var(--border); padding-bottom: 1.5rem; }
h1 { font-size: 1.6rem; margin: 1rem 0 .25rem; }
h2 { font-size: 1.1rem; margin: 1.5rem 0 .5rem; }
p { margin: .5rem 0; }
.updated { color: var(--muted); margin-top: 0; }
.summary { font-size: 1.05rem; }
</style>
</head>
<body>
<header><a class="app" href="/">${html(fullName)}</a><nav aria-label="Languages">$nav</nav></header>
<main>
$body</main>
</body>
</html>
""",
        )
    }
}
// The iOS app icon, also the App Store icon: the Icon Composer document iosApp/SZDict/AppIcon.icon.
// Its layers (Assets/*.svg) are the parts of the two cards, drawn here from the launcher vectors where
// they sit in the mark; its icon.json (groups, Liquid Glass settings, Dark colours) is edited in Icon
// Composer and only read here, to check that every layer it names is drawn. Run after the launcher
// drawables change: `./gradlew :composeApp:generateIosAppIcon`; the document is committed.
val generateIosAppIcon by tasks.registering {
    val iconForeground = layout.projectDirectory.file("src/androidMain/res/drawable/ic_launcher_foreground.xml")
    val document = rootProject.layout.projectDirectory.dir("iosApp/SZDict/AppIcon.icon")
    val settings = document.file("icon.json")
    inputs.files(iconForeground, settings)
    outputs.dir(document.dir("Assets"))
    doLast {
        val foreground = readVectorDrawable(iconForeground.asFile)
        val icon = WebIcon(foreground, emptyList(), markSize = 0.80, corner = 0.0)
        val assets = document.dir("Assets").asFile
        assets.deleteRecursively()
        assets.mkdirs()
        val drawn = foreground.flatMap { group ->
            group.paths.map { path ->
                if (path.name.isEmpty()) throw GradleException("iOS icon: every launcher foreground path needs an android:name (its layer file)")
                assets.resolve("${path.name}.svg").writeText(icon.layerSvg(group, path))
                "${path.name}.svg"
            }
        }.toSet()
        val named = Regex("\"image-name\"\\s*:\\s*\"([^\"]+)\"").findAll(settings.asFile.readText()).map { it.groupValues[1] }.toSet()
        (named - drawn).takeIf { it.isNotEmpty() }?.let { throw GradleException("iOS icon: icon.json names layers that are not drawn: $it") }
    }
}

// Generate the rail logo as a Compose ImageVector from the launcher foreground.
// Run `./gradlew :composeApp:generateAppLogo` after changing the foreground vector.
val generateAppLogo by tasks.registering {
    val drawables = layout.projectDirectory.dir("src/androidMain/res/drawable")
    val iconForeground = drawables.file("ic_launcher_foreground.xml")
    val target = layout.projectDirectory.file("src/commonMain/kotlin/com/szdict/app/ui/kit/AppLogo.kt")
    inputs.file(iconForeground)
    outputs.file(target)
    doLast {
        val icon = WebIcon(readVectorDrawable(iconForeground.asFile), emptyList(), markSize = 0.92, corner = 0.0)
        fun number(value: Double) = "%.4f".format(Locale.ROOT, value).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }
        fun f(value: Number) = number(value.toDouble()) + "f"
        fun color(hex: String) = "Color(0xFF${hex.removePrefix("#").uppercase()})"
        fun brush(path: IconPath): String {
            val g = path.gradient ?: return "SolidColor(${color(path.color ?: "#000000")})"
            val stops = g.stops.joinToString(", ") { (offset, c) -> "${f(offset)} to ${color(c)}" }
            val n = g.numbers
            return if (g.radial) "Brush.radialGradient($stops, center = Offset(${f(n.getValue("centerX"))}, ${f(n.getValue("centerY"))}), radius = ${f(n.getValue("gradientRadius"))})"
            else "Brush.linearGradient($stops, start = Offset(${f(n.getValue("startX"))}, ${f(n.getValue("startY"))}), end = Offset(${f(n.getValue("endX"))}, ${f(n.getValue("endY"))}))"
        }
        val body = StringBuilder()
        icon.foreground.forEach { group ->
            // Uniform scale and rotation only: the matrix is a rotation by atan2(shearY, scaleX) and a scale of its column length.
            val t = AffineTransform(icon.markTransform).apply { concatenate(iconGroupTransform(group)) }
            val scale = Math.hypot(t.scaleX, t.shearY)
            val rotation = Math.toDegrees(Math.atan2(t.shearY, t.scaleX))
            body.append("        group(rotate = ${f(rotation)}, scaleX = ${f(scale)}, scaleY = ${f(scale)}, translationX = ${f(t.translateX)}, translationY = ${f(t.translateY)}) {\n")
            group.paths.forEach { path ->
                val fillType = if (path.evenOdd) ", pathFillType = PathFillType.EvenOdd" else ""
                body.append("            addPath(addPathNodes(\"${path.data}\"), fill = ${brush(path)}$fillType)\n")
            }
            body.append("        }\n")
        }
        target.asFile.writeText(
            """// Generated by `./gradlew :composeApp:generateAppLogo` from the Android launcher foreground.
// Do not edit.
package com.szdict.app.ui.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

/** The two-card mark used in the expanded rail. */
internal val AppLogo: ImageVector by lazy {
    ImageVector.Builder(name = "AppLogo", defaultWidth = 60.dp, defaultHeight = 60.dp, viewportWidth = 1024f, viewportHeight = 1024f).apply {
$body    }.build()
}
""",
        )
    }
}

tasks.named("stageWebStatic") {
    dependsOn(stageWebPwa)
    // `cjk/fonts/` holds the CJK font subsets when tools/stage-web-fonts.sh was run (ARCH-005); empty otherwise.
    val cjk = webStaticRoots[7]
    doLast {
        // The app always finds an index: `{}` says nothing is staged.
        val index = cjk.get().asFile.resolve("fonts/index.json")
        if (!index.isFile) {
            index.parentFile.mkdirs()
            index.writeText("{}")
        }
    }
}

// The distribution's service worker names the files of this build: the shell it keeps for offline
// use (code, workers, SQLite, the privacy page — never the datasets, media, fonts or models) under a
// version derived from their content.
tasks.matching { it.name == "wasmJsBrowserDistribution" }.configureEach {
    doLast {
        val dist = layout.buildDirectory.dir("dist/wasmJs/productionExecutable").get().asFile
        val lazyRoots = setOf("data", "opencc", "strokes", "fonts", "models", "licenses", "share")
        val shell = dist.walkTopDown().filter { it.isFile }.map { it.relativeTo(dist).invariantSeparatorsPath }.filter { path ->
            // Of the icons only the tab icon is part of a start; the installer fetches the others itself.
            (path == "fonts/index.json" || path.substringBefore('/') !in lazyRoots) && path != "sw.js" && (!path.startsWith("icons/") || path == "icons/favicon.svg" || path == "icons/favicon-32.png") &&
                !path.endsWith(".map") && !path.endsWith(".LICENSE.txt") && !path.endsWith(".br") && !path.endsWith(".gz")
        }.sorted().toList()
        val digest = MessageDigest.getInstance("SHA-256")
        shell.forEach { path ->
            digest.update(path.toByteArray())
            digest.update(dist.resolve(path).readBytes())
        }
        val version = digest.digest().take(8).joinToString("") { b -> "%02x".format(b) }
        val worker = dist.resolve("sw.js")
        val marker = "const BUILD = null;"
        val source = worker.readText()
        if (marker !in source) throw GradleException("sw.js: the build marker is missing")
        worker.writeText(source.replace(marker, "const BUILD = {\"version\":\"$version\",\"shell\":[${shell.joinToString(",") { "\"$it\"" }}]};"))
    }
}
