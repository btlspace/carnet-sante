package fr.carnetsante.core

/**
 * The vCard (version 3.0, RFC 2426) of a practitioner or a facility, to share it or add it to the phone's contacts. It
 * holds the coordinates only (name, specialty, facility, phone, e-mail, address, website), never the notes nor the
 * records that name the card.
 */
object ContactCard {
    /** The vCard text, lines ended by CRLF and folded at 75 bytes. Null for a medication. */
    fun of(item: DirectoryItem): String? {
        if (item.kind == DirectoryKind.MEDICATION) return null
        val practitioner = item.kind == DirectoryKind.PRACTITIONER
        val lines = buildList {
            add("BEGIN:VCARD"); add("VERSION:3.0")
            add("FN:" + escape(item.name))
            // A practitioner's name is kept whole as the family name: « Dr Claire Martin » cannot be split reliably.
            add("N:" + if (practitioner) "${escape(item.name)};;;;" else ";;;;")
            val organization = if (practitioner) item.organization else item.name
            if (organization.isNotBlank()) add("ORG:" + escape(organization))
            if (!practitioner) add("X-ABShowAs:COMPANY")
            val title = if (practitioner) item.specialty else item.organizationType
            if (title.isNotBlank()) add("TITLE:" + escape(title))
            if (item.phone.isNotBlank()) add("TEL;TYPE=WORK,VOICE:" + escape(item.phone))
            if (item.email.isNotBlank()) add("EMAIL;TYPE=INTERNET,WORK:" + escape(item.email))
            if (item.address.isNotBlank()) add("ADR;TYPE=WORK:;;" + escape(item.address.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")) + ";;;;")
            // A URI value, not text (RFC 2426, 3.6.8): written as is, its ; and , kept. Validated without spaces nor line breaks.
            if (item.website.isNotBlank()) add("URL:" + item.website.trim())
            add("END:VCARD")
        }
        return lines.joinToString("") { fold(it) + "\r\n" }
    }

    /** A file name for the card: « Dr Claire Martin.vcf », without the characters file systems refuse. */
    fun fileName(item: DirectoryItem): String =
        item.name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().take(60).ifBlank { "contact" } + ".vcf"

    /** Backslash, comma, semicolon and line breaks escaped as RFC 2426 asks. */
    fun escape(value: String): String = value.trim().replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;")
        .replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\\n")

    /** Folds a line longer than 75 bytes (UTF-8): each following part starts with a space, a character is never cut. */
    fun fold(line: String): String {
        val out = StringBuilder(); var bytes = 0; var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i); val chars = Character.charCount(cp)
            val size = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            // The first line holds 75 bytes; a continuation line starts with a space, so 74 more.
            if (bytes + size > 75) { out.append("\r\n "); bytes = 1 }
            out.appendCodePoint(cp); bytes += size; i += chars
        }
        return out.toString()
    }
}
