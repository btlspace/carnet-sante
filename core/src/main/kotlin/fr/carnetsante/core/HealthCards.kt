package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/** What a scanned SMART Health Card says about itself. Its signature is never checked: the app has no network to fetch the issuer's keys. */
data class HealthCardInfo(val issuer: String, val issuedAt: Long, val types: List<String>)

/** A scanned QR code ready for the import preview: [card] is null for plain FHIR JSON. [bundle] goes to [Fhir.preview]. */
data class ScannedQr(val card: HealthCardInfo?, val bundle: String)

/**
 * SMART Health Cards (HL7 « SMART Health Cards and Links » IG), offline.
 *
 * Export: a summary [Bundle] (`collection`) minified for a QR code, as a JWS signed ES256 by a key of the phone, payload
 * deflated, written `shc:/` + two digits per character (code − 45). The issuer is [ISSUER]: the IG wants an https URL
 * whose `/.well-known/jwks.json` lists the key, which a phone without network cannot serve, so readers show the card as
 * coming from an unknown issuer. One deliberate gap with the IG's minification: `CodeableConcept.text` is kept when the
 * concept has no coding, since most of a personal carnet is free text (« Pénicilline ») that would otherwise vanish.
 *
 * Import: `shc:/` (one QR; chunked cards, deprecated by the IG, are refused), or plain FHIR JSON. SMART Health Links
 * (`shlink:/`) need a server and are refused with an explanation.
 */
object HealthCards {
    const val ISSUER = "https://carnet.invalid"
    const val CARD_TYPE = "https://smarthealth.cards#health-card"
    /** Longest JWS put in one QR code: about version 33 at level L, still read from a phone screen. */
    const val MAX_JWS = 2500
    /** Largest inflated payload accepted on import (a deflate bomb stops here). */
    private const val MAX_PAYLOAD = 2 * 1024 * 1024
    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private val unb64 = Base64.getUrlDecoder()

    class TooLarge(val length: Int) : IllegalArgumentException("Trop d'éléments pour un QR code : décochez une rubrique.")

    // ---- Export ----

    /**
     * The minified bundle of [profile] and [entries] (their order kept): Patient first (`resource:0`), then one resource
     * per entry, references to anything but the patient removed.
     */
    fun bundle(profile: Profile, entries: List<Entry>): JsonObject {
        val patient = buildJsonObject {
            put("resourceType", "Patient")
            putJsonArray("name") { add(buildJsonObject { put("text", profile.name) }) }
            if (profile.birthDate.isNotEmpty()) put("birthDate", profile.birthDate)
            if (profile.gender != "unknown") put("gender", profile.gender)
            // An animal stays one on import (FHIR R4 patient-animal, species required), as in the FHIR export.
            if (profile.animal) putJsonArray("extension") { add(buildJsonObject {
                put("url", Fhir.ANIMAL)
                putJsonArray("extension") { add(buildJsonObject { put("url", "species"); putJsonObject("valueCodeableConcept") { put("text", profile.species.ifBlank { "Animal" }) } }) }
            }) }
        }
        // Two records that become identical once minified (same allergy entered twice) are written once.
        val resources = (listOf(patient) + entries.filter(::fits).map { e -> withPatient(minify(withMedicationConcept(e)) as JsonObject) }).distinct()
        return buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") { resources.forEachIndexed { i, r -> add(buildJsonObject { put("fullUrl", "resource:$i"); put("resource", r) }) } }
        }
    }

    /**
     * The record's patient field points to `resource:0`, whatever the stored reference was (`Patient/…`, or the
     * `urn:uuid:` of a record that came from another QR code), as the FHIR export does.
     */
    private fun withPatient(r: JsonObject): JsonObject {
        val field = if (r.text("resourceType") in setOf("AllergyIntolerance", "Immunization", "FamilyMemberHistory")) "patient" else "subject"
        return JsonObject(r + (field to buildJsonObject { put("reference", "resource:0") }))
    }

    /**
     * A medication named through `medicationReference` (to a Medication, contained or not) would lose its name once
     * references are removed, and a MedicationStatement without medication is refused on import: the reference becomes
     * a `medicationCodeableConcept` holding the medication's name.
     */
    private fun withMedicationConcept(e: Entry): JsonObject {
        val r = e.resource
        if ("medicationReference" !in r || "medicationCodeableConcept" in r) return r
        val ref = r.obj("medicationReference")
        // The medication itself first: the reference's display, then a contained Medication; the record's title only when
        // it is a real name (an imported record without one is titled by its resource type).
        val contained = ref.text("reference").takeIf { it.startsWith("#") }?.let { id ->
            r.array("contained").mapNotNull { it as? JsonObject }.find { it.text("id") == id.drop(1) }
        }?.obj("code")?.let { c -> c.text("text").ifBlank { c.array("coding").mapNotNull { (it as? JsonObject)?.text("display") }.firstOrNull { it.isNotBlank() }.orEmpty() } }.orEmpty()
        val name = ref.text("display").ifBlank { contained }.ifBlank { e.title.takeIf { it != r.text("resourceType") }.orEmpty() }.ifBlank { "Médicament" }
        return JsonObject(r - "medicationReference" + ("medicationCodeableConcept" to buildJsonObject { put("text", name) }))
    }

    /** Whether [e] can go in a card: a clinical record, not a PDF filed in the rubric (a DocumentReference whose file stays in the vault). */
    fun fits(e: Entry): Boolean = e.resource.text("resourceType") !in setOf("DocumentReference", "Binary", "List", "Provenance")

    /** Keys dropped from every resource: identity and narrative (IG), local extensions, links to other records, free notes. */
    private val dropped = setOf("id", "meta", "text", "extension", "modifierExtension", "contained", "identifier", "note",
        "encounter", "context", "basedOn", "partOf", "supportingInformation", "derivedFrom", "reasonReference", "recorder", "asserter",
        "informationSource", "performer", "requester", "evidence", "hasMember", "result", "groupIdentifier")

    private fun minify(element: JsonElement, top: Boolean = true): JsonElement? = when (element) {
        is JsonObject -> {
            if ("reference" in element && element["reference"] is JsonPrimitive) {
                val ref = element.text("reference")
                if (ref.startsWith("Patient/")) buildJsonObject { put("reference", "resource:0") } else null
            } else {
                // The text goes only when a coding carries both a code and a readable display: the import names a record from those.
                val hasCoding = element["coding"] is JsonArray && element.array("coding").any { c -> (c as? JsonObject)?.let { it.text("code").isNotBlank() && it.text("display").isNotBlank() } == true }
                val out = linkedMapOf<String, JsonElement>()
                element.forEach { (k, v) ->
                    if (top && k in dropped) return@forEach
                    if (!top && (k == "extension" || k == "note")) return@forEach   // notes stay private at any depth
                    if (k == "text" && hasCoding) return@forEach                                       // CodeableConcept.text, when coded
                    minify(v, false)?.let { out[k] = it }
                }
                if (out.isEmpty()) null else JsonObject(out)
            }
        }
        is JsonArray -> element.mapNotNull { minify(it, false) }.takeIf { it.isNotEmpty() }?.let(::JsonArray)
        else -> element
    }

    /** The JWS of [bundle]: [sign] returns a DER ECDSA (SHA256withECDSA) signature made with the private key of [publicKey]. */
    fun jws(bundle: JsonObject, publicKey: ECPublicKey, issuedAt: Long, sign: (ByteArray) -> ByteArray): String {
        val header = buildJsonObject { put("zip", "DEF"); put("alg", "ES256"); put("kid", kid(publicKey)) }
        val payload = buildJsonObject {
            put("iss", ISSUER); put("nbf", issuedAt)
            putJsonObject("vc") {
                putJsonArray("type") { add(CARD_TYPE) }
                putJsonObject("credentialSubject") { put("fhirVersion", "4.0.1"); put("fhirBundle", bundle) }
            }
        }
        val input = b64.encodeToString(header.toString().toByteArray()) + "." + b64.encodeToString(deflate(payload.toString().toByteArray()))
        return input + "." + b64.encodeToString(derToJose(sign(input.toByteArray(Charsets.US_ASCII))))
    }

    /** `shc:/` then the numeric form of [jws]; refused past [MAX_JWS]. */
    fun qrText(jws: String): String {
        if (jws.length > MAX_JWS) throw TooLarge(jws.length)
        return "shc:/" + jws.map { c -> (c.code - 45).toString().padStart(2, '0') }.joinToString("")
    }

    /** RFC 7638 thumbprint of an EC P-256 key, as the IG's `kid`. */
    fun kid(key: ECPublicKey): String {
        val jwk = """{"crv":"P-256","kty":"EC","x":"${b64.encodeToString(coordinate(key.w.affineX))}","y":"${b64.encodeToString(coordinate(key.w.affineY))}"}"""
        return b64.encodeToString(MessageDigest.getInstance("SHA-256").digest(jwk.toByteArray()))
    }

    private fun coordinate(n: BigInteger): ByteArray = n.toByteArray().let { b -> when {
        b.size == 32 -> b
        b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
        else -> ByteArray(32 - b.size) + b
    } }

    /** DER `SEQUENCE { INTEGER r, INTEGER s }` to the 64 bytes `r || s` of JWS ES256. */
    internal fun derToJose(der: ByteArray): ByteArray {
        require(der.size >= 8 && der[0] == 0x30.toByte()) { "Signature invalide." }
        var i = if (der[1].toInt() and 0x80 != 0) 2 + (der[1].toInt() and 0x7f) else 2
        fun integer(): ByteArray {
            require(der[i] == 0x02.toByte()) { "Signature invalide." }
            val len = der[i + 1].toInt() and 0xff
            val v = der.copyOfRange(i + 2, i + 2 + len); i += 2 + len
            return coordinate(BigInteger(1, v))
        }
        return integer() + integer()
    }

    private fun deflate(bytes: ByteArray): ByteArray {
        val d = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            d.setInput(bytes); d.finish()
            val out = ByteArrayOutputStream(); val buf = ByteArray(4096)
            while (!d.finished()) out.write(buf, 0, d.deflate(buf))
            return out.toByteArray()
        } finally { d.end() }
    }

    private fun inflate(bytes: ByteArray): ByteArray {
        val inf = Inflater(true)
        try {
            inf.setInput(bytes)
            val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) throw IllegalArgumentException("Contenu du QR code illisible.")
                out.write(buf, 0, n)
                require(out.size() <= MAX_PAYLOAD) { "Contenu du QR code trop volumineux." }
            }
            return out.toByteArray()
        } finally { inf.end() }
    }

    // ---- Import ----

    /** Deepest nesting of objects and arrays read from a QR code: a real card stays under 15; a crafted one would overflow the stack. */
    const val MAX_DEPTH = 64

    /** The deepest nesting of `{` and `[` in the JSON text [json], strings skipped; stops counting once past [limit]. */
    fun depth(json: String, limit: Int = MAX_DEPTH): Int {
        var depth = 0; var deepest = 0; var inString = false; var escaped = false
        for (c in json) {
            if (inString) { if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false; continue }
            when (c) {
                '"' -> inString = true
                '{', '[' -> { depth++; if (depth > deepest) { deepest = depth; if (deepest > limit) return deepest } }
                '}', ']' -> depth--
            }
        }
        return deepest
    }

    private fun shallow(json: String): String { require(depth(json) <= MAX_DEPTH) { "Ce QR code est mal formé : il ne peut pas être lu." }; return json }

    /** Reads the text of a scanned QR code; throws [IllegalArgumentException] with a message for the user. */
    fun read(text: String): ScannedQr {
        val t = text.trim()
        return when {
            t.startsWith("shc:/", ignoreCase = true) -> card(decodeNumeric(t))
            t.contains("shlink:/") -> throw IllegalArgumentException("Ce QR code est un lien SMART Health Link : il faut télécharger les données sur Internet, ce que Carnet santé ne fait pas. Demandez un QR code SMART Health Card ou un fichier FHIR.")
            t.startsWith("HC1:") -> throw IllegalArgumentException("Ce QR code est un certificat COVID numérique de l'UE, qui n'est pas au format FHIR. Il ne peut pas être importé.")
            t.startsWith("{") -> {
                shallow(t)
                val root = runCatching { json.parseToJsonElement(t) as? JsonObject }.getOrNull()
                require(root != null && root.text("resourceType").isNotEmpty()) { "Ce QR code ne contient pas de données FHIR." }
                ScannedQr(null, if (root.text("resourceType") == "Bundle") withLastingKeys(root).toString() else t)
            }
            else -> throw IllegalArgumentException("Ce QR code ne contient pas de données de santé lisibles (SMART Health Card ou FHIR).")
        }
    }

    private fun decodeNumeric(t: String): String {
        val body = t.substring(5)
        require(!body.contains('/')) { "Ce QR code fait partie d'une carte en plusieurs QR codes, une forme abandonnée par le standard. Demandez à l'émetteur une version en un seul QR code." }
        require(body.isNotEmpty() && body.length % 2 == 0 && body.all { it in '0'..'9' }) { "QR code SMART Health Card abîmé." }
        return body.chunked(2).map { (it.toInt() + 45).toChar() }.joinToString("")
    }

    /** The bundle and the claims of a JWS card, its signature unchecked. */
    fun card(jws: String): ScannedQr {
        val parts = jws.split('.')
        require(parts.size == 3) { "QR code SMART Health Card abîmé." }
        val header = runCatching { json.parseToJsonElement(String(unb64.decode(parts[0])).takeIf { depth(it) <= MAX_DEPTH }!!).jsonObject }.getOrNull()
        require(header != null) { "QR code SMART Health Card abîmé." }
        val raw = runCatching { unb64.decode(parts[1]) }.getOrElse { throw IllegalArgumentException("QR code SMART Health Card abîmé.") }
        val payloadBytes = if (header.text("zip") == "DEF") inflate(raw) else raw
        val payloadText = shallow(String(payloadBytes))
        val payload = runCatching { json.parseToJsonElement(payloadText).jsonObject }.getOrElse { throw IllegalArgumentException("Contenu du QR code illisible.") }
        val vc = payload.obj("vc")
        val types = vc.array("type").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        require(CARD_TYPE in types) { "Ce QR code n'est pas une SMART Health Card." }
        val subject = vc.obj("credentialSubject")
        require(subject.text("fhirVersion").let { it.isEmpty() || it.startsWith("4.0") }) { "Seul FHIR R4 est pris en charge." }
        val bundle = subject["fhirBundle"] as? JsonObject
        require(bundle != null && bundle.text("resourceType") == "Bundle") { "La carte ne contient pas de données FHIR." }
        // A date only when it is one: 1970 to 9999 (an absurd nbf would not even make an Instant).
        val nbf = (payload["nbf"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it > 0 && it < LAST_SECOND }?.toLong() ?: 0L
        return ScannedQr(HealthCardInfo(payload.text("iss"), nbf, types), withLastingKeys(bundle).toString())
    }

    private const val LAST_SECOND = 253_402_300_799.0   // 9999-12-31T23:59:59Z

    /**
     * `resource:N` names an entry only inside its card: two cards both have a `resource:1`. The import keeps a record's
     * key to recognise it on the next import, so each such entry gets a key from its content instead (`urn:uuid:` of its
     * SHA-256 over its fields in sorted order, references replaced by the key of their target): the same allergy scanned twice
     * is found again, wherever it sits in the card; two different ones never collide.
     */
    fun withLastingKeys(bundle: JsonObject): JsonObject {
        val entries = bundle.array("entry").mapNotNull { it as? JsonObject }
        if (entries.none { it.text("fullUrl").startsWith("resource:") }) return bundle
        // A single Patient gets a fixed key: a corrected name or birth date must not change the key of every record
        // pointing to it (they would then conflict with the ones imported before).
        val onePatient = entries.count { it.obj("resource").text("resourceType") == "Patient" } == 1
        val named = entries.filter { it.text("fullUrl").startsWith("resource:") }
        require(named.map { it.text("fullUrl") }.toSet().size == named.size) { "Ce QR code est mal formé : deux ressources portent la même adresse." }
        val byUrl = named.associateBy { it.text("fullUrl") }
        fun uuid(basis: String): String = Crypto.sha256(basis.toByteArray()).take(32).let { h ->
            "urn:uuid:${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20, 32)}"
        }
        // Passes, so that neither the order of the entries nor a cycle between them changes a key: first each resource alone
        // (references to the card's resources blanked), then with each such reference replaced by its target's previous key.
        fun basis(url: String, ref: (String) -> String): String {
            val resource = byUrl.getValue(url).obj("resource")
            fun canonical(element: JsonElement): JsonElement = when (element) {
                is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { (k, v) ->
                    val target = (v as? JsonPrimitive)?.contentOrNull
                    k to if ((k == "reference" || k == "url") && target != null && target in byUrl) JsonPrimitive(ref(target)) else canonical(v)
                })
                is JsonArray -> JsonArray(element.map(::canonical))
                else -> element
            }
            // Several patients: each keeps its own key (its URL), two people with the same details are never merged.
            return when {
                resource.text("resourceType") != "Patient" -> canonical(resource).toString()
                onePatient -> "Patient"
                else -> "Patient $url ${canonical(resource)}"
            }
        }
        // Each further pass carries the targets' keys one link further, so that a difference anywhere down the references
        // shows in the key. A resource without references keeps its first key, and the passes stop once no key changes:
        // a record's key depends on its own content and what it points to, never on the rest of the card. Only a cycle
        // keeps changing; the fixed number of passes then still gives the same key from one card to the next.
        var keys = byUrl.keys.associateWith { uuid(basis(it) { "ref" }) }
        for (pass in 1..32) {
            val previous = keys
            keys = byUrl.keys.associateWith { url -> uuid(basis(url) { target -> previous.getValue(target) }) }
            if (keys == previous) break
        }
        fun swap(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> JsonObject(element.mapValues { (k, v) -> if ((k == "reference" || k == "url") && v is JsonPrimitive && v.contentOrNull in keys) JsonPrimitive(keys.getValue(v.content)) else swap(v) })
            is JsonArray -> JsonArray(element.map(::swap))
            else -> element
        }
        // Identical resources get the same key: the first stays, the others (references follow the key) are dropped.
        // An entry without a `resource:` URL keeps its own identity (its index): it is never merged with another.
        return JsonObject(bundle + ("entry" to JsonArray(entries.withIndex().distinctBy { (i, e) -> keys[e.text("fullUrl")] ?: "#$i" }.map { (_, e) ->
            JsonObject(e + ("fullUrl" to JsonPrimitive(keys[e.text("fullUrl")] ?: e.text("fullUrl"))) + ("resource" to swap(e.obj("resource"))))
        })))
    }
}
