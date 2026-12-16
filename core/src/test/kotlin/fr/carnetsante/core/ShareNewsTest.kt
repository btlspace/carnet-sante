package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*

class ShareNewsTest {
    private val me = "aaaaaaaaaaaaaaaa"
    private val lou = "bbbbbbbbbbbbbbbb"
    private val max = "cccccccccccccccc"
    private fun at(millis: Long, device: String) = Hlc(millis, 0, device).toString()
    private fun entry(id: String, category: Category) = Entry(id = id, profileId = "p", category = category, title = id, resource = kotlinx.serialization.json.JsonObject(emptyMap()))

    @Test fun onlyNewStampsOfOtherDevicesAreNews() {
        val before = ShareMeta("s", "p", me, stamps = mapOf("ENTRY/a#title" to Stamp(at(1, lou)), "ENTRY/b#title" to Stamp(at(1, me))))
        val after = before.copy(
            stamps = before.stamps + mapOf(
                "ENTRY/c#title" to Stamp(at(5, lou)), "ENTRY/c#date" to Stamp(at(6, max)),
                "ENTRY/d#title" to Stamp(at(5, me)), "LINK/x+y#x" to Stamp(at(5, lou)),
            ),
            devices = mapOf(lou to "Téléphone de Lou"),
        )
        val news = ShareNews.between(before, after)
        // « c »: its latest change came from max; « a » unchanged; own « d » and the link are not news.
        assertEquals(mapOf("ENTRY/c" to max), news.rows)
        assertEquals("Un autre téléphone", news.name(max))
    }

    @Test fun detailGroupsByPhoneAndNoun() {
        val state = Snapshot(profiles = listOf(Profile("p", "Léo")), entries = listOf(
            entry("i1", Category.INTAKE), entry("m1", Category.MEASURE), entry("d1", Category.DIAPER), entry("d2", Category.DIAPER)))
        val news = ShareNews(
            mapOf("ENTRY/i1" to lou, "ENTRY/m1" to lou, "ENTRY/d1" to max, "ENTRY/d2" to max, "ENTRY/gone" to lou),
            mapOf(lou to "Téléphone de Lou", max to "Téléphone de Max"),
        )
        assertEquals("Téléphone de Lou : une prise, une mesure · Téléphone de Max : 2 couches", news.detail(state))
        assertEquals("4 nouveautés reçues", news.title(state))
        assertEquals(setOf("i1", "m1", "d1", "d2"), news.entries(state).keys)
        assertEquals(mapOf("ENTRY/i1" to max), (news + ShareNews(mapOf("ENTRY/i1" to max))).rows.filterKeys { it == "ENTRY/i1" })
    }
}
