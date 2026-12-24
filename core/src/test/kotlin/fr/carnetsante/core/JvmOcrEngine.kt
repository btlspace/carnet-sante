package fr.carnetsante.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.exp

/**
 * The test engine: the app's PP-OCRv6 models (app/src/main/assets/ocr) run by ONNX Runtime for the JVM.
 * Missing models fail the test: they are fetched by scripts/ocr-models/fetch.sh, never skipped.
 */
class JvmOcrEngine : OcrEngine {
    private val env = OrtEnvironment.getEnvironment()
    private val detection: OrtSession
    private val recognition: OrtSession
    val dictionary: List<String>

    init {
        val det = model("det.onnx"); val rec = model("rec.onnx"); val dict = model("dict.txt")
        detection = env.createSession(det.path)
        recognition = env.createSession(rec.path)
        dictionary = dict.readLines(Charsets.UTF_8).let { if (it.lastOrNull()?.isEmpty() == true) it.dropLast(1) else it }
    }

    override fun detect(input: FloatArray, height: Int, width: Int): FloatArray {
        val out = run(detection, input, longArrayOf(1, 3, height.toLong(), width.toLong()))
        check(out.second.fold(1L) { a, b -> a * b } == height.toLong() * width) { "Sortie de détection inattendue : ${out.second.toList()}" }
        return out.first
    }

    override fun recognize(input: FloatArray, width: Int): Recognized {
        val (data, shape) = run(recognition, input, longArrayOf(1, 3, TextRecognition.HEIGHT.toLong(), width.toLong()))
        check(shape.size == 3 && shape[0] == 1L) { "Sortie de reconnaissance inattendue : ${shape.toList()}" }
        val steps = shape[1].toInt(); val classes = shape[2].toInt()
        // Blank, the dictionary, then the space.
        check(classes == dictionary.size + 2) { "$classes classes pour un dictionnaire de ${dictionary.size} entrées" }
        if (!probabilities(data, steps, classes)) softmax(data, steps, classes)
        return Recognized(steps, classes, data)
    }

    override fun close() {
        detection.close()
        recognition.close()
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

    private companion object {
        val DIRECTORY = File(System.getProperty("user.dir"), "../app/src/main/assets/ocr")

        fun model(name: String): File {
            val file = File(DIRECTORY, name)
            if (!file.isFile) throw AssertionError("Modèle absent : ${file.path}. Lancer scripts/ocr-models/fetch.sh")
            return file
        }
    }
}
