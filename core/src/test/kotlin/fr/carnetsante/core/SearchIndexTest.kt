package fr.carnetsante.core

import org.junit.Test
import kotlin.test.assertEquals

/** B20: the search keeps each record's normalised text, and finds exactly what [select] finds. */
class SearchIndexTest {
    private fun record(id: String, category: Category, title: String, date: String, profile: String = "p", details: Map<String, String> = emptyMap()) =
        Clinical.create(profile, ClinicalInput(category, title, date, details = details), id = id)

    private val state = Snapshot(
        profiles = listOf(Profile("p", "Lou"), Profile("q", "Max")),
        entries = listOf(
            record("a", Category.TREATMENT, "Lévothyrox 75 µg", "2026-11-02", details = mapOf("status" to "active", "dose" to "1 comprimé")),
            record("b", Category.ALLERGY, "Pénicilline", "2010", details = mapOf("reaction" to "Urticaire")),
            record("c", Category.VACCINE, "DTPolio", "2025-10-20"),
            record("d", Category.TREATMENT, "Lévothyrox 100 µg", "2026-12-01", details = mapOf("status" to "active")),
            record("e", Category.TREATMENT, "Lévothyrox 50 µg", "2026-10-01", profile = "q", details = mapOf("status" to "active")),
        ) + (1..300).map { record("v$it", Category.VACCINE, "Rappel $it", "2024-01-%02d".format(it % 28 + 1)) },
    )

    @Test fun findsWhatSelectFinds() {
        val index = SearchIndex(state, "p")
        listOf("", "levothyrox", "LÉVOTHYROX 75", "levothyrox 100", "penicilline urticaire", "rappel 12", "µg", "absent").forEach { query ->
            listOf(null, Category.TREATMENT, Category.VACCINE, Category.ALLERGY).forEach { category ->
                assertEquals(state.select(Selection("p", category, query = query)).map { it.id }, index.find(category, query).map { it.id }, "« $query » in $category")
            }
        }
    }

    @Test fun keepsOnlyTheRecordsAskedFor() {
        val index = SearchIndex(state, "p") { it.category != Category.VACCINE }
        assertEquals(listOf("d", "a"), index.find(null, "levothyrox").map { it.id })
        assertEquals(emptyList(), index.find(null, "rappel").map { it.id })
        assertEquals(listOf("e"), SearchIndex(state, "q").find(null, "levo").map { it.id })
    }
}
