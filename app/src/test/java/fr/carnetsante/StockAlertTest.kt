package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.StockAlert
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class StockAlertTest {
    private val today = LocalDate.parse("2026-12-03")
    private val profiles = listOf(Profile("p1", "Sam"), Profile("p2", "Lou"))
    private fun treatment(title: String, profile: String = "p1") = Clinical.create(profile, ClinicalInput(Category.TREATMENT, title, "2026-11-01",
        details = mapOf("status" to "active", "dose" to "1 comprimé", "frequency" to "Matin et soir")))
    private fun counted(s: Snapshot, name: String, quantity: Double, profile: String = "p1") = Directory.save(s,
        DirectoryItem(kind = DirectoryKind.MEDICATION, name = name, profileId = profile, form = "comprimé", stock = listOf(StockEvent(date = "2026-12-03T09:00:00+01:00", quantity = quantity))))

    @Test fun onlyLowStocksOfTheProfileEmptyFirstThenFewestDays() {
        var s = Snapshot(profiles = profiles, entries = listOf(
            treatment("Lévothyroxine"), treatment("Amlodipine"), treatment("Metformine"), treatment("Ramipril"), treatment("Lévothyroxine", profile = "p2"),
        )).validate()
        s = counted(s, "Lévothyroxine", 10.0) // 5 days: low
        s = counted(s, "Amlodipine", 0.0) // empty
        s = counted(s, "Metformine", 60.0) // 30 days: fine
        // Ramipril is not counted: no alert. Lou's medication is not Sam's.
        s = counted(s, "Lévothyroxine", 2.0, profile = "p2")
        val low = StockAlert.of(s, "p1", today)
        assertEquals(listOf("Amlodipine", "Lévothyroxine"), low.map { it.first.name })
        assertEquals("2 traitements bientôt épuisés", StockAlert.title(low))
        assertEquals("1 traitement épuisé", StockAlert.title(low.take(1)))
        assertEquals("1 traitement bientôt épuisé", StockAlert.title(low.drop(1)))
        assertEquals(listOf("Lévothyroxine"), StockAlert.of(s, "p2", today).map { it.first.name })
    }

    @Test fun nothingWhenNoStockIsLow() {
        val s = counted(Snapshot(profiles = profiles, entries = listOf(treatment("Metformine"))).validate(), "Metformine", 60.0)
        assertTrue(StockAlert.of(s, "p1", today).isEmpty())
    }
}
