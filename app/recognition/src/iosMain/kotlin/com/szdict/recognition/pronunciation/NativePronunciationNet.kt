@file:OptIn(ExperimentalForeignApi::class)

package com.szdict.recognition.pronunciation

import com.szdict.recognition.scorer.pronunciation_add
import com.szdict.recognition.scorer.pronunciation_clear
import com.szdict.recognition.scorer.pronunciation_free
import com.szdict.recognition.scorer.pronunciation_score
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value

/** The scorer of `src/nativeInterop/pronunciation`, linked into the framework. */
object NativePronunciationNet : PronunciationNet {
    override fun add(bytes: ByteArray, shapes: IntArray, ear: Int, blocks: Int, tones: Int, judges: Int, prior: FloatArray) {
        bytes.usePinned { b ->
            shapes.usePinned { s ->
                prior.usePinned { p ->
                    pronunciation_add(b.addressOf(0).reinterpret(), s.addressOf(0), shapes.size, ear, blocks, tones, judges, p.addressOf(0), prior.size)
                }
            }
        }
    }

    override fun score(audio: FloatArray, sounds: IntArray, counts: IntArray, wideTone: Int, wideSound: Int): FloatArray? {
        if (audio.isEmpty() || sounds.isEmpty()) return null
        return memScoped {
            val count = alloc<IntVar>()
            val result = audio.usePinned { x ->
                sounds.usePinned { s ->
                    counts.usePinned { c ->
                        pronunciation_score(x.addressOf(0), audio.size, s.addressOf(0), c.addressOf(0), counts.size, wideTone, wideSound, count.ptr)
                    }
                }
            } ?: return@memScoped null
            FloatArray(count.value) { result[it] }.also { pronunciation_free(result) }
        }
    }

    override fun clear() = pronunciation_clear()
}
