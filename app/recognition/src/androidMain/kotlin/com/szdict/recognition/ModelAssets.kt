package com.szdict.recognition

import android.content.res.AssetManager
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

internal const val MODEL_DIR = "models"

/** Maps an asset straight from the APK when it is stored uncompressed, otherwise reads it into native memory. */
internal fun AssetManager.loadModel(path: String): ByteBuffer {
    try {
        openFd(path).use { fd ->
            FileInputStream(fd.fileDescriptor).use { stream ->
                return stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }
    } catch (_: java.io.IOException) {
        // Compressed in this APK: fall through to a copy.
    }
    val bytes = open(path).use { it.readBytes() }
    return ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).apply { rewind() }
}

internal fun AssetManager.loadLabels(path: String): List<String> =
    open(path).use { it.readBytes() }.toString(Charsets.UTF_8).split('\n').let { if (it.last().isEmpty()) it.dropLast(1) else it }
