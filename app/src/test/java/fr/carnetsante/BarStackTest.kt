package fr.carnetsante

import fr.carnetsante.ui.BarStack
import org.junit.Assert.*
import org.junit.Test

class BarStackTest {
    private val a = Any()
    private val b = Any()

    @Test fun emptyStackHasNoTop() = assertNull(BarStack<String>().top)

    @Test fun lastRegisteredPageIsOnTop() = assertEquals("B", BarStack<String>().put(a, "A").put(b, "B").top)

    @Test fun updatingAPageKeepsItsPosition() {
        val s = BarStack<String>().put(a, "A").put(b, "B").put(a, "A2")
        assertEquals("B", s.top)
        assertEquals(listOf("A2", "B"), s.entries.map { it.second })
    }

    @Test fun removingAnOlderPageKeepsTheNewerOneOnTop() = assertEquals("B", BarStack<String>().put(a, "A").put(b, "B").remove(a).top)

    @Test fun removingTheTopPageRevealsThePreviousOne() = assertEquals("A", BarStack<String>().put(a, "A").put(b, "B").remove(b).top)

    @Test fun removingAnUnknownOwnerChangesNothing() {
        val s = BarStack<String>().put(a, "A")
        assertSame(s, s.remove(Any()))
    }

    @Test fun ownersAreComparedByIdentity() {
        data class Key(val n: Int)
        val s = BarStack<String>().put(Key(1), "x").put(Key(1), "y")
        assertEquals(2, s.entries.size)
    }
}
