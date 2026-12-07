// The voice model (streaming Paraformer, VOICE-020) as a Play Asset Delivery pack (VOICE-095,
// ARCH-142). The Play bundle carries it on demand: Voice asks the Play Store for it when the user
// taps `Download model`, so the install stays small and the app itself makes no network request.
// The direct APK packages the same files as ordinary assets (composeApp's `direct` flavour).
// The files are fetched by tools/fetch-voice-model.sh into src/main/assets/voice-model/.
plugins {
    id("com.android.asset-pack")
}

assetPack {
    // The name the app asks the Play Store for (PlayVoiceModelPack.PACK).
    packName.set("voicepack")
    dynamicDelivery {
        deliveryType.set("on-demand")
    }
}
