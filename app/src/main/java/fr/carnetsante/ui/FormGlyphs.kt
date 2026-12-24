package fr.carnetsante.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The illustration icons of the choice tiles of the other forms (rule 41: allergy, treatment, intake, appointment, practitioner,
 * pregnancy, night, paper, profile): 24 dp, 1.8 stroke like the other icons. Generated from the mockup's `glyphs.py` (circles and
 * rectangles turned into paths, the dashed circle of « Si besoin » into arcs, the « 3× » text into strokes); tinted by
 * [androidx.compose.material3.Icon]. The baby forms keep theirs in [BabyGlyphs].
 */
object FormGlyphs {
    val Alert: ImageVector by lazy { glyph("Alert") {
        path("m21.730 18-8-14a2 2 0 0 0-3.480 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.730-3", fill = false, stroke = true)
        path("M12 9v4", fill = false, stroke = true)
        path("M12 17h.01", fill = false, stroke = true)
    } }
    val Ban: ImageVector by lazy { glyph("Ban") {
        path("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", fill = false, stroke = true)
        path("m5.700 5.700 12.600 12.600", fill = false, stroke = true)
    } }
    val Pill: ImageVector by lazy { glyph("Pill") {
        path("m10.500 20.500 10-10a4.950 4.950 0 1 0-7-7l-10 10a4.950 4.950 0 1 0 7 7Z", fill = false, stroke = true)
        path("m8.500 8.500 7 7", fill = false, stroke = true)
    } }
    val Food: ImageVector by lazy { glyph("Food") {
        path("M12 6.500c-2-1.600-5-1.200-6.500.800C3.600 9.800 4.300 14.600 6.500 18c1.200 1.900 2.800 3.200 5.500 2 2.700 1.200 4.300-.100 5.500-2 2.200-3.400 2.900-8.200 1-10.700-1.500-2-4.500-2.400-6.500-.800z", fill = false, stroke = true)
        path("M12 6.500c0-1.800.800-3.200 2.500-4", fill = false, stroke = true)
    } }
    val Leaf: ImageVector by lazy { glyph("Leaf") {
        path("M11 20A7 7 0 0 1 9.800 6.100C15.500 5 17 4.480 19 2c1 2 2 4.180 2 8 0 5.500-4.780 10-10 10Z", fill = false, stroke = true)
        path("M2 21c0-3 1.850-5.360 5.080-6C9.500 14.520 12 13 13 12", fill = false, stroke = true)
    } }
    val Level1: ImageVector by lazy { glyph("Level1") {
        path("M4.5 14h2.5a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-2.5a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1z", fill = true, stroke = false)
        path("M10.75 9.5h2.5a1 1 0 0 1 1 1v8.5a1 1 0 0 1 -1 1h-2.5a1 1 0 0 1 -1 -1v-8.5a1 1 0 0 1 1 -1z", fill = false, stroke = true)
        path("M17 4h2.5a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-2.5a1 1 0 0 1 -1 -1v-14a1 1 0 0 1 1 -1z", fill = false, stroke = true)
    } }
    val Level2: ImageVector by lazy { glyph("Level2") {
        path("M4.5 14h2.5a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-2.5a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1z", fill = true, stroke = false)
        path("M10.75 9.5h2.5a1 1 0 0 1 1 1v8.5a1 1 0 0 1 -1 1h-2.5a1 1 0 0 1 -1 -1v-8.5a1 1 0 0 1 1 -1z", fill = true, stroke = false)
        path("M17 4h2.5a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-2.5a1 1 0 0 1 -1 -1v-14a1 1 0 0 1 1 -1z", fill = false, stroke = true)
    } }
    val Level3: ImageVector by lazy { glyph("Level3") {
        path("M4.5 14h2.5a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-2.5a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1z", fill = true, stroke = false)
        path("M10.75 9.5h2.5a1 1 0 0 1 1 1v8.5a1 1 0 0 1 -1 1h-2.5a1 1 0 0 1 -1 -1v-8.5a1 1 0 0 1 1 -1z", fill = true, stroke = false)
        path("M17 4h2.5a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-2.5a1 1 0 0 1 -1 -1v-14a1 1 0 0 1 1 -1z", fill = true, stroke = false)
    } }
    val Sprout: ImageVector by lazy { glyph("Sprout") {
        path("M7 20h10", fill = false, stroke = true)
        path("M10 20c5.500-2.500.800-6.400 3-10", fill = false, stroke = true)
        path("M9.500 9.400c1.100.800 1.800 2.200 2.300 3.700-2 .400-3.500.400-4.800-.300-1.200-.600-2.300-1.900-3-4.200 2.800-.500 4.400 0 5.500.800z", fill = false, stroke = true)
        path("M14.100 6a7 7 0 0 0-1.100 4c1.900-.100 3.300-.600 4.300-1.400 1-1 1.600-2.300 1.700-4.600-2.700.100-4 1-4.900 2z", fill = false, stroke = true)
    } }
    val CalendarCheck: ImageVector by lazy { glyph("CalendarCheck") {
        path("M5 4.5h14a2 2 0 0 1 2 2v12.5a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-12.5a2 2 0 0 1 2 -2z", fill = false, stroke = true)
        path("M8 2.500v4M16 2.500v4M3 10h18", fill = false, stroke = true)
        path("m9 15.500 2 2 4-4", fill = false, stroke = true)
    } }
    val Baby1: ImageVector by lazy { glyph("Baby1") {
        group(1.2f, 0.6f, 0.9f) {
            path("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", fill = false, stroke = true, width = 2.000f)
            path("M5 20a7 7 0 0 1 14 0", fill = false, stroke = true, width = 2.000f)
        }
    } }
    val Baby2: ImageVector by lazy { glyph("Baby2") {
        group(-1.6f, 3.4f, 0.62f) {
            path("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", fill = false, stroke = true, width = 2.903f)
            path("M5 20a7 7 0 0 1 14 0", fill = false, stroke = true, width = 2.903f)
        }
        group(10.8f, 3.4f, 0.62f) {
            path("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", fill = false, stroke = true, width = 2.903f)
            path("M5 20a7 7 0 0 1 14 0", fill = false, stroke = true, width = 2.903f)
        }
    } }
    val Baby3: ImageVector by lazy { glyph("Baby3") {
        group(5.4f, -0.6f, 0.55f) {
            path("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", fill = false, stroke = true, width = 3.273f)
            path("M5 20a7 7 0 0 1 14 0", fill = false, stroke = true, width = 3.273f)
        }
        group(-1.2f, 10.6f, 0.55f) {
            path("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", fill = false, stroke = true, width = 3.273f)
            path("M5 20a7 7 0 0 1 14 0", fill = false, stroke = true, width = 3.273f)
        }
        group(12f, 10.6f, 0.55f) {
            path("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", fill = false, stroke = true, width = 3.273f)
            path("M5 20a7 7 0 0 1 14 0", fill = false, stroke = true, width = 3.273f)
        }
    } }
    val Face1: ImageVector by lazy { glyph("Face1") {
        path("M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", fill = false, stroke = true)
        path("M16 17s-1.500-2.500-4-2.500S8 17 8 17", fill = false, stroke = true)
        path("M8 9.500h.01M16 9.500h.01", fill = false, stroke = true)
    } }
    val Face2: ImageVector by lazy { glyph("Face2") {
        path("M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", fill = false, stroke = true)
        path("M15.500 16.500s-1.200-1.300-3.500-1.300-3.500 1.300-3.500 1.300", fill = false, stroke = true)
        path("M9 9.500h.01M15 9.500h.01", fill = false, stroke = true)
    } }
    val Face3: ImageVector by lazy { glyph("Face3") {
        path("M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", fill = false, stroke = true)
        path("M8 15.500h8", fill = false, stroke = true)
        path("M9 9.500h.01M15 9.500h.01", fill = false, stroke = true)
    } }
    val Face4: ImageVector by lazy { glyph("Face4") {
        path("M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", fill = false, stroke = true)
        path("M8.500 14.500s1.200 1.500 3.500 1.500 3.500-1.500 3.500-1.500", fill = false, stroke = true)
        path("M9 9.500h.01M15 9.500h.01", fill = false, stroke = true)
    } }
    val Face5: ImageVector by lazy { glyph("Face5") {
        path("M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", fill = false, stroke = true)
        path("M8 14s1.500 3 4 3 4-3 4-3", fill = false, stroke = true)
        path("M9 9.500h.01M15 9.500h.01", fill = false, stroke = true)
    } }
    val Tablet: ImageVector by lazy { glyph("Tablet") {
        path("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0z", fill = false, stroke = true)
        path("M6.200 17.800 17.800 6.200", fill = false, stroke = true)
    } }
    val Plus: ImageVector by lazy { glyph("Plus") {
        path("M5 12h14", fill = false, stroke = true)
        path("M12 5v14", fill = false, stroke = true)
    } }
    val Stethoscope: ImageVector by lazy { glyph("Stethoscope") {
        path("M11 2v2", fill = false, stroke = true)
        path("M5 2v2", fill = false, stroke = true)
        path("M5 3H4a2 2 0 0 0-2 2v4a6 6 0 0 0 12 0V5a2 2 0 0 0-2-2h-1", fill = false, stroke = true)
        path("M8 15a6 6 0 0 0 12 0v-3", fill = false, stroke = true)
        path("M18 10a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", fill = false, stroke = true)
    } }
    val Video: ImageVector by lazy { glyph("Video") {
        path("m16 13 5.200 3.500a.500.500 0 0 0 .800-.400V7.900a.500.500 0 0 0-.800-.400L16 10.500", fill = false, stroke = true)
        path("M4 6h10a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z", fill = false, stroke = true)
    } }
    val Siren: ImageVector by lazy { glyph("Siren") {
        path("M7 18v-6a5 5 0 1 1 10 0v6", fill = false, stroke = true)
        path("M5 21a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-1a2 2 0 0 0-2-2H7a2 2 0 0 0-2 2z", fill = false, stroke = true)
        path("M21 12h1", fill = false, stroke = true)
        path("M18.500 4.500 18 5", fill = false, stroke = true)
        path("M2 12h1", fill = false, stroke = true)
        path("M12 2v1", fill = false, stroke = true)
        path("m4.900 4.900.700.700", fill = false, stroke = true)
        path("M12 12v6", fill = false, stroke = true)
    } }
    val Bed: ImageVector by lazy { glyph("Bed") {
        path("M2 4v16", fill = false, stroke = true)
        path("M2 8h18a2 2 0 0 1 2 2v10", fill = false, stroke = true)
        path("M2 17h20", fill = false, stroke = true)
        path("M6 8v9", fill = false, stroke = true)
    } }
    val Home: ImageVector by lazy { glyph("Home") {
        path("M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8", fill = false, stroke = true)
        path("M3 10a2 2 0 0 1 .700-1.500l7-6a2 2 0 0 1 2.600 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z", fill = false, stroke = true)
    } }
    val Phone: ImageVector by lazy { glyph("Phone") {
        path("M13.800 16.600a1 1 0 0 0 1.200-.300l.400-.500a2 2 0 0 1 1.600-.800h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2A18 18 0 0 1 2 4a2 2 0 0 1 2-2h3a2 2 0 0 1 2 2v3a2 2 0 0 1-.800 1.600l-.500.400a1 1 0 0 0-.300 1.200 14 14 0 0 0 6.400 6.400", fill = false, stroke = true)
    } }
    val Building: ImageVector by lazy { glyph("Building") {
        path("M6 2h12a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2z", fill = false, stroke = true)
        path("M9 22v-4h6v4", fill = false, stroke = true)
        path("M8 6h.01M16 6h.01M12 6h.01M12 10h.01M12 14h.01M16 10h.01M16 14h.01M8 10h.01M8 14h.01", fill = false, stroke = true)
    } }
    val Sun: ImageVector by lazy { glyph("Sun") {
        path("M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", fill = false, stroke = true)
        path("M12 2v2M12 20v2M4.900 4.900l1.400 1.400M17.700 17.700l1.400 1.400M2 12h2M20 12h2M6.300 17.700l-1.400 1.400M19.100 4.900l-1.400 1.400", fill = false, stroke = true)
    } }
    val Moon: ImageVector by lazy { glyph("Moon") {
        path("M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z", fill = false, stroke = true)
    } }
    val Times3: ImageVector by lazy { glyph("Times3") {
        path("M5.5 7.5h4.5l-2.6 3.4a3 3 0 1 1-2.4 4.9", fill = false, stroke = true)
        path("M13.5 10.5l5 5M18.5 10.5l-5 5", fill = false, stroke = true)
    } }
    val IfNeeded: ImageVector by lazy { glyph("IfNeeded") {
        path("M12.00 3.50A8.5 8.5 0 0 1 15.22 4.13M18.01 5.99A8.5 8.5 0 0 1 19.84 8.71M20.50 12.00A8.5 8.5 0 0 1 19.87 15.22M18.01 18.01A8.5 8.5 0 0 1 15.29 19.84M12.00 20.50A8.5 8.5 0 0 1 8.78 19.87M5.99 18.01A8.5 8.5 0 0 1 4.16 15.29M3.50 12.00A8.5 8.5 0 0 1 4.13 8.78M5.99 5.99A8.5 8.5 0 0 1 8.71 4.16", fill = false, stroke = true)
        path("M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", fill = true, stroke = false)
    } }
    val Play: ImageVector by lazy { glyph("Play") {
        path("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", fill = false, stroke = true)
        path("m10 8.500 5.500 3.500-5.500 3.500z", fill = false, stroke = true)
    } }
    val Done: ImageVector by lazy { glyph("Done") {
        path("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", fill = false, stroke = true)
        path("m8.500 12.300 2.500 2.500 4.800-5", fill = false, stroke = true)
    } }
    val Stop: ImageVector by lazy { glyph("Stop") {
        path("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", fill = false, stroke = true)
        path("M10 9h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1z", fill = false, stroke = true)
    } }
    val Card: ImageVector by lazy { glyph("Card") {
        path("M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2z", fill = false, stroke = true)
        path("M2 10h20", fill = false, stroke = true)
        path("M6 15h4", fill = false, stroke = true)
    } }
    val ShieldPlus: ImageVector by lazy { glyph("ShieldPlus") {
        path("M20 13c0 5-3.500 7.500-7.660 8.950a1 1 0 0 1-.670-.010C7.500 20.500 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.500-1.200 6.240-2.720a1.170 1.170 0 0 1 1.520 0C14.510 3.810 17 5 19 5a1 1 0 0 1 1 1z", fill = false, stroke = true)
        path("M9 12h6", fill = false, stroke = true)
        path("M12 9v6", fill = false, stroke = true)
    } }
    val Doc: ImageVector by lazy { glyph("Doc") {
        path("M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z", fill = false, stroke = true)
        path("M14 2v4a2 2 0 0 0 2 2h4", fill = false, stroke = true)
        path("M8 13h8M8 17h5", fill = false, stroke = true)
    } }
    val IdCard: ImageVector by lazy { glyph("IdCard") {
        path("M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2z", fill = false, stroke = true)
        path("M6.5 11a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", fill = false, stroke = true)
        path("M5.500 16a3 3 0 0 1 6 0", fill = false, stroke = true)
        path("M14.500 10h4M14.500 14h3", fill = false, stroke = true)
    } }
    val User: ImageVector by lazy { glyph("User") {
        path("M7.5 8a4.5 4.5 0 1 0 9 0a4.5 4.5 0 1 0 -9 0z", fill = false, stroke = true)
        path("M4 21a8 8 0 0 1 16 0", fill = false, stroke = true)
    } }
    val Paw: ImageVector by lazy { glyph("Paw") {
        path("M9 4a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", fill = false, stroke = true)
        path("M16 8a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", fill = false, stroke = true)
        path("M18 16a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", fill = false, stroke = true)
        path("M9 10a5 5 0 0 1 5 5v3.500a3.500 3.500 0 0 1-6.840 1.045Q6.520 17.480 4.460 16.840A3.500 3.500 0 0 1 5.500 10Z", fill = false, stroke = true)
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
    val Drop: ImageVector by lazy { glyph("Drop") {
        path("M12 22a7 7 0 0 0 7-7c0-2-1-3.9-3-5.5s-3.5-4-4-6.5c-.5 2.5-2 4.9-4 6.5C6 11.1 5 13 5 15a7 7 0 0 0 7 7z", fill = false, stroke = true)
    } }
    // The three storages of a shared profile (mockup boards PartageStockage and PartageRejoindreAvance): Nextcloud, WebDAV, phone folder.
    val Cloud: ImageVector by lazy { glyph("Cloud") {
        path("M17.5 19H9a7 7 0 1 1 6.710-9h1.790a4.500 4.500 0 1 1 0 9Z", fill = false, stroke = true)
    } }
    val Server: ImageVector by lazy { glyph("Server") {
        path("M5 3h14a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2z", fill = false, stroke = true)
        path("M5 14h14a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2z", fill = false, stroke = true)
        path("M7 6.500h.01", fill = false, stroke = true)
        path("M7 17.500h.01", fill = false, stroke = true)
    } }
    /** Two versions of one change (board PartageActif « Modifications en conflit », board ConsultationConflit banner). */
    val Merge: ImageVector by lazy { glyph("Merge") {
        path("M15 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", fill = false, stroke = true)
        path("M3 6a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", fill = false, stroke = true)
        path("M6 21V9a9 9 0 0 0 9 9", fill = false, stroke = true)
    } }
    /** An appointment to come (rule 49): a calendar with a clock, the band « À venir » and the pastille of the Historique. */
    val CalendarClock: ImageVector by lazy { glyph("CalendarClock") {
        path("M21 7.500V6a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h3.500M16 2v4M8 2v4M3 10h5", fill = false, stroke = true)
        path("M10 16a6 6 0 1 0 12 0a6 6 0 1 0 -12 0z", fill = false, stroke = true)
        path("M17.500 17.500 16 16.300V14", fill = false, stroke = true)
    } }
    // The types of a document to classify by hand (board LectureEchec): a written page, a lab flask, an exam's trace.
    val Report: ImageVector by lazy { glyph("Report") {
        path("M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z", fill = false, stroke = true)
        path("M14 2v4a2 2 0 0 0 2 2h4", fill = false, stroke = true)
        path("M10 9H8M16 13H8M16 17H8", fill = false, stroke = true)
    } }
    val Flask: ImageVector by lazy { glyph("Flask") {
        path("M10 2v7.527a2 2 0 0 1-.211.896L4.72 20.55a1 1 0 0 0 .9 1.45h12.76a1 1 0 0 0 .9-1.45l-5.069-10.127A2 2 0 0 1 14 9.527V2", fill = false, stroke = true)
        path("M8.5 2h7", fill = false, stroke = true)
        path("M7 16h10", fill = false, stroke = true)
    } }
    val Pulse: ImageVector by lazy { glyph("Pulse") {
        path("M2 12h3l2-6 4 12 3-9 2 3h6", fill = false, stroke = true)
    } }
    val Folder: ImageVector by lazy { glyph("Folder") {
        path("M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.900a2 2 0 0 1-1.690-.900L9.600 3.900A2 2 0 0 0 7.930 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z", fill = false, stroke = true)
    } }
}

private class FormGlyphScope(val builder: ImageVector.Builder) {
    fun path(d: String, fill: Boolean, stroke: Boolean, width: Float = 1.8f) {
        builder.addPath(
            addPathNodes(d), fill = if (fill) SolidColor(Color.Black) else null, stroke = if (stroke) SolidColor(Color.Black) else null,
            strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }
    /** An SVG « translate(x y) scale(s) » around the origin. */
    fun group(x: Float, y: Float, scale: Float, content: FormGlyphScope.() -> Unit) {
        builder.addGroup(translationX = x, translationY = y, scaleX = scale, scaleY = scale)
        content()
        builder.clearGroup()
    }
}

private fun glyph(name: String, content: FormGlyphScope.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).also { FormGlyphScope(it).content() }.build()
