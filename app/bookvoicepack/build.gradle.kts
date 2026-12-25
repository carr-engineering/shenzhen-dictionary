// The voices for books (NeuTTS Mini 1, MED-100) as a Play Asset Delivery pack (ARCH-210), like :voicepack: the Play
// Store downloads it when the user asks for the voices, the app makes no network request itself. The direct APK
// packages the same files (composeApp's `direct` flavour). Staged by tools/fetch-book-voice.sh.
plugins {
    id("com.android.asset-pack")
}

assetPack {
    // The name the app asks the Play Store for (AndroidBookVoice.PACK).
    packName.set("bookvoicepack")
    dynamicDelivery {
        deliveryType.set("on-demand")
    }
}
