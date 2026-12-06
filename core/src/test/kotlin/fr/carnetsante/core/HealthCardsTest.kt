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
        assertFalse("\"display\"" in text, text)
        // Free text stays when it is the only content; a coded concept loses its text.
        assertTrue("Pénicilline" in text && "Levothyrox 75 µg" in text && "1 le matin" in text)
        assertFalse("Covid-19" in text, text)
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
}
