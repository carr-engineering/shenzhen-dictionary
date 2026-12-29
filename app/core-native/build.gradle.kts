// The file layer that opens the dictionaries inside the APK (src/main/cpp, DATA-146). A module of its own,
// because the shared module :core cannot build native Android code.
plugins {
    id("com.android.library")
}

android {
    namespace = "com.szdict.core.packageddb"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    defaultConfig {
        minSdk = 26
        ndk { abiFilters += "arm64-v8a" }
    }
    externalNativeBuild { ndkBuild { path = file("src/main/cpp/Android.mk") } }
}
