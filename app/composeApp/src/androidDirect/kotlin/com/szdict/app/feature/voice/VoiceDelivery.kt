package com.szdict.app.feature.voice

import android.app.Application
import java.io.File

/** The direct APK's voice model: packaged in the APK (ARCH-142, VOICE-095). */
internal object VoiceDelivery {
    fun pack(app: Application, activities: ActivityTracker): AndroidVoiceModelPack = BundledVoiceModelPack(app)

    /** The voices for books are in the APK too; NeuTTS reads files, so they are unpacked before the first use (ARCH-210). */
    fun bookVoices(app: Application, activities: ActivityTracker, complete: (File) -> Boolean): BookVoiceFiles = BundledBookVoices(app)
}
