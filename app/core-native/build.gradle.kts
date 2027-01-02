// The app's own native code on Android: the file layer that opens the dictionaries inside the APK (src/main/cpp,
// DATA-146) and the pronunciation scorer (ARCH-215). A module of its own, because the shared modules cannot build it.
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
        externalNativeBuild { ndkBuild { arguments("APP_STL=c++_static") } }
    }
    externalNativeBuild { ndkBuild { path = file("src/main/cpp/Android.mk") } }
}
