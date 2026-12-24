package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*

class ReadingLayoutTest {
    private fun line(text: String, left: Double, top: Double, page: Int = 1, right: Double = left + 0.1, conf: Double = 0.99) =
        ReadLine(page, text, Box(left, top, right, top + 0.012), conf)

    @Test fun cellsOfTheSameHeightMakeOneRowLeftToRight() {
        val rows = ReadingLayout.rows(ReadDocument(1, listOf(line("13,8", 0.45, 0.300), line("Hémoglobine", 0.08, 0.301), line("g/dL", 0.60, 0.300), line("Plaquettes", 0.08, 0.330))))
        assertEquals(listOf("Hémoglobine 13,8 g/dL", "Plaquettes"), rows.map { it.text })
    }
    @Test fun aSlightSlopeKeepsTheRow() {   // Review Focus 2 : 2 % de pente sur la largeur
        val rows = ReadingLayout.rows(ReadDocument(1, listOf(line("Ferritine", 0.08, 0.400), line("38", 0.45, 0.408), line("µg/L", 0.60, 0.411), line("30 - 400", 0.80, 0.415))))
        assertEquals(listOf("Ferritine 38 µg/L 30 - 400"), rows.map { it.text })
    }
    @Test fun aTiltedPhotoIsStraightenedBeforeRowsAreMade() {   // photo de biais : 3 % de pente, colonnes écartées
        val tilt = -0.03   // le côté droit monte
        val cells = listOf("Hématies" to 0.08, "4,52" to 0.45, "T/L" to 0.58, "3,80 - 5,20" to 0.72)
        val names = listOf("Hématies", "Hémoglobine", "Hématocrite", "VGM")
        val lines = names.flatMapIndexed { i, name -> cells.mapIndexed { k, (text, x) -> line(if (k == 0) name else "$text·$i", x, 0.300 + i * 0.018 + tilt * (x - 0.08)) } }
        val rows = ReadingLayout.rows(ReadDocument(1, lines.shuffled(java.util.Random(7))))
        assertEquals(names.mapIndexed { i, n -> "$n 4,52·$i T/L·$i 3,80 - 5,20·$i" }, rows.map { it.text })
    }
    @Test fun aSingleChanceMeetingDoesNotTiltThePage() {   // une rangée isolée à droite reste seule
        val rows = ReadingLayout.rows(ReadDocument(1, listOf(line("Dr Camille Martin", 0.08, 0.100), line("3 place de la Mairie", 0.08, 0.160),
            line("Ville-Fictive, le 12/11/2026", 0.55, 0.180), line("Doliprane 1000 mg", 0.08, 0.240))))
        assertEquals(listOf("Dr Camille Martin", "3 place de la Mairie", "Ville-Fictive, le 12/11/2026", "Doliprane 1000 mg"), rows.map { it.text })
    }
    @Test fun stackedLinesNeverShareARow() {   // photo inclinée : les boîtes de deux longues lignes voisines se recouvrent en hauteur
        fun tall(text: String, top: Double) = ReadLine(1, text, Box(0.125, top, 0.56, top + 0.023), 0.95)
        val rows = ReadingLayout.rows(ReadDocument(1, listOf(tall("Spasfon 80 mg : 2 comprimés 3 fois par jour", 0.271), tall("Gaviscon : 1 sachet 3 fois par jour", 0.287))))
        assertEquals(listOf("Spasfon 80 mg : 2 comprimés 3 fois par jour", "Gaviscon : 1 sachet 3 fois par jour"), rows.map { it.text })
    }
    @Test fun pagesNeverMix() {
        val rows = ReadingLayout.rows(ReadDocument(2, listOf(line("A", 0.1, 0.3, page = 2), line("B", 0.1, 0.3, page = 1))))
        assertEquals(listOf(1 to "B", 2 to "A"), rows.map { it.page to it.text })
    }
    @Test fun rowConfidenceIsItsWeakestCell() {
        assertEquals(0.71, ReadingLayout.rows(ReadDocument(1, listOf(line("TSH", 0.08, 0.3), line("2,1", 0.45, 0.3, conf = 0.71)))).single().confidence)
    }
    @Test fun countsFollowEvidence() {
        val ok = Evidence(1, "x", null); val doubt = Evidence(1, "y", null, doubt = true)
        val p = DocumentProposal(ReadKind.LAB, date = Proposed("2026-11-12", ok), results = listOf(Proposed(ResultInput("TSH", "2,1"), doubt)))
        assertEquals(2, p.proposedCount); assertEquals(1, p.doubtCount)
    }
}
