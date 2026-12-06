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
        }
        val resources = listOf(patient) + entries.map { minify(it.resource) as JsonObject }
        return buildJsonObject {
            put("resourceType", "Bundle"); put("type", "collection")
            putJsonArray("entry") { resources.forEachIndexed { i, r -> add(buildJsonObject { put("fullUrl", "resource:$i"); put("resource", r) }) } }
        }
    }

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
                val hasCoding = element["coding"] is JsonArray && element.array("coding").isNotEmpty()
                val out = linkedMapOf<String, JsonElement>()
                element.forEach { (k, v) ->
                    if (top && k in dropped) return@forEach
                    if (!top && k == "extension") return@forEach
                    if (k == "display" && !top && element.text("system").isNotEmpty()) return@forEach   // Coding.display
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

    /** Reads the text of a scanned QR code; throws [IllegalArgumentException] with a message for the user. */
    fun read(text: String): ScannedQr {
        val t = text.trim()
        return when {
            t.startsWith("shc:/", ignoreCase = true) -> card(decodeNumeric(t))
            t.contains("shlink:/") -> throw IllegalArgumentException("Ce QR code est un lien SMART Health Link : il faut télécharger les données sur Internet, ce que Carnet santé ne fait pas. Demandez un QR code SMART Health Card ou un fichier FHIR.")
            t.startsWith("HC1:") -> throw IllegalArgumentException("Ce QR code est un certificat COVID numérique de l'UE, qui n'est pas au format FHIR. Il ne peut pas être importé.")
            t.startsWith("{") -> {
                val root = runCatching { json.parseToJsonElement(t) as? JsonObject }.getOrNull()
                require(root != null && root.text("resourceType").isNotEmpty()) { "Ce QR code ne contient pas de données FHIR." }
                ScannedQr(null, t)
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
        val header = runCatching { json.parseToJsonElement(String(unb64.decode(parts[0]))).jsonObject }.getOrNull()
        require(header != null) { "QR code SMART Health Card abîmé." }
        val raw = runCatching { unb64.decode(parts[1]) }.getOrElse { throw IllegalArgumentException("QR code SMART Health Card abîmé.") }
        val payloadBytes = if (header.text("zip") == "DEF") inflate(raw) else raw
        val payload = runCatching { json.parseToJsonElement(String(payloadBytes)).jsonObject }.getOrElse { throw IllegalArgumentException("Contenu du QR code illisible.") }
        val vc = payload.obj("vc")
        val types = vc.array("type").mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        require(CARD_TYPE in types) { "Ce QR code n'est pas une SMART Health Card." }
        val subject = vc.obj("credentialSubject")
        require(subject.text("fhirVersion").let { it.isEmpty() || it.startsWith("4.0") }) { "Seul FHIR R4 est pris en charge." }
        val bundle = subject["fhirBundle"] as? JsonObject
        require(bundle != null && bundle.text("resourceType") == "Bundle") { "La carte ne contient pas de données FHIR." }
        val nbf = (payload["nbf"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong() ?: 0L
        return ScannedQr(HealthCardInfo(payload.text("iss"), nbf, types), bundle.toString())
    }
}
