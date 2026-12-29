package com.szdict.app

import android.app.Application
import android.content.Context
import android.content.Intent
import com.szdict.app.feature.voice.ActivityTracker
import com.szdict.app.feature.voice.AndroidVoiceModelPack
import com.szdict.app.feature.voice.BookVoiceFiles
import java.io.File

/** Opens the app's one activity, which lives in the module `:androidApp` that packages this one. */
internal fun Intent.toMainActivity(context: Context): Intent = setClassName(context, "com.szdict.app.MainActivity")

/** How this build of the app gets its voices: inside the APK, or from the Play Store (`:androidApp`, one per flavour). */
interface VoiceDelivery {
    /** The speech recognition model (VOICE-095). */
    fun pack(app: Application, activities: ActivityTracker): AndroidVoiceModelPack

    /** The voices that read books aloud (ARCH-210); [complete] says whether a folder holds all of their files. */
    fun bookVoices(app: Application, activities: ActivityTracker, complete: (File) -> Boolean): BookVoiceFiles
}
