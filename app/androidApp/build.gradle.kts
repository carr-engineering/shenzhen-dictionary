// The Android app: the activity, the manifest, signing, the Play and direct flavours, and everything that is
// packaged with it (datasets, voices, Qualcomm's add-ons). The screens and the Android platform code are in the
// shared module :composeApp, which iOS and the web build use too.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("androidx.baselineprofile")
}

// REL-001: one version YYYY.MM.DD-X for every platform (gradle.properties; the release workflow passes its own).
val appVersionName = providers.gradleProperty("appVersionName").get()
// REL-002: versionCode = YYYYMMDD × 100 + X, unless -PappVersionCode overrides it.
val appVersionCode = providers.gradleProperty("appVersionCode").orNull?.toInt()
    ?: requireNotNull(Regex("""(\d{4})\.(\d{2})\.(\d{2})-(\d{1,2})""").matchEntire(appVersionName)) {
        "appVersionName must be YYYY.MM.DD-X (REL-001), was $appVersionName"
    }.destructured.let { (y, m, d, x) -> "$y$m$d".toInt() * 100 + x.toInt() }

android {
    // Not the shared module's com.szdict.app: every module needs its own. The classes stay in com.szdict.app.
    namespace = "com.szdict.android"
    compileSdk = 36

    defaultConfig {
        // The package of the existing Play Store listing, so releases update it; the Kotlin package stays com.szdict.app.
        applicationId = "engineering.carr.szdict"
        // PERF-110: the speed benchmark is an app of its own beside the installed one, whose data it must not touch.
        if (providers.gradleProperty("benchmark").orNull == "true") applicationIdSuffix = ".benchmark"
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
    assetPacks += listOf(":voicepack", ":bookvoices")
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

// Assets, besides those of the libraries: the datasets (below) and what :composeApp stages for every platform.
val datasetAssetsDir = layout.buildDirectory.dir("generated/datasets/assets").get().asFile
android.sourceSets.getByName("main").assets.directories += listOf(
    datasetAssetsDir,
    rootProject.file("composeApp/build/generated/opencc/assets"),
    rootProject.file("composeApp/build/generated/appfonts/assets"),
    rootProject.file("composeApp/build/stroke-notices"),
).map { it.path }
// The direct APK packages the voice models the Play bundle delivers as asset packs (VOICE-095, ARCH-210).
android.sourceSets.getByName("direct").assets.directories += listOf(
    rootProject.file("voicepack/src/main/assets"),
    rootProject.file("bookvoices/src/main/assets"),
).map { it.path }

// PERF-010: one profile for both flavours, kept in src/main/generated/baselineProfiles.
baselineProfile { mergeIntoMain = true }

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":composeApp"))
    implementation(project(":core"))
    implementation(project(":voice"))
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("org.jetbrains.compose.foundation:foundation:1.11.1")
    // The widgets of the manifest are Glance receivers: lint checks them against their base class.
    implementation("androidx.glance:glance-appwidget:1.1.1")
    // Play Asset Delivery for the voice packs (VOICE-095); the Play flavour only.
    "playImplementation"("com.google.android.play:asset-delivery:2.3.0")
    // PERF-010: the baseline profile comes from :baselineprofile.
    baselineProfile(project(":baselineprofile"))
}

// Dataset, packs and audio come from the pipeline output (PROD-090), so the APK installs everything
// except the voice model (PROD-070).
val syncDatasetAssets by tasks.registering(Sync::class) {
    from(rootProject.file("../pipeline/out")) {
        include("mandarin.db", "mandarin-lm.db", "cantonese.db", "cantonese-lm.db")
        include("mandarin-widget.json", "cantonese-widget.json")
        include("packs/**")
        // The English word list feeds the web host's clip generator only (DATA-179).
        exclude("packs/en/**")
        into("data")
    }
    into(datasetAssetsDir)
}
tasks.named("preBuild") { dependsOn(syncDatasetAssets, ":composeApp:stageAndroidAssets") }
