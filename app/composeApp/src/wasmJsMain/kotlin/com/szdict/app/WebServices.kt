package com.szdict.app

import com.szdict.app.feature.books.BookPlatform
import com.szdict.app.feature.books.BookSpeech
import com.szdict.app.feature.books.NowPlaying
import com.szdict.app.feature.books.WebBookPlatform
import com.szdict.app.feature.books.WebBookSpeech
import com.szdict.app.feature.books.WebNowPlaying
import com.szdict.app.feature.handwriting.HandwritingPlatform
import com.szdict.app.feature.handwriting.WebHandwritingPlatform
import com.szdict.app.feature.ocr.OcrPlatform
import com.szdict.app.feature.ocr.WebOcrPlatform
import kotlinx.coroutines.CoroutineScope

/** Web services handed to feature code through [AppEnv.services] (recognisers and the OCR image inputs). */
internal fun webServices(scope: CoroutineScope): Map<String, Any> = mapOf(
    OcrPlatform.KEY to WebOcrPlatform(scope),
    HandwritingPlatform.KEY to WebHandwritingPlatform(scope),
    BookPlatform.KEY to WebBookPlatform(),
    BookSpeech.KEY to WebBookSpeech(),
    NowPlaying.KEY to WebNowPlaying(),
)
