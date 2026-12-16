package fr.carnetsante

import fr.carnetsante.core.Profile
import fr.carnetsante.core.ProfileKind
import fr.carnetsante.ui.AnimalIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Rule 9: an animal shows a line icon, never an emoji; a person shows initials. */
class AnimalIconTest {
    @Test fun olderEmojiAreReadAsLineIcons() {
        assertEquals(AnimalIcon.DOG, AnimalIcon.stored("🐶"))
        assertEquals(AnimalIcon.RODENT, AnimalIcon.stored("🐹"))
        assertEquals(AnimalIcon.TURTLE, AnimalIcon.stored("🦎"))
        assertEquals(AnimalIcon.CAT, AnimalIcon.stored("cat"))
        assertNull(AnimalIcon.stored(""))
    }

    @Test fun theSpeciesSuggestsTheIcon() {
        assertEquals(AnimalIcon.CAT, AnimalIcon.ofSpecies("Chat"))
        assertEquals(AnimalIcon.RODENT, AnimalIcon.ofSpecies("Cochon d'Inde"))
        assertEquals(AnimalIcon.BIRD, AnimalIcon.ofSpecies("perruche"))
        assertEquals(AnimalIcon.OTHER, AnimalIcon.ofSpecies("Cheval"))
        assertEquals(AnimalIcon.OTHER, AnimalIcon.ofSpecies(""))
    }

    @Test fun aPersonKeepsInitials() {
        assertNull(AnimalIcon.of(Profile("p", "Camille", icon = "👩")))
        assertEquals(AnimalIcon.CAT, AnimalIcon.of(Profile("a", "Filou", kind = ProfileKind.ANIMAL, icon = "🐱")))
    }
}
