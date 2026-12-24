package fr.carnetsante.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.Build
import fr.carnetsante.core.OcrEngine
import fr.carnetsante.core.Recognized
import fr.carnetsante.core.TextRecognition
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.exp

/**
 * The PP-OCRv6 models of the APK (assets/ocr) run by ONNX Runtime, on four threads. The sessions are made from the bytes of
 * the assets (no file is written) and freed by [close]: an engine lives only for one reading.
 */
class OnnxOcrEngine(context: Context) : OcrEngine {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
    private val detection: OrtSession
    private val recognition: OrtSession

    init {
        detection = try { env.createSession(Ocr.asset(context, Ocr.DETECTION), options) } catch (e: Throwable) { options.close(); throw e }
        recognition = try { env.createSession(Ocr.asset(context, Ocr.RECOGNITION), options) } catch (e: Throwable) { detection.close(); options.close(); throw e }
    }

    override fun detect(input: FloatArray, height: Int, width: Int): FloatArray {
        val out = run(detection, input, longArrayOf(1, 3, height.toLong(), width.toLong()))
        check(out.second.fold(1L) { a, b -> a * b } == height.toLong() * width) { "Sortie de détection inattendue." }
        return out.first
    }

    override fun recognize(input: FloatArray, width: Int): Recognized {
        val (data, shape) = run(recognition, input, longArrayOf(1, 3, TextRecognition.HEIGHT.toLong(), width.toLong()))
        check(shape.size == 3 && shape[0] == 1L) { "Sortie de reconnaissance inattendue." }
        val steps = shape[1].toInt(); val classes = shape[2].toInt()
        if (!probabilities(data, steps, classes)) softmax(data, steps, classes)
        return Recognized(steps, classes, data)
    }

    /** Frees each session and the options, even when one of them fails to close; the first failure is thrown after. */
    override fun close() {
        var failure: Throwable? = null
        for (part in listOf<AutoCloseable>(detection, recognition, options)) {
            try { part.close() } catch (e: Throwable) { val first = failure; if (first == null) failure = e else first.addSuppressed(e) }
        }
        val first = failure
        if (first != null) throw first
    }

    /** The first output of [session] for [input], with its shape; input and output names are read from the session. */
    private fun run(session: OrtSession, input: FloatArray, shape: LongArray): Pair<FloatArray, LongArray> {
        val name = session.inputNames.single()
        val output = session.outputInfo.keys.first()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
            session.run(mapOf(name to tensor)).use { result ->
                val value = result.get(output).get() as OnnxTensor
                val buffer = value.floatBuffer
                return FloatArray(buffer.remaining()).also { buffer.get(it) } to value.info.shape
            }
        }
    }

    /** True when every row already holds probabilities (from 0 to 1, summing to 1). */
    private fun probabilities(data: FloatArray, steps: Int, classes: Int): Boolean {
        for (s in 0 until steps) {
            var sum = 0.0
            for (c in 0 until classes) {
                val v = data[s * classes + c]
                if (v < 0f || v > 1f) return false
                sum += v
            }
            if (abs(sum - 1) > 1e-3) return false
        }
        return true
    }

    private fun softmax(data: FloatArray, steps: Int, classes: Int) {
        for (s in 0 until steps) {
            val row = s * classes
            var max = Float.NEGATIVE_INFINITY
            for (c in 0 until classes) max = maxOf(max, data[row + c])
            var sum = 0.0
            for (c in 0 until classes) { val e = exp((data[row + c] - max).toDouble()); data[row + c] = e.toFloat(); sum += e }
            for (c in 0 until classes) data[row + c] = (data[row + c] / sum).toFloat()
        }
    }
}

/** Whether this phone can read documents, and the dictionary of the recognition model. */
object Ocr {
    const val DETECTION = "det.onnx"
    const val RECOGNITION = "rec.onnx"
    const val DICTIONARY = "dict.txt"
    private const val DIRECTORY = "ocr"
    /** The ABIs the APK carries ONNX Runtime for (x86_64 only in debug builds, for the emulator). */
    private val ABIS = setOf("arm64-v8a", "x86_64")

    /** arm64-v8a ou x86_64 parmi Build.SUPPORTED_ABIS, et les assets présents. */
    fun available(context: Context): Boolean {
        if (Build.SUPPORTED_ABIS.none { it in ABIS }) return false
        val files = runCatching { context.assets.list(DIRECTORY)?.toSet() }.getOrNull() ?: return false
        return DETECTION in files && RECOGNITION in files && DICTIONARY in files
    }

    /** The characters of the recognition model, one per line, read as the tests read them (a last empty line is not one). */
    fun dictionary(context: Context): List<String> =
        context.assets.open("$DIRECTORY/$DICTIONARY").bufferedReader(Charsets.UTF_8).use { it.readLines() }
            .let { if (it.lastOrNull()?.isEmpty() == true) it.dropLast(1) else it }

    internal fun asset(context: Context, name: String): ByteArray = context.assets.open("$DIRECTORY/$name").use { it.readBytes() }
}
