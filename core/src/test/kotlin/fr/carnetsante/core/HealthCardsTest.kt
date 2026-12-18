package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class HealthCardsTest {
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val pub = keys.public as ECPublicKey
    private fun sign(bytes: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run { initSign(keys.private); update(bytes); sign() }

    private val raw = """{"resourceType":"Bundle","type":"collection","entry":[
      {"resource":{"resourceType":"Patient","id":"p","name":[{"text":"Camille Exemple"}],"birthDate":"1987-04-12"}},
      {"resource":{"resourceType":"AllergyIntolerance","id":"a1","patient":{"reference":"Patient/p"},"code":{"text":"Pénicilline"},"note":[{"text":"privé"}],
        "extension":[{"url":"https://carnet.invalid/fhir/StructureDefinition/reminder","valueCode":"on"}]}},
      {"resource":{"resourceType":"Immunization","id":"v1","status":"completed","patient":{"reference":"Patient/p"},"occurrenceDateTime":"2024-10-02",
        "vaccineCode":{"coding":[{"system":"http://hl7.org/fhir/sid/cvx","code":"208","display":"COVID-19"}],"text":"Covid-19"},
        "performer":[{"actor":{"reference":"Practitioner/x"}}]}},
      {"resource":{"resourceType":"MedicationStatement","id":"m1","status":"active","subject":{"reference":"Patient/p"},"medicationCodeableConcept":{"text":"Levothyrox 75 µg"},
        "context":{"reference":"Encounter/e"},"dosage":[{"text":"1 le matin"}]}}
    ]}"""
    private val state = Fhir.apply(Snapshot(profiles = listOf(Profile("me", "Camille Exemple", "1987-04-12"))), Fhir.preview(raw), mapOf("Patient/p" to "me"))
    private val profile = state.profiles.single()

    @Test fun bundleIsMinifiedForTheQr() {
        val bundle = HealthCards.bundle(profile, state.entries)
        val text = bundle.toString()
        val entries = bundle.array("entry").map { it.jsonObject }
        assertEquals(listOf("resource:0", "resource:1", "resource:2", "resource:3"), entries.map { it.text("fullUrl") })
        assertFalse("\"id\"" in text, text); assertFalse("carnet.invalid" in text, text); assertFalse("privé" in text, text)
        assertFalse("Practitioner" in text || "Encounter" in text, text)
        // Free text stays when it is the only content; a concept coded with a readable display loses its text, keeps the display.
        assertTrue("Pénicilline" in text && "Levothyrox 75 µg" in text && "1 le matin" in text)
        assertFalse("Covid-19" in text, text); assertTrue("COVID-19" in text, text)
        assertTrue(entries.drop(1).all { r -> Fhir.references(r.obj("resource")).all { it == "resource:0" } })
    }

    @Test fun signedCardRoundTripsThroughTheQrText() {
        val jws = HealthCards.jws(HealthCards.bundle(profile, state.entries), pub, 1_796_600_000, ::sign)
        // The signature is a valid ES256 JWS signature.
        val (h, p, s) = jws.split('.')
        val der = joseToDer(Base64.getUrlDecoder().decode(s))
        assertTrue(Signature.getInstance("SHA256withECDSA").run { initVerify(pub); update("$h.$p".toByteArray()); verify(der) })
        val header = json.parseToJsonElement(String(Base64.getUrlDecoder().decode(h))).jsonObject
        assertEquals("ES256", header.text("alg")); assertEquals("DEF", header.text("zip")); assertEquals(HealthCards.kid(pub), header.text("kid"))
        val qr = HealthCards.qrText(jws)
        assertTrue(qr.startsWith("shc:/") && qr.drop(5).all { it.isDigit() })
        val scanned = HealthCards.read(qr)
        assertEquals(HealthCards.ISSUER, scanned.card?.issuer); assertEquals(1_796_600_000, scanned.card?.issuedAt)
        // Imported into another phone's carnet, then again: same records, no duplicates.
        val preview = Fhir.preview(scanned.bundle)
        assertEquals("Camille Exemple", preview.patients.single().name)
        val other = Snapshot(profiles = listOf(Profile("x", "Camille")))
        val once = Fhir.apply(other, preview, mapOf(preview.patients.single().key to "x"))
        assertEquals(setOf(Category.ALLERGY, Category.VACCINE, Category.TREATMENT), once.entries.map { it.category }.toSet())
        assertEquals(once.entries, Fhir.apply(once, Fhir.preview(HealthCards.read(qr).bundle), mapOf(preview.patients.single().key to "x")).entries)
    }

    @Test fun twoDifferentCardsAddUpInOneProfile() {
        fun card(c: Category) = HealthCards.qrText(HealthCards.jws(HealthCards.bundle(profile, state.entries.filter { it.category == c }), pub, 0, ::sign))
        var other = Snapshot(profiles = listOf(Profile("x", "Camille")))
        listOf(Category.ALLERGY, Category.TREATMENT, Category.ALLERGY).forEach { c ->
            val preview = Fhir.preview(HealthCards.read(card(c)).bundle)
            other = Fhir.apply(other, preview, mapOf(preview.patients.single().key to "x"))
        }
        // Both resource:1 in their cards, yet two records; the allergy scanned again is recognised.
        assertEquals(listOf(Category.ALLERGY, Category.TREATMENT), other.entries.map { it.category }.sortedBy { it.name })
    }

    @Test fun medicationReferenceKeepsTheMedicationName() {
        val e = Entry(profileId = "me", category = Category.TREATMENT, title = "Ventoline 100 µg", resource = json.parseToJsonElement(
            """{"resourceType":"MedicationStatement","status":"active","subject":{"reference":"Patient/me"},"medicationReference":{"reference":"#med"},
               "contained":[{"resourceType":"Medication","id":"med","code":{"text":"Ventoline 100 µg"}}]}""").jsonObject)
        val bundle = HealthCards.bundle(profile, listOf(e))
        val statement = bundle.array("entry")[1].jsonObject.obj("resource")
        assertEquals("Ventoline 100 µg", statement.obj("medicationCodeableConcept").text("text"))
        Fhir.preview(HealthCards.read(HealthCards.qrText(HealthCards.jws(bundle, pub, 0, ::sign))).bundle)
    }

    @Test fun identicalRecordsAndAnimalsSurviveTheTrip() {
        val pet = Profile("cat", "Filou", kind = ProfileKind.ANIMAL, species = "Chat")
        fun allergy(note: String) = Entry(profileId = "cat", category = Category.ALLERGY, title = "Puces", resource = buildJsonObject {
            put("resourceType", "AllergyIntolerance"); putJsonObject("patient") { put("reference", "Patient/cat") }
            putJsonObject("code") { put("text", "Puces") }; putJsonArray("note") { add(buildJsonObject { put("text", note) }) } })
        val bundle = HealthCards.bundle(pet, listOf(allergy("a"), allergy("b")))
        assertEquals(2, bundle.array("entry").size)
        // The same, built by another app without the deduplication: still imported, once.
        val doubled = JsonObject(bundle + ("entry" to JsonArray(bundle.array("entry") + buildJsonObject {
            put("fullUrl", "resource:2"); put("resource", bundle.array("entry")[1].jsonObject.obj("resource")) })))
        val preview = Fhir.preview(HealthCards.withLastingKeys(doubled).toString())
        assertEquals(1, preview.resources.count { it.resource.text("resourceType") == "AllergyIntolerance" })
        assertTrue(preview.patients.single().animal); assertEquals("Chat", preview.patients.single().species)
    }

    @Test fun entriesWithoutUrlAreNeverMerged() {
        fun res(type: String, id: String, text: String) = buildJsonObject {
            put("resourceType", type); put("id", id); putJsonObject("patient") { put("reference", "resource:0") }
            putJsonObject("code") { put("text", text) } }
        val bundle = buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") {
                add(buildJsonObject { put("fullUrl", "resource:0"); putJsonObject("resource") { put("resourceType", "Patient") } })
                add(buildJsonObject { put("resource", res("AllergyIntolerance", "a1", "Pollen")) })
                add(buildJsonObject { put("resource", res("AllergyIntolerance", "a2", "Arachide")) })
            }
        }
        assertEquals(3, HealthCards.withLastingKeys(bundle).array("entry").size)
    }

    @Test fun fieldOrderDoesNotChangeTheKey() {
        fun bundle(allergy: JsonObject) = buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") {
                add(buildJsonObject { put("fullUrl", "resource:0"); putJsonObject("resource") { put("resourceType", "Patient") } })
                add(buildJsonObject { put("fullUrl", "resource:1"); put("resource", allergy) })
            }
        }
        val a = buildJsonObject { put("resourceType", "AllergyIntolerance"); putJsonObject("patient") { put("reference", "resource:0") }; putJsonObject("code") { put("text", "Pollen") } }
        val b = buildJsonObject { put("resourceType", "AllergyIntolerance"); putJsonObject("code") { put("text", "Pollen") }; putJsonObject("patient") { put("reference", "resource:0") } }
        fun key(x: JsonObject) = HealthCards.withLastingKeys(bundle(x)).array("entry")[1].jsonObject.text("fullUrl")
        assertEquals(key(a), key(b))
    }

    @Test fun patientPositionDoesNotChangeTheKey() {
        fun key(patientUrl: String): String {
            val bundle = buildJsonObject {
                put("resourceType", "Bundle"); put("type", "collection")
                putJsonArray("entry") {
                    add(buildJsonObject { put("fullUrl", if (patientUrl == "resource:0") "resource:1" else "resource:0")
                        putJsonObject("resource") { put("resourceType", "AllergyIntolerance"); putJsonObject("patient") { put("reference", patientUrl) }; putJsonObject("code") { put("text", "Pollen") } } })
                    add(buildJsonObject { put("fullUrl", patientUrl); putJsonObject("resource") { put("resourceType", "Patient") } })
                }
            }
            return HealthCards.withLastingKeys(bundle).array("entry")[0].jsonObject.text("fullUrl")
        }
        assertEquals(key("resource:0"), key("resource:2"))
    }

    @Test fun attachmentUrlsFollowTheNewKeys() {
        val bundle = buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") {
                add(buildJsonObject { put("fullUrl", "resource:0"); putJsonObject("resource") { put("resourceType", "DocumentReference")
                    putJsonArray("content") { add(buildJsonObject { putJsonObject("attachment") { put("url", "resource:1") } }) } } })
                add(buildJsonObject { put("fullUrl", "resource:1"); putJsonObject("resource") { put("resourceType", "Binary"); put("contentType", "application/pdf") } })
            }
        }
        val entries = HealthCards.withLastingKeys(bundle).array("entry")
        val url = entries[0].jsonObject.obj("resource").array("content")[0].jsonObject.obj("attachment").text("url")
        assertEquals(entries[1].jsonObject.text("fullUrl"), url)
    }

    @Test fun twoPatientsWithTheSameDetailsStayApart() {
        val bundle = buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") {
                add(buildJsonObject { put("fullUrl", "resource:0"); putJsonObject("resource") { put("resourceType", "Patient") } })
                add(buildJsonObject { put("fullUrl", "resource:1"); putJsonObject("resource") { put("resourceType", "Patient") } })
                add(buildJsonObject { put("fullUrl", "resource:2"); putJsonObject("resource") { put("resourceType", "AllergyIntolerance"); putJsonObject("patient") { put("reference", "resource:1") }; putJsonObject("code") { put("text", "Pollen") } } })
            }
        }
        val preview = Fhir.preview(HealthCards.withLastingKeys(bundle).toString())
        assertEquals(2, preview.patients.size)
    }

    @Test fun referencedResourcePositionDoesNotChangeTheKey() {
        fun key(medicationFirst: Boolean): String {
            val med = buildJsonObject { put("resourceType", "Medication"); putJsonObject("code") { put("text", "Doliprane") } }
            val (medUrl, stUrl) = if (medicationFirst) "resource:1" to "resource:2" else "resource:2" to "resource:1"
            val st = buildJsonObject { put("resourceType", "MedicationStatement"); putJsonObject("subject") { put("reference", "resource:0") }; putJsonObject("medicationReference") { put("reference", medUrl) } }
            val bundle = buildJsonObject {
                put("resourceType", "Bundle"); put("type", "collection")
                putJsonArray("entry") {
                    add(buildJsonObject { put("fullUrl", "resource:0"); putJsonObject("resource") { put("resourceType", "Patient") } })
                    listOf(medUrl to med, stUrl to st).sortedBy { it.first }.forEach { (u, r) -> add(buildJsonObject { put("fullUrl", u); put("resource", r) }) }
                }
            }
            return HealthCards.withLastingKeys(bundle).array("entry").map { it.jsonObject }.first { it.obj("resource").text("resourceType") == "MedicationStatement" }.text("fullUrl")
        }
        assertEquals(key(true), key(false))
    }

    @Test fun sameUrlTwiceIsRefused() {
        val bundle = buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") {
                add(buildJsonObject { put("fullUrl", "resource:0"); putJsonObject("resource") { put("resourceType", "Patient") } })
                add(buildJsonObject { put("fullUrl", "resource:1"); putJsonObject("resource") { put("resourceType", "AllergyIntolerance"); putJsonObject("code") { put("text", "Pollen") } } })
                add(buildJsonObject { put("fullUrl", "resource:1"); putJsonObject("resource") { put("resourceType", "MedicationStatement"); putJsonObject("medicationCodeableConcept") { put("text", "Doliprane") } } })
            }
        }
        assertFailsWith<IllegalArgumentException> { HealthCards.withLastingKeys(bundle) }
    }

    @Test fun conceptWithoutCodeKeepsItsName() {
        val allergy = Entry(profileId = "me", category = Category.ALLERGY, title = "Pollen", resource = buildJsonObject {
            put("resourceType", "AllergyIntolerance"); putJsonObject("patient") { put("reference", "Patient/me") }
            putJsonObject("code") { put("text", "Pollen de bouleau"); putJsonArray("coding") { add(buildJsonObject { put("system", "http://snomed.info/sct"); put("display", "Bouleau") }) } } })
        val code = HealthCards.bundle(profile, listOf(allergy)).array("entry")[1].jsonObject.obj("resource").obj("code")
        assertEquals("Pollen de bouleau", code.text("text"))
        assertEquals("Bouleau", code.array("coding")[0].jsonObject.text("display"))
    }

    @Test fun cycleDoesNotDependOnOrder() {
        fun keys(conditionFirst: Boolean): Set<String> {
            val (c, o) = if (conditionFirst) "resource:1" to "resource:2" else "resource:2" to "resource:1"
            val condition = buildJsonObject { put("resourceType", "Condition"); putJsonObject("code") { put("text", "Asthme") }
                putJsonArray("evidence") { add(buildJsonObject { putJsonArray("detail") { add(buildJsonObject { put("reference", o) }) } }) } }
            val observation = buildJsonObject { put("resourceType", "Observation"); putJsonObject("code") { put("text", "DEP") }
                putJsonArray("focus") { add(buildJsonObject { put("reference", c) }) } }
            val bundle = buildJsonObject {
                put("resourceType", "Bundle"); put("type", "collection")
                putJsonArray("entry") {
                    add(buildJsonObject { put("fullUrl", "resource:0"); putJsonObject("resource") { put("resourceType", "Patient") } })
                    listOf(c to condition, o to observation).sortedBy { it.first }.forEach { (u, r) -> add(buildJsonObject { put("fullUrl", u); put("resource", r) }) }
                }
            }
            return HealthCards.withLastingKeys(bundle).array("entry").map { it.jsonObject.text("fullUrl") }.toSet()
        }
        assertEquals(keys(true), keys(false))
    }

    @Test fun codedNamesSurviveTheTrip() {
        val preview = Fhir.preview(HealthCards.read(HealthCards.qrText(HealthCards.jws(HealthCards.bundle(profile, state.entries), pub, 0, ::sign))).bundle)
        assertTrue(preview.resources.any { Fhir.title(it.resource).contains("COVID", ignoreCase = true) }, preview.resources.map { Fhir.title(it.resource) }.toString())
    }

    @Test fun differencesDownTheReferencesKeepRecordsApart() {
        val bundle = buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") {
                add(buildJsonObject { put("fullUrl", "resource:0"); putJsonObject("resource") { put("resourceType", "Patient") } })
                listOf("A" to 1, "B" to 2).forEach { (name, i) ->
                    add(buildJsonObject { put("fullUrl", "resource:${10 + i}"); putJsonObject("resource") { put("resourceType", "Substance"); putJsonObject("code") { put("text", name) } } })
                    add(buildJsonObject { put("fullUrl", "resource:${20 + i}"); putJsonObject("resource") { put("resourceType", "Medication")
                        putJsonArray("ingredient") { add(buildJsonObject { putJsonObject("itemReference") { put("reference", "resource:${10 + i}") } }) } } })
                    add(buildJsonObject { put("fullUrl", "resource:${30 + i}"); putJsonObject("resource") { put("resourceType", "MedicationStatement")
                        putJsonObject("subject") { put("reference", "resource:0") }; putJsonObject("medicationReference") { put("reference", "resource:${20 + i}") } } })
                }
            }
        }
        val entries = HealthCards.withLastingKeys(bundle).array("entry").map { it.jsonObject }
        assertEquals(2, entries.count { it.obj("resource").text("resourceType") == "MedicationStatement" })
    }

    @Test fun aRecordKeepsItsKeyWhateverElseIsInTheCard() {
        val allergy = buildJsonObject { put("resourceType", "AllergyIntolerance"); putJsonObject("patient") { put("reference", "resource:0") }; putJsonObject("code") { put("text", "Pollen") } }
        fun key(withChain: Boolean): String {
            val bundle = buildJsonObject {
                put("resourceType", "Bundle"); put("type", "collection")
                putJsonArray("entry") {
                    add(buildJsonObject { put("fullUrl", "resource:0"); putJsonObject("resource") { put("resourceType", "Patient") } })
                    add(buildJsonObject { put("fullUrl", "resource:1"); put("resource", allergy) })
                    if (withChain) {
                        add(buildJsonObject { put("fullUrl", "resource:2"); putJsonObject("resource") { put("resourceType", "Substance"); putJsonObject("code") { put("text", "A") } } })
                        add(buildJsonObject { put("fullUrl", "resource:3"); putJsonObject("resource") { put("resourceType", "Medication")
                            putJsonArray("ingredient") { add(buildJsonObject { putJsonObject("itemReference") { put("reference", "resource:2") } }) } } })
                        add(buildJsonObject { put("fullUrl", "resource:4"); putJsonObject("resource") { put("resourceType", "MedicationStatement")
                            putJsonObject("subject") { put("reference", "resource:0") }; putJsonObject("medicationReference") { put("reference", "resource:3") } } })
                    }
                }
            }
            return HealthCards.withLastingKeys(bundle).array("entry")[1].jsonObject.text("fullUrl")
        }
        assertEquals(key(false), key(true))
    }

    @Test fun referencedMedicationKeepsItsName() {
        fun statement(med: JsonObjectBuilder.() -> Unit) = Entry(profileId = "me", category = Category.TREATMENT, title = "MedicationStatement", resource = buildJsonObject {
            put("resourceType", "MedicationStatement"); put("status", "active"); putJsonObject("subject") { put("reference", "Patient/me") }; med() })
        val byDisplay = statement { putJsonObject("medicationReference") { put("reference", "Medication/x"); put("display", "Amoxicilline") } }
        val byContained = statement {
            putJsonArray("contained") { add(buildJsonObject { put("resourceType", "Medication"); put("id", "m"); putJsonObject("code") { put("text", "Ventoline") } }) }
            putJsonObject("medicationReference") { put("reference", "#m") } }
        val text = HealthCards.bundle(profile, listOf(byDisplay, byContained)).toString()
        assertTrue("Amoxicilline" in text && "Ventoline" in text, text)
        assertFalse("\"text\":\"MedicationStatement\"" in text, text)
    }

    @Test fun pdfFiledInARubricStaysOut() {
        val pdf = Entry(profileId = "me", category = Category.VACCINE, title = "Carnet de vaccination.pdf", resource = buildJsonObject {
            put("resourceType", "DocumentReference"); put("status", "current"); putJsonObject("subject") { put("reference", "Patient/me") } })
        val bundle = HealthCards.bundle(profile, state.entries + pdf)
        assertEquals(state.entries.size + 1, bundle.array("entry").size)
        Fhir.preview(HealthCards.read(HealthCards.qrText(HealthCards.jws(bundle, pub, 0, ::sign))).bundle)
    }

    @Test fun scannedRecordsGoBackOutAndInWithoutDuplicates() {
        fun scanInto(target: Snapshot, p: Profile, entries: List<Entry>, to: String): Snapshot {
            val preview = Fhir.preview(HealthCards.read(HealthCards.qrText(HealthCards.jws(HealthCards.bundle(p, entries), pub, 0, ::sign))).bundle)
            return Fhir.apply(target, preview, mapOf(preview.patients.single().key to to))
        }
        val second = scanInto(Snapshot(profiles = listOf(Profile("x", "Camille"))), profile, state.entries, "x")
        // Re-exported from the second phone: each record still points to the patient.
        val again = HealthCards.bundle(second.profiles.single(), second.entries)
        again.array("entry").drop(1).forEach { e -> assertEquals(listOf("resource:0"), Fhir.references(e.jsonObject.obj("resource"))) }
        // The first phone, its name corrected, sends a new summary: nothing conflicts, nothing doubles.
        val renamed = scanInto(second, profile.copy(name = "Camille Exemple-Martin"), state.entries, "x")
        assertEquals(second.entries.size, renamed.entries.size)
    }

    @Test fun nestedNotesStayOut() {
        val e = Entry(profileId = "me", category = Category.ALLERGY, title = "Latex", resource = json.parseToJsonElement(
            """{"resourceType":"AllergyIntolerance","patient":{"reference":"Patient/me"},"code":{"text":"Latex"},"reaction":[{"manifestation":[{"text":"Urticaire"}],"note":[{"text":"secret"}]}]}""").jsonObject)
        val text = HealthCards.bundle(profile, listOf(e)).toString()
        assertTrue("Urticaire" in text); assertFalse("secret" in text, text)
    }

    @Test fun absurdIssueDateIsDropped() {
        val b64 = Base64.getUrlEncoder().withoutPadding()
        val payload = """{"iss":"https://x.example","nbf":1e30,"vc":{"type":["${HealthCards.CARD_TYPE}"],"credentialSubject":{"fhirBundle":{"resourceType":"Bundle","type":"collection","entry":[]}}}}"""
        val jws = b64.encodeToString("""{"alg":"ES256"}""".toByteArray()) + "." + b64.encodeToString(payload.toByteArray()) + ".c2ln"
        assertEquals(0L, HealthCards.card(jws).card?.issuedAt)
    }

    @Test fun tooManyEntriesAreRefused() {
        val many = (1..200).map { n -> Entry(profileId = "me", category = Category.CONDITION, title = "Antécédent $n",
            resource = buildJsonObject { put("resourceType", "Condition"); putJsonObject("subject") { put("reference", "Patient/me") }; putJsonObject("code") { put("text", "Antécédent numéro $n ${newId()}") } }) }
        val jws = HealthCards.jws(HealthCards.bundle(profile, many), pub, 0, ::sign)
        assertFailsWith<HealthCards.TooLarge> { HealthCards.qrText(jws) }
    }

    @Test fun otherQrCodesAreExplained() {
        assertTrue("Internet" in assertFailsWith<IllegalArgumentException> { HealthCards.read("https://viewer.example/#shlink:/eyJ1cmwiOiJ4In0") }.message!!)
        assertTrue("UE" in assertFailsWith<IllegalArgumentException> { HealthCards.read("HC1:NCFOXN") }.message!!)
        assertTrue("plusieurs" in assertFailsWith<IllegalArgumentException> { HealthCards.read("shc:/1/2/5676") }.message!!)
        assertFailsWith<IllegalArgumentException> { HealthCards.read("shc:/567") }
        assertFailsWith<IllegalArgumentException> { HealthCards.read("bonjour") }
        assertNull(HealthCards.read("""{"resourceType":"Immunization","status":"completed"}""").card)
    }

    @Test fun deflateBombIsStopped() {
        val zeros = java.io.ByteArrayOutputStream().also { out -> java.util.zip.DeflaterOutputStream(out, java.util.zip.Deflater(9, true)).use { it.write(ByteArray(8 * 1024 * 1024)) } }.toByteArray()
        val b64 = Base64.getUrlEncoder().withoutPadding()
        val jws = b64.encodeToString("""{"zip":"DEF","alg":"ES256"}""".toByteArray()) + "." + b64.encodeToString(zeros) + ".c2ln"
        assertFailsWith<IllegalArgumentException> { HealthCards.card(jws) }
    }

    @Test fun derSignatureBecomesRawRS() {
        repeat(20) { assertEquals(64, HealthCards.derToJose(sign(byteArrayOf(it.toByte()))).size) }
    }

    private fun joseToDer(raw: ByteArray): ByteArray {
        fun int(b: ByteArray): ByteArray { val v = java.math.BigInteger(1, b).toByteArray(); return byteArrayOf(2, v.size.toByte()) + v }
        val body = int(raw.copyOfRange(0, 32)) + int(raw.copyOfRange(32, 64))
        return byteArrayOf(0x30, body.size.toByte()) + body
    }
    @Test fun aDeeplyNestedQrCodeIsRefusedWithAMessage() {
        val deep = "{\"resourceType\":\"Bundle\",\"entry\":" + "[".repeat(100_000) + "]".repeat(100_000) + "}"
        assertTrue("mal formé" in assertFailsWith<IllegalArgumentException> { HealthCards.read(deep) }.message!!)
        // Inside a signed card too.
        var nested: kotlinx.serialization.json.JsonElement = kotlinx.serialization.json.JsonPrimitive(1)
        repeat(100) { nested = kotlinx.serialization.json.JsonArray(listOf(nested)) }
        val bundle = kotlinx.serialization.json.buildJsonObject { put("resourceType", kotlinx.serialization.json.JsonPrimitive("Bundle")); put("entry", nested) }
        assertTrue("mal formé" in assertFailsWith<IllegalArgumentException> { HealthCards.read(HealthCards.qrText(HealthCards.jws(bundle, pub, 0, ::sign))) }.message!!)
        // Brackets inside strings do not count; a real card is far from the limit.
        assertEquals(2, HealthCards.depth("""{"a":["[[[{{{"]}"""))
    }
}
