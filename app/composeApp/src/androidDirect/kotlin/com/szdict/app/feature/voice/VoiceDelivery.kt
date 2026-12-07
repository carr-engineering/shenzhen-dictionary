package com.szdict.app.feature.voice

import android.app.Application

/** The direct APK's voice model: packaged in the APK (ARCH-142, VOICE-095). */
internal object VoiceDelivery {
    fun pack(app: Application, activities: ActivityTracker): AndroidVoiceModelPack = BundledVoiceModelPack(app)
}
