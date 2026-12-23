package fr.carnetsante

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.core.*
import fr.carnetsante.storage.*
import fr.carnetsante.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import java.io.File

class RelatedRecordsTest {
    @get:Rule val compose = createComposeRule()

    private val visit = Clinical.create("adult", ClinicalInput(Category.CONSULTATION, "Endocrinologie", "2026-11-12", practitioner = "Dr Martin"), id = "visit")

    /**
     * From a consultation's « Liens et documents », « Ajouter un lien ou un document » offers the record categories; the
     * prescription form starts on the consultation's day with its practitioner, and the saved prescription is linked to it.
     */
    @Test fun createsLinkedPrescriptionFromConsultation() {
        var adding by mutableStateOf<Category?>(null)
        var saved: ClinicalInput? = null
        compose.setContent {
            CarnetTheme {
                val c = adding
                if (c == null) Column { RelatedSection(visit, emptyList(), onOpen = {}, onUnlink = {}, onAddNew = { adding = it }, onLinkExisting = {}) }
                else EntryForm(null, c, onDismiss = {}, initialInput = HealthData.linkedInput(visit, c), onSave = { saved = it })
            }
        }
        compose.onNodeWithText("Liens et documents").assertIsDisplayed()
        compose.onNodeWithText("Ajouter un lien ou un document").performClick()
        compose.onNodeWithText("Créer un élément lié").assertExists()
        compose.onNodeWithText("Le nouvel élément est créé déjà lié à cette consultation.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Ordonnance").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(Category.PRESCRIPTION, adding) }
        // The practitioner comes from the consultation.
        compose.onNodeWithText("Dr Martin").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Médicament").performScrollTo().performTextInput("Lévothyrox 75 µg")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val input = saved
            assertNotNull(input)
            assertEquals("2026-11-12", input!!.date)
            assertEquals("Dr Martin", input.practitioner)
        }
        // Saved as the view model does (EntryExtras.relatedTo): the prescription is linked to the consultation, read both ways.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "vault-test-${System.nanoTime()}").apply { mkdirs() }
        val key = Crypto.randomKey()
        try {
            runBlocking {
                val repo = VaultRepository(context, root, key)
                repo.open()
                repo.update { it.copy(profiles = listOf(Profile("adult", "Adult")), entries = listOf(visit)) }
                val prescription = Clinical.create("adult", saved!!, id = "rx")
                repo.saveEntry(prescription, emptyList(), null, relatedTo = visit.id)
                assertEquals(listOf("rx"), repo.state.value.relatedTo("visit").map { it.id })
                assertEquals(listOf("visit"), repo.state.value.relatedTo("rx").map { it.id })
                repo.close()
            }
        } finally { root.deleteRecursively(); key.fill(0) }
    }

    /**
     * A detail can show another profile's record (a directory card lists the records of every profile): a record created
     * from it goes in that record's profile, not the selected one, so the link is valid and nothing typed is lost.
     */
    @Test fun linkedRecordFromAnotherProfileGoesInItsProfile() {
        val childVisit = Clinical.create("child", ClinicalInput(Category.CONSULTATION, "Pédiatrie", "2026-11-20", practitioner = "Dr Martin"), id = "cvisit")
        val input = HealthData.linkedInput(childVisit, Category.PRESCRIPTION).copy(lines = listOf(PrescriptionLine("Amoxicilline 250 mg")))
        // What VaultEntryForm passes when opened from that detail, with « adult » selected.
        val extras = EntryExtras(relatedTo = childVisit.id, profileId = childVisit.profileId)
        assertEquals("child", entryProfile(null, extras, selected = "adult"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "vault-test-${System.nanoTime()}").apply { mkdirs() }
        val key = Crypto.randomKey()
        try {
            runBlocking {
                val repo = VaultRepository(context, root, key)
                repo.open()
                repo.update { it.copy(profiles = listOf(Profile("adult", "Adult"), Profile("child", "Child")), entries = listOf(childVisit)) }
                // In the selected profile the link would be refused.
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking { repo.saveEntry(Clinical.create("adult", input, id = "wrong"), emptyList(), null, relatedTo = childVisit.id) }
                }
                repo.saveEntry(Clinical.create(entryProfile(null, extras, "adult"), input, id = "crx"), emptyList(), null, relatedTo = extras.relatedTo)
                assertEquals("child", repo.state.value.entries.single { it.id == "crx" }.profileId)
                assertEquals(listOf("crx"), repo.state.value.relatedTo("cvisit").map { it.id })
                repo.close()
            }
        } finally { root.deleteRecursively(); key.fill(0) }
    }

    /** A measure imported with a link to a consultation shows that link, to open or remove it, but adds none from itself. */
    @Test fun nonRecordShowsItsLinksWithoutActions() {
        val glucose = Clinical.create("adult", ClinicalInput(Category.MEASURE, "Glycémie", "2026-11-12", measure = "BloodGlucose", value = "95"), id = "glu")
            .copy(source = Source.FHIR, related = listOf("visit"))
        var snapshot by mutableStateOf(Snapshot(profiles = listOf(Profile("adult", "Adult")), entries = listOf(visit, glucose)))
        compose.setContent {
            CarnetTheme {
                val entry = snapshot.entries.single { it.id == "glu" }
                Column {
                    RelatedSection(entry, snapshot.relatedTo(entry.id), onOpen = {}, onUnlink = { snapshot = snapshot.unrelate(entry.id, it.id) },
                        onAddNew = {}, onLinkExisting = {}, addable = false)
                }
            }
        }
        compose.onNodeWithText("Endocrinologie").assertIsDisplayed()
        compose.onNodeWithText("Ajouter un lien ou un document").assertDoesNotExist()
        compose.onNodeWithText("Endocrinologie").performTouchInput { longClick() }
        compose.onNodeWithText("Retirer le lien").performClick()
        compose.runOnIdle { assertFalse(snapshot.related("glu", "visit")) }
    }

    /** « Lier à un élément du carnet » finds a record of the same day first; its row reads « Même jour » and its menu removes the link. */
    @Test fun linksExistingAndUnlinks() {
        val prescription = Clinical.create("adult", ClinicalInput(Category.PRESCRIPTION, "Ordonnance · Lévothyrox", "2026-11-12"), id = "rx")
        val report = Clinical.create("adult", ClinicalInput(Category.EXAM, "Échographie thyroïdienne", "2026-11-05"), id = "echo", requireResults = false)
        var snapshot by mutableStateOf(Snapshot(profiles = listOf(Profile("adult", "Adult")), entries = listOf(visit, prescription, report)))
        var linking by mutableStateOf(false)
        var busy by mutableStateOf(false)
        compose.setContent {
            CarnetTheme {
                val entry = snapshot.entries.single { it.id == "visit" }
                Column {
                    RelatedSection(entry, snapshot.relatedTo(entry.id), onOpen = {}, onUnlink = { snapshot = snapshot.unrelate(entry.id, it.id) },
                        onAddNew = {}, onLinkExisting = { linking = true }, enabled = !busy)
                }
                if (linking) RelatedPicker(HealthData.relatedCandidates(snapshot, entry), onPick = { snapshot = snapshot.relate(entry.id, it.id); linking = false },
                    onDismiss = { linking = false })
            }
        }
        compose.onNodeWithText("Ajouter un lien ou un document").performClick()
        compose.onNodeWithText("Lier à un élément du carnet").performClick()
        // Same day first: the prescription, then the earlier exam.
        compose.onAllNodes(hasClickAction() and (hasText("Ordonnance · Lévothyrox") or hasText("Échographie thyroïdienne")))
            .apply { get(0).assert(hasText("Ordonnance · Lévothyrox")); get(1).assert(hasText("Échographie thyroïdienne")) }
        compose.onNodeWithText("Chercher dans le carnet").performTextInput("echo")
        compose.onNodeWithText("Ordonnance · Lévothyrox").assertDoesNotExist()
        // Once typed, the placeholder is gone: the field is the sheet's only text field.
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNodeWithText("Ordonnance · Lévothyrox").performClick()
        compose.runOnIdle { assertTrue(snapshot.related("visit", "rx")) }
        // The sheet closes; the linked row says it is from the same day.
        compose.onNodeWithText("Chercher dans le carnet").assertDoesNotExist()
        compose.onNodeWithText("Liens et documents · 1").assertIsDisplayed()
        compose.onNodeWithText("Même jour").assertIsDisplayed()
        // While the app is busy the link stays: a long press opens no menu.
        compose.runOnIdle { busy = true }
        compose.onNodeWithText("Ajouter un lien ou un document").assertIsNotEnabled()
        compose.onNodeWithText("Ordonnance · Lévothyrox").performTouchInput { longClick() }
        compose.onNodeWithText("Retirer le lien").assertDoesNotExist()
        compose.runOnIdle { busy = false }
        compose.onNodeWithText("Ordonnance · Lévothyrox").performTouchInput { longClick() }
        compose.onNodeWithText("Retirer le lien").assertIsEnabled().performClick()
        compose.runOnIdle { assertFalse(snapshot.related("visit", "rx")) }
        compose.onNodeWithText("Ordonnance · Lévothyrox").assertDoesNotExist()
        compose.onNodeWithText("Liens et documents").assertIsDisplayed()
    }

    /**
     * Rule 19 (board Consultation): the PDFs of a record are rows of the same block, after its links, and counted with them; a
     * tap opens one, its menu removes it, and « Joindre un PDF » is in the sheet of the block's one action.
     */
    @Test fun filesShareTheBlockWithLinks() {
        val prescription = Clinical.create("adult", ClinicalInput(Category.PRESCRIPTION, "Ordonnance · Lévothyrox", "2026-11-12"), id = "rx")
        var opened = -1; var removed = -1; var attached = 0
        compose.setContent {
            CarnetTheme {
                Column {
                    RelatedSection(visit, listOf(prescription), onOpen = {}, onUnlink = {}, onAddNew = {}, onLinkExisting = {},
                        files = listOf("courrier-endocrino.pdf" to 12_000L), onOpenFile = { opened = it }, onRemoveFile = { removed = it }, onAttach = { attached++ })
                }
            }
        }
        compose.onNodeWithText("Liens et documents · 2").assertIsDisplayed()
        compose.onNodeWithText("PDF joint").assertIsDisplayed()
        compose.onNodeWithText("courrier-endocrino.pdf").performClick()
        compose.runOnIdle { assertEquals(0, opened) }
        compose.onNodeWithContentDescription("Options de courrier-endocrino.pdf").performClick()
        compose.onNodeWithText("Retirer le PDF").performClick()
        compose.runOnIdle { assertEquals(0, removed) }
        compose.onNodeWithText("Ajouter un lien ou un document").performClick()
        compose.onNodeWithText("Joindre un PDF").performClick()
        compose.runOnIdle { assertEquals(1, attached) }
    }
}
