package fr.carnetsante.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The illustration icons of the choice tiles of the baby forms (mockup boards SaisieRepas and SaisieCouche, rule 40): 24 dp,
 * 1.8 stroke like the other icons. Written from the mockup's `glyphs.py`; tinted by [androidx.compose.material3.Icon].
 */
object BabyGlyphs {
    val Heart: ImageVector by lazy { glyph("Heart") {
        path("M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z", fill = false, stroke = true)
    } }
    val Tin: ImageVector by lazy { glyph("Tin") {
        path("M7.7 2.5h8.6a1.2 1.2 0 0 1 1.2 1.2v1.6a1.2 1.2 0 0 1 -1.2 1.2h-8.6a1.2 1.2 0 0 1 -1.2 -1.2v-1.6a1.2 1.2 0 0 1 1.2 -1.2z", fill = false, stroke = true)
        path("M5 6.500h14V19a2.500 2.500 0 0 1-2.500 2.500h-9A2.500 2.500 0 0 1 5 19z", fill = false, stroke = true)
        path("M9 11.500h6v5H9z", fill = false, stroke = true)
    } }
    val Glass: ImageVector by lazy { glyph("Glass") {
        path("M5.1 4.1A1 1 0 0 1 6.1 3h11.8a1 1 0 0 1 1 1.1L17.2 20.2a2 2 0 0 1-2 1.8H8.8a2 2 0 0 1-2-1.8z", fill = false, stroke = true)
        path("M6 12a5 5 0 0 1 6 0 5 5 0 0 0 6 0", fill = false, stroke = true)
    } }
    val Dots: ImageVector by lazy { glyph("Dots") {
        path("M3.2 12a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0z", fill = true, stroke = false)
        path("M10.2 12a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0z", fill = true, stroke = false)
        path("M17.2 12a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0z", fill = true, stroke = false)
    } }
    val Clock: ImageVector by lazy { glyph("Clock") {
        path("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", fill = false, stroke = true)
        path("M12 7v5l3 2", fill = false, stroke = true)
    } }
    val Earlier: ImageVector by lazy { glyph("Earlier") {
        path("M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8", fill = false, stroke = true)
        path("M3 3v5h5", fill = false, stroke = true)
        path("M12 7v5l4 2", fill = false, stroke = true)
    } }
    val BreastLeft: ImageVector by lazy { glyph("BreastLeft") {
        path("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0z", fill = false, stroke = true)
        path("M12 3.5a8.5 8.5 0 0 0 0 17z", fill = true, stroke = false)
    } }
    val BreastRight: ImageVector by lazy { glyph("BreastRight") {
        path("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0z", fill = false, stroke = true)
        path("M12 3.5a8.5 8.5 0 0 1 0 17z", fill = true, stroke = false)
    } }
    val BreastBoth: ImageVector by lazy { glyph("BreastBoth") {
        path("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0z", fill = true, stroke = true)
    } }
    val Pee: ImageVector by lazy { glyph("Pee") {
        path("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z", fill = false, stroke = true)
    } }
    val Stool: ImageVector by lazy { glyph("Stool") {
        path("M12 3.5c.5 1.7 2.7 2.3 2.7 4.4 0 .5-.1 1-.4 1.4 1.6.2 2.9 1.5 2.9 3.2 0 .6-.2 1.2-.5 1.7a3.2 3.2 0 0 1-.7 6.3H8a3.2 3.2 0 0 1-.7-6.3 3.2 3.2 0 0 1 2.4-4.9c-.3-.4-.4-.9-.4-1.4 0-2.1 2.2-2.7 2.7-4.4z", fill = false, stroke = true)
    } }
    val Diaper: ImageVector by lazy { glyph("Diaper") {
        path("M3 6h18v4a9 9 0 0 1-18 0Z", fill = false, stroke = true)
        path("M8 6v3", fill = false, stroke = true)
        path("M16 6v3", fill = false, stroke = true)
    } }
    val Drop: ImageVector by lazy { glyph("Drop") {
        path("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z", fill = false, stroke = true)
    } }
    val Bottle: ImageVector by lazy { glyph("Bottle") {
        path("M8 2h8", fill = false, stroke = true)
        path("M9 2v2.8a4 4 0 0 1-1 2.6L7 8.6a4 4 0 0 0-1 2.6V20a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2v-8.8a4 4 0 0 0-1-2.6L16 7.4a4 4 0 0 1-1-2.6V2", fill = false, stroke = true)
        path("M6 14h12", fill = false, stroke = true)
    } }
    val Pee1: ImageVector by lazy { glyph("Pee1") {
        group(3.6f, 3.6f, 0.7f) { path("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z", fill = true, stroke = false) }
    } }
    val Pee2: ImageVector by lazy { glyph("Pee2") {
        group(-0.6f, 4.8f, 0.6f) { path("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z", fill = true, stroke = false) }
        group(10.2f, 4.8f, 0.6f) { path("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z", fill = true, stroke = false) }
    } }
    val Pee3: ImageVector by lazy { glyph("Pee3") {
        group(5.6f, -1.2f, 0.53f) { path("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z", fill = true, stroke = false) }
        group(-0.4f, 10.2f, 0.53f) { path("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z", fill = true, stroke = false) }
        group(11.6f, 10.2f, 0.53f) { path("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z", fill = true, stroke = false) }
    } }
    val Stool1: ImageVector by lazy { glyph("Stool1") {
        group(4.8f, 6.6f, 0.6f) { path("M12 3.5c.5 1.7 2.7 2.3 2.7 4.4 0 .5-.1 1-.4 1.4 1.6.2 2.9 1.5 2.9 3.2 0 .6-.2 1.2-.5 1.7a3.2 3.2 0 0 1-.7 6.3H8a3.2 3.2 0 0 1-.7-6.3 3.2 3.2 0 0 1 2.4-4.9c-.3-.4-.4-.9-.4-1.4 0-2.1 2.2-2.7 2.7-4.4z", fill = true, stroke = false) }
    } }
    val Stool2: ImageVector by lazy { glyph("Stool2") {
        group(2.4f, 2.8f, 0.8f) { path("M12 3.5c.5 1.7 2.7 2.3 2.7 4.4 0 .5-.1 1-.4 1.4 1.6.2 2.9 1.5 2.9 3.2 0 .6-.2 1.2-.5 1.7a3.2 3.2 0 0 1-.7 6.3H8a3.2 3.2 0 0 1-.7-6.3 3.2 3.2 0 0 1 2.4-4.9c-.3-.4-.4-.9-.4-1.4 0-2.1 2.2-2.7 2.7-4.4z", fill = true, stroke = false) }
    } }
    val Stool3: ImageVector by lazy { glyph("Stool3") {
        group(0f, -0.6f, 1f) { path("M12 3.5c.5 1.7 2.7 2.3 2.7 4.4 0 .5-.1 1-.4 1.4 1.6.2 2.9 1.5 2.9 3.2 0 .6-.2 1.2-.5 1.7a3.2 3.2 0 0 1-.7 6.3H8a3.2 3.2 0 0 1-.7-6.3 3.2 3.2 0 0 1 2.4-4.9c-.3-.4-.4-.9-.4-1.4 0-2.1 2.2-2.7 2.7-4.4z", fill = true, stroke = false) }
    } }
    val Liquid: ImageVector by lazy { glyph("Liquid") {
        path("M3 8c2-2 4-2 6 0s4 2 6 0 4-2 6 0", fill = false, stroke = true)
        path("M3 13c2-2 4-2 6 0s4 2 6 0 4-2 6 0", fill = false, stroke = true)
        path("M3 18c2-2 4-2 6 0s4 2 6 0 4-2 6 0", fill = false, stroke = true)
    } }
    val Soft: ImageVector by lazy { glyph("Soft") {
        path("M3.5 17.5c0-2.2 2-3 3.6-4.300S9.500 8 12 8s3.300 3.700 4.900 5.200 3.600 2.100 3.600 4.300c0 1.700-1.400 2.500-3 2.500h-11c-1.600 0-3-.800-3-2.500z", fill = false, stroke = true)
    } }
    val Seedy: ImageVector by lazy { glyph("Seedy") {
        path("M4.4 9a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0z", fill = false, stroke = true)
        path("M13.5 7.5a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", fill = false, stroke = true)
        path("M9.2 14a2.8 2.8 0 1 0 5.6 0a2.8 2.8 0 1 0 -5.6 0z", fill = false, stroke = true)
        path("M16.3 14.5a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0z", fill = false, stroke = true)
        path("M4 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", fill = false, stroke = true)
    } }
    val Pasty: ImageVector by lazy { glyph("Pasty") {
        path("M3 15.500c0-2.800 2.500-4.500 5.500-4.500 1.500 0 2.200.700 3.500.700s2-.700 3.500-.700c3 0 5.500 1.700 5.500 4.500 0 2.300-2.500 3.500-9 3.500s-9-1.200-9-3.500z", fill = true, stroke = false)
    } }
    val Formed: ImageVector by lazy { glyph("Formed") {
        path("M4.300 14.300l10-10a3.800 3.800 0 0 1 5.400 5.400l-10 10a3.800 3.800 0 0 1-5.400-5.400z", fill = false, stroke = true)
    } }
    val Hard: ImageVector by lazy { glyph("Hard") {
        path("M3.8 8.5a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0z", fill = true, stroke = false)
        path("M13.3 10a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0z", fill = true, stroke = false)
        path("M6.8 17a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0z", fill = true, stroke = false)
    } }
}

private class GlyphScope(val builder: ImageVector.Builder) {
    fun path(d: String, fill: Boolean, stroke: Boolean) {
        builder.addPath(
            addPathNodes(d), fill = if (fill) SolidColor(Color.Black) else null, stroke = if (stroke) SolidColor(Color.Black) else null,
            strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }
    /** An SVG « translate(x y) scale(s) » around the origin. */
    fun group(x: Float, y: Float, scale: Float, content: GlyphScope.() -> Unit) {
        builder.addGroup(translationX = x, translationY = y, scaleX = scale, scaleY = scale)
        content()
        builder.clearGroup()
    }
}

private fun glyph(name: String, content: GlyphScope.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).also { GlyphScope(it).content() }.build()
