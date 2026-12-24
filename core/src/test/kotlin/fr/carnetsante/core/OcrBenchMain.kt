package fr.carnetsante.core

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The reading bench read by the app's own reading (`./gradlew :core:ocrBench`): each image of
 * scripts/reading-bench/out (made by make_docs.py) is shrunk to a long side of 2000 pixels, as the app renders its
 * pages, then read by [PageReader] with the PP-OCRv6 models ([JvmOcrEngine]); `engine`, `engineVersion` and
 * `document` are written into each .json of the bench, the rest of the file is kept.
 *
 * Arguments: the images folder, then the .json folder (both relative to core/).
 */
fun main(args: Array<String>) {
    val images = File(args.getOrElse(0) { "../scripts/reading-bench/out" })
    val folder = File(args.getOrElse(1) { "src/test/resources/reading" })
    require(images.isDirectory) { "Images absentes : ${images.path}. Lancer python3 -I scripts/reading-bench/make_docs.py" }
    require(folder.isDirectory) { "Dossier des .json absent : ${folder.path}" }
    val files = folder.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.name }
    val times = ArrayList<Double>()
    JvmOcrEngine().use { engine ->
        for (file in files) {
            val data = OcrBench.json.parseToJsonElement(file.readText()).jsonObject
            val pages = data.getValue("images").jsonArray.map { it.jsonPrimitive.content }
            val lines = ArrayList<ReadLine>()
            pages.forEachIndexed { i, name ->
                val page = OcrBench.page(File(images, name))
                val start = System.nanoTime()
                lines += PageReader.read(page, i + 1, engine, engine.dictionary)
                times += (System.nanoTime() - start) / 1e6
            }
            val read = buildJsonObject {
                for ((key, value) in data) if (key !in setOf("engine", "engineVersion", "document")) put(key, value)
                put("engine", "paddle")
                put("engineVersion", OcrBench.VERSION)
                put("document", buildJsonObject {
                    put("pages", pages.size)
                    put("lines", buildJsonArray { for (l in lines) add(OcrBench.line(l)) })
                })
            }
            file.writeText(OcrBench.json.encodeToString(JsonObject.serializer(), read) + "\n")
            println("${file.nameWithoutExtension} : ${lines.size} lignes")
        }
    }
    println(String.format(Locale.FRANCE, "%d pages, %.0f ms par page en moyenne (de %.0f à %.0f)", times.size, times.average(), times.min(), times.max()))
}

object OcrBench {
    const val VERSION = "PP-OCRv6 small, ONNX Runtime 1.32.0, lecture de l'app"
    /** The app renders pages with a long side of 2000 pixels. */
    const val LONG_SIDE = 2000

    @OptIn(ExperimentalSerializationApi::class)
    val json = Json { prettyPrint = true; prettyPrintIndent = " " }

    /** The image at [file], shrunk (bilinear) to a long side of [LONG_SIDE] when it is longer. */
    fun page(file: File): PageImage {
        val source = ImageIO.read(file) ?: error("Image illisible : ${file.path}")
        val scale = minOf(1.0, LONG_SIDE.toDouble() / max(source.width, source.height))
        val width = (source.width * scale).roundToInt(); val height = (source.height * scale).roundToInt()
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            drawImage(source, 0, 0, width, height, null)
            dispose()
        }
        return PageImage(width, height, image.getRGB(0, 0, width, height, null, 0, width))
    }

    fun line(l: ReadLine) = buildJsonObject {
        put("page", l.page)
        put("text", l.text)
        put("box", buildJsonObject {
            put("left", round(l.box.left, 5)); put("top", round(l.box.top, 5)); put("right", round(l.box.right, 5)); put("bottom", round(l.box.bottom, 5))
        })
        put("confidence", round(l.confidence, 4))
    }

    private fun round(v: Double, digits: Int): JsonPrimitive {
        val f = Math.pow(10.0, digits.toDouble())
        return JsonPrimitive((v * f).roundToInt() / f)
    }
}
