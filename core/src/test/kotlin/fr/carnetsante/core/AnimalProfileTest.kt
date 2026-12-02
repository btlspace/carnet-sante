package fr.carnetsante.core

import ca.uhn.fhir.context.FhirContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.jsonObject
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator
import org.junit.Test
import kotlin.test.*

class AnimalProfileTest {
    private val people = listOf(Profile("p1", "Sam", icon = "👨"), Profile("p2", "Lou"))
    private val pets = listOf(Profile("a1", "Rex", kind = ProfileKind.ANIMAL, species = "Chien", icon = "🐶"), Profile("a2", "Mina", kind = ProfileKind.ANIMAL, species = "Chat"))
    private fun record(profile: String, practitioner: String, category: Category = Category.CONSULTATION, title: String = "Consultation") =
        Clinical.create(profile, ClinicalInput(category, title, "2026-11-10", practitioner = practitioner))
    private val snapshot = Snapshot(profiles = people + pets, entries = listOf(
        record("p1", "Dr Martin"), record("p2", "Dr Martin"), record("a1", "Dr Vétérinaire Roux"), record("a2", "Dr Vétérinaire Roux"),
        record("a1", "Dr Martin"), record("a1", "Clinique vétérinaire des Lilas", Category.EXAM, "Radio"),
        record("a1", "", Category.TREATMENT, "Milbemax"), record("p1", "", Category.TREATMENT, "Doliprane"),
    )).validate()

    @Test fun oldProfilesReadAsPeopleWithoutIcon() {
        val p = json.decodeFromString<Profile>("""{"id":"p","name":"Sam","birthDate":"","gender":"unknown"}""")
        assertEquals(ProfileKind.HUMAN, p.kind); assertEquals("", p.icon); assertFalse(p.animal)
        val stored = json.decodeFromString<DirectoryItem>("""{"id":"d","kind":"PRACTITIONER","name":"Dr Martin"}""")
        assertFalse(stored.animal, "a card saved before animals existed is the people's")
        val round = json.decodeFromString<Profile>(json.encodeToString(Profile.serializer(), pets.first()))
        assertEquals(pets.first(), round)
    }

    @Test fun animalsHaveTheirOwnPractitioners() {
        assertEquals(listOf("Dr Martin"), Directory.cards(snapshot, DirectoryKind.PRACTITIONER, "p1").map { it.name })
        assertEquals(2, Directory.cards(snapshot, DirectoryKind.PRACTITIONER, "p1").single().entries.size, "an animal's record does not count on the people's card")
        val vets = Directory.cards(snapshot, DirectoryKind.PRACTITIONER, "a1")
        assertEquals(setOf("Dr Vétérinaire Roux", "Dr Martin"), vets.map { it.name }.toSet(), "shared by every animal, apart from the people")
        assertEquals(vets.map { it.name }.toSet(), Directory.cards(snapshot, DirectoryKind.PRACTITIONER, "a2").map { it.name }.toSet())
        assertTrue(vets.all { it.animal })
        assertEquals(listOf("Clinique vétérinaire des Lilas"), Directory.cards(snapshot, DirectoryKind.ORGANIZATION, "a2").map { it.name })
        assertTrue(Directory.cards(snapshot, DirectoryKind.ORGANIZATION, "p1").isEmpty())
        assertFalse("Dr Vétérinaire Roux" in Directory.practitionerNames(snapshot, "p2"))
        assertTrue("Dr Vétérinaire Roux" in Directory.practitionerNames(snapshot, "a2"))
        val rexVisit = snapshot.entries.first { it.profileId == "a1" && it.practitioner == "Dr Martin" }
        assertTrue(Directory.practitionerOf(snapshot, rexVisit)!!.animal, "an animal's record opens the animals' card")
    }

    @Test fun animalsHaveTheirOwnMedications() {
        assertEquals(listOf("Milbemax"), Directory.medicationNames(snapshot, "a1"))
        assertEquals(listOf("Doliprane"), Directory.medicationNames(snapshot, "p1"))
        assertTrue(Directory.medicationNames(snapshot, "a2").isEmpty())
    }

    @Test fun aCardSavedFromAnAnimalJoinsTheAnimalsSide() {
        // The same name may be a card on each side.
        var s = Directory.save(snapshot, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Martin", profileId = "a2", phone = "0102030405"))
        s = Directory.save(s, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Martin", profileId = "p1", specialty = "Généraliste"))
        val vet = s.directory.single { it.phone.isNotEmpty() }; val doctor = s.directory.single { it.specialty.isNotEmpty() }
        assertTrue(vet.animal); assertFalse(doctor.animal); assertEquals("", vet.profileId)
        assertEquals(vet.id, Directory.cards(s, DirectoryKind.PRACTITIONER, "a1").single { it.name == "Dr Martin" }.item?.id)
        assertEquals(doctor.id, Directory.cards(s, DirectoryKind.PRACTITIONER, "p2").single().item?.id)
        // Editing keeps the side; a second card of the same name on one side is refused.
        s = Directory.save(s, vet.copy(email = "vet@example.org"))
        assertTrue(s.directory.single { it.id == vet.id }.animal)
        assertFailsWith<IllegalArgumentException> { Directory.save(s, DirectoryItem(kind = DirectoryKind.ORGANIZATION, name = "Docteur Martin", profileId = "a1")) }
        // A card only written in an animal's record, completed later, stays on the animals' side.
        val roux = Directory.cards(s, DirectoryKind.PRACTITIONER, "a1").single { it.name == "Dr Vétérinaire Roux" }
        s = Directory.save(s, DirectoryItem(kind = roux.kind, name = roux.name, profileId = roux.profileId, animal = roux.animal, phone = "0600000000"))
        assertTrue(s.directory.single { it.name == "Dr Vétérinaire Roux" }.animal)
    }

    @Test fun healthConnectIsNeverAnAnimals() {
        assertFailsWith<IllegalArgumentException> { snapshot.copy(sync = SyncConfig(profileId = "a1")).validate() }
        snapshot.copy(sync = SyncConfig(profileId = "p1")).validate()
    }

    @Test fun anAnimalIsExportedAndImportedAsOne() {
        val bundle = Fhir.export(snapshot, Selection("a1"))
        val patient = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "Patient" }
        assertTrue(patient.toString().contains(Fhir.ANIMAL)); assertTrue(patient.toString().contains("Chien"))
        val types = bundle.array("entry").map { it.jsonObject.obj("resource") }
        assertFalse(types.any { it.text("resourceType") == "Practitioner" && it.toString().contains("0102") })
        val context = FhirContext.forR4()
        val result = context.newValidator().registerValidatorModule(FhirInstanceValidator(context)).validateWithResult(bundle.toString())
        assertTrue(result.isSuccessful, result.messages.joinToString("\n") { "${it.severity}: ${it.locationString} ${it.message}" })
        val preview = Fhir.preview(bundle.toString())
        val imported = preview.patients.single()
        assertTrue(imported.animal); assertEquals("Chien", imported.species)
        val human = Fhir.preview(Fhir.export(snapshot, Selection("p1")).toString()).patients.single()
        assertFalse(human.animal)
    }

    @Test fun aProfileThatChangesKindTakesItsOwnCardsAlong() {
        var s = Directory.save(snapshot, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Martin", profileId = "p1", phone = "0102030405"))
        val lou = Profile("p3", "Lou chat")
        s = s.copy(profiles = s.profiles + lou, entries = s.entries + record("p3", "Dr Garnier")).validate()
        s = Directory.save(s, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Garnier", profileId = "p3", phone = "0600000000"))
        s = s.copy(sync = SyncConfig(profileId = "p3")).validate()
        s = s.putProfile(lou.copy(kind = ProfileKind.ANIMAL))
        assertEquals("", s.sync.profileId, "an animal is unlinked from Health Connect")
        assertTrue(s.directory.single { it.name == "Dr Garnier" }.animal, "a card only this profile uses moves with it")
        assertFalse(s.directory.single { it.name == "Dr Martin" }.animal, "a card other people use stays")
        assertEquals("0600000000", Directory.cards(s, DirectoryKind.PRACTITIONER, "p3").single { it.name == "Dr Garnier" }.item?.phone)
    }

    @Test fun theAnimalsCardsGoWithTheLastAnimal() {
        var s = Directory.save(snapshot, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Vétérinaire Roux", profileId = "a1", phone = "0102030405"))
        s = s.deleteProfile("a1")
        assertTrue(s.directory.any { it.animal }, "Mina still has her veterinarian")
        s = s.deleteProfile("a2")
        assertTrue(s.directory.none { it.animal })
    }
}
