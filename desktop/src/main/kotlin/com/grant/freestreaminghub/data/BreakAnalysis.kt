package com.grant.freestreaminghub.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.util.concurrent.Executors

/**
 * The desktop side of commercial-break detection: the same two models as the TV app
 * (BreakAnalysis.kt there), run with ONNX Runtime instead of LiteRT, which has no desktop Java
 * version. The TV's .tflite files were converted to .onnx with tf2onnx (2026-12-04); on 1,200
 * recorded broadcast seconds the sound scores matched LiteRT's (correlation 0.98-1.0 on the
 * classes the detector uses; YAMNet is 8-bit, so the rounding differs a little) and the picture
 * embeddings matched to 0.00001.
 *
 *  - YAMNet (Google, Apache 2.0): 0.975 s of 16 kHz mono sound -> 521 sound-class scores.
 *  - MobileNet V3 small image embedder (Google MediaPipe, Apache 2.0): a 224 x 224 picture -> 1,024 numbers.
 */
object BreakAnalysis {
    /** One thread for all model runs, so four Multi-View boxes never run four models at once. */
    val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "break-analysis").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }

    val model: BreakModel by lazy { BreakDetector.parseModel(resource("breaks/model.json").toString(Charsets.UTF_8)) }

    private val env by lazy { OrtEnvironment.getEnvironment() }
    private val yamnet by lazy { session("breaks/yamnet.onnx") }
    private val mobilenet by lazy { session("breaks/mobilenet_v3_small.onnx") }

    private fun resource(path: String): ByteArray =
        BreakAnalysis::class.java.getResourceAsStream("/$path")!!.use { it.readBytes() }

    private fun session(path: String): OrtSession =
        env.createSession(resource(path), OrtSession.SessionOptions().apply { setIntraOpNumThreads(1); setInterOpNumThreads(1) })

    /** YAMNet's 521 scores for [samples] (16 kHz mono, -1..1). Call on [thread] only. */
    fun soundScores(samples: FloatArray): FloatArray {
        val input = FloatBuffer.wrap(samples, 0, BreakDetector.SOUND_SAMPLES)
        OnnxTensor.createTensor(env, input, longArrayOf(BreakDetector.SOUND_SAMPLES.toLong())).use { t ->
            yamnet.run(mapOf(yamnet.inputNames.first() to t)).use { r ->
                @Suppress("UNCHECKED_CAST")
                return (r[0].value as Array<FloatArray>)[0]
            }
        }
    }

    /** The picture's 1,024-number embedding; [argb] is 224 x 224 pixels. Call on [thread] only. */
    fun pictureEmbedding(argb: IntArray): FloatArray {
        val n = BreakDetector.PICTURE
        val f = FloatArray(n * n * 3)
        var i = 0
        for (c in argb) {
            f[i++] = ((c shr 16) and 0xFF) / 255f
            f[i++] = ((c shr 8) and 0xFF) / 255f
            f[i++] = (c and 0xFF) / 255f
        }
        OnnxTensor.createTensor(env, FloatBuffer.wrap(f), longArrayOf(1, n.toLong(), n.toLong(), 3)).use { t ->
            mobilenet.run(mapOf(mobilenet.inputNames.first() to t)).use { r ->
                @Suppress("UNCHECKED_CAST")
                return (r[0].value as Array<FloatArray>)[0]
            }
        }
    }
}
