package fr.carnetsante

import fr.carnetsante.core.*
import org.junit.Assert.assertEquals
import org.junit.Test

class EntryProfileTest {
    @Test fun linkedRecordGoesInTheProfileOfItsRecord() {
        val visit = Clinical.create("child", ClinicalInput(Category.CONSULTATION, "Pédiatrie", "2026-11-20"), id = "cvisit")
        // Created from another profile's detail: that profile, whatever is selected.
        assertEquals("child", entryProfile(null, EntryExtras(relatedTo = visit.id, profileId = visit.profileId), "adult"))
        // A plain new record: the selected profile. An edit: the record's own, whatever is passed.
        assertEquals("adult", entryProfile(null, EntryExtras(), "adult"))
        assertEquals("child", entryProfile(visit, EntryExtras(profileId = "adult"), "adult"))
    }
}
