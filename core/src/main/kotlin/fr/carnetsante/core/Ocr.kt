package fr.carnetsante.core

/** Pixels ARGB, rangée par rangée. */
class PageImage(val width: Int, val height: Int, val pixels: IntArray) {
    init { require(width > 0 && height > 0 && pixels.size == width * height) { "Image invalide." } }
}

/**
 * The output of the recognition model: for each of [steps] positions along the line, [classes] probabilities
 * (class 0 is the CTC blank), row after row.
 */
class Recognized(val steps: Int, val classes: Int, val probabilities: FloatArray)

/** The two OCR models (PP-OCRv6 detection and recognition), run by the platform (ONNX Runtime on Android). */
interface OcrEngine : AutoCloseable {
    /** [input] : 1×3×[height]×[width], voir TextDetection.input. Rend [height]×[width] probabilités de 0 à 1. */
    fun detect(input: FloatArray, height: Int, width: Int): FloatArray
    /** [input] : 1×3×48×[width], voir TextRecognition.input. */
    fun recognize(input: FloatArray, width: Int): Recognized
}
