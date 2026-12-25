package com.szdict.recognition

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.szdict.recognition.ink.InkNet
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The Digital Ink network on ONNX Runtime: four bidirectional LSTM layers, float `[frames, 1, 10]` in,
 * `[frames, 1, classes]` out. The graph is Google's TensorFlow Lite one, converted by
 * `tools/pack_ink_onnx.py` with the same 8-bit weights; `tools/compare_ink.py` compares the two.
 *
 * @param model the bytes of `ink/chinese_lstm_4x192.onnx` as a direct buffer.
 */
internal class OrtInkNet(model: ByteBuffer, threads: Int) : InkNet {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { options ->
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        options.setIntraOpNumThreads(threads)
        options.setInterOpNumThreads(1)
        options.setCPUArenaAllocator(false)
        model.rewind()
        environment.createSession(model, options)
    }
    override val classes: Int =
        (session.outputInfo.values.single().info as ai.onnxruntime.TensorInfo).shape.last().toInt()

    override suspend fun infer(features: FloatArray, frames: Int): FloatArray {
        val input = ByteBuffer.allocateDirect(frames * 10 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        input.put(features, 0, frames * 10).rewind()
        OnnxTensor.createTensor(environment, input, longArrayOf(frames.toLong(), 1, 10)).use { tensor ->
            session.run(mapOf(session.inputNames.first() to tensor)).use { result ->
                return FloatArray(frames * classes).also { (result[0] as OnnxTensor).floatBuffer.get(it) }
            }
        }
    }

    override fun close() = session.close()
}
