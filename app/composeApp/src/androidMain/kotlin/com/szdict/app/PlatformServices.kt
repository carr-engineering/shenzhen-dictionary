package com.szdict.app

import android.content.Context

/**
 * Android services handed to feature code through [AppEnv.services] (recognisers, camera, voice…).
 * Feature agents register their implementations here under a well-known key.
 */
object PlatformServices {
    fun create(context: Context, delivery: VoiceDelivery, debug: Boolean): Map<String, Any> = buildMap {
        val activities = com.szdict.app.feature.voice.ActivityTracker(context.applicationContext as android.app.Application)
        put("context", context)
        put(com.szdict.app.feature.ocr.OcrPlatform.KEY, com.szdict.app.feature.ocr.AndroidOcrPlatform(context))
        put(
            com.szdict.app.feature.handwriting.HandwritingPlatform.KEY,
            com.szdict.app.feature.handwriting.HandwritingPlatform { com.szdict.recognition.Recognizers.handwriting(context) },
        )
        put(com.szdict.app.feature.voice.VoiceServices.KEY, com.szdict.app.feature.voice.AndroidVoice.services(context, activities, delivery, debug))
        put(com.szdict.app.feature.pronunciation.PronunciationServices.KEY, com.szdict.app.platform.androidPronunciation(context, activities, debug))
        put(com.szdict.app.feature.books.BookPlatform.KEY, com.szdict.app.feature.books.AndroidBookPlatform(context, activities))
        put(com.szdict.app.feature.books.BookSpeech.KEY, com.szdict.app.feature.books.AndroidBookSpeech(context, activities, delivery))
        put(com.szdict.app.feature.books.NowPlaying.KEY, com.szdict.app.feature.books.AndroidNowPlaying(context, activities))
        put(com.szdict.app.feature.entry.ENTRY_SERVICE_PRACTICE_SHEET, com.szdict.app.integration.AndroidPracticeSheet(context))
        put(com.szdict.app.feature.settings.SETTINGS_SERVICE_WIDGETS, com.szdict.app.integration.widget.AndroidWidgetShelf(context))
    }
}
