package fr.carnetsante.core

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.net.URI
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/** The pure part of the WebDAV transport: the address rule, the PROPFIND request and answer, and path encoding. */
object ShareDav {
    private const val DAV = "DAV:"
    private const val UNREADABLE = "Réponse du stockage illisible."
    private const val OUTSIDE = "Le stockage répond avec des adresses hors du dossier du partage : vérifiez l'adresse du serveur " +
        "(sous-dossier, proxy)."
    private val IPV4 = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""")
    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    /** True for an `https://` address, or an `http://` one on the local network (localhost, 10/8, 127/8, 172.16/12, 192.168/16, `*.ts.net`). */
    fun isSecureUrl(url: String): Boolean {
        val uri = try { URI(url) } catch (e: Exception) { return false }
        val host = uri.host?.lowercase() ?: return false
        return when (uri.scheme?.lowercase()) { "https" -> true; "http" -> isLocalHost(host); else -> false }
    }

    private fun isLocalHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".ts.net")) return true
        val p = IPV4.matchEntire(host)?.groupValues?.drop(1)?.map { it.toInt() } ?: return false
        return p.all { it <= 255 } && (p[0] == 10 || p[0] == 127 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168))
    }

    /** The body of a PROPFIND that asks only for the resource type (folder or file). */
    fun propfindBody(): String =
        """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""

    /** [path] with every segment percent-encoded (UTF-8, RFC 3986 unreserved characters kept), the `/` separators kept. */
    fun encodePath(path: String): String = buildString {
        for (b in path.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xff).toChar()
            if (c == '/' || c in UNRESERVED) append(c) else append('%').append("%02X".format(b.toInt() and 0xff))
        }
    }

    /**
     * The immediate children of the folder [prefix] (relative to the space root, `""` or ending with `/`) in a PROPFIND depth 1
     * [multistatus], as paths relative to the space root in the form [ShareEngine] reads (`paquets/0123456789abcdef/`,
     * `appareils/0123456789abcdef`): a folder ends with `/`, the listed folder itself is left out, and so are hrefs outside
     * [rootPath] (the space root, as a URL or an absolute path, percent-encoded or not), deeper paths and resources whose response
     * status is not 2xx. Unreadable XML, a DOCTYPE or a root other than `DAV:multistatus` throws
     * `IllegalArgumentException("Réponse du stockage illisible.")`.
     *
     * When no href at all lies under [rootPath], the server names its paths differently from the address the phone uses (a
     * reverse proxy that adds or removes a sub-path). The listed folder is then looked for by path suffix (see [shiftedRoot]) and
     * the space root moved to match; failing that, [IllegalArgumentException] with a French message is thrown: an empty listing
     * would read as a successful sync with nobody.
     */
    fun children(multistatus: ByteArray, rootPath: String, prefix: String): List<String> {
        val base = try { uri(rootPath) } catch (e: Exception) { throw IllegalArgumentException(UNREADABLE) }
        val given = (base.path ?: "").let { if (it.endsWith('/')) it else "$it/" }
        val doc = parse(multistatus)
        val top = doc.documentElement
        if (top.namespaceURI != DAV || top.localName != "multistatus") throw IllegalArgumentException(UNREADABLE)
        val responses = elements(top, "response").mapNotNull { response ->
            val href = elements(response, "href").firstOrNull()?.textContent?.trim().orEmpty()
            if (href.isEmpty()) return@mapNotNull null
            val path = try { base.resolve(uri(href)).path } catch (e: Exception) { null } ?: return@mapNotNull null
            response to path
        }
        val paths = responses.map { it.second }
        val root = if (paths.isEmpty() || paths.any { it.startsWith(given) || "$it/" == given }) given
            else shiftedRoot(paths, given, prefix) ?: throw IllegalArgumentException(OUTSIDE)
        val out = sortedSetOf<String>()
        for ((response, path) in responses) {
            val status = elements(response, "status").firstOrNull()?.textContent
            if (status != null && !ok(status)) continue
            val folder = path.endsWith('/') || elements(response, "propstat").any { ps ->
                ok(elements(ps, "status").firstOrNull()?.textContent ?: "HTTP/1.1 200 OK") &&
                    elements(ps, "prop").flatMap { elements(it, "resourcetype") }.any { elements(it, "collection").isNotEmpty() }
            }
            val relative = when {
                path.startsWith(root) -> path.removePrefix(root)
                "$path/" == root -> ""
                else -> continue
            }.trimEnd('/')
            if (relative.isEmpty() || "$relative/" == prefix || !relative.startsWith(prefix)) continue
            val name = relative.removePrefix(prefix)
            if (name.isEmpty() || '/' in name || name == "." || name == "..") continue
            out += prefix + name + if (folder) "/" else ""
        }
        return out.toList()
    }

    /**
     * The space root as the server names it, when its hrefs and [root] (the phone's) differ by a leading sub-path: the href of the
     * listed folder ([root] + [prefix]) is found as a path suffix of the phone's path, or the phone's path as a suffix of it, and
     * the shorter of the two must still hold the space folder's own name (a random id, or a public link token) and [prefix]. Null
     * when no href, or more than one way, fits.
     */
    private fun shiftedRoot(paths: List<String>, root: String, prefix: String): String? {
        val space = root.trimEnd('/').substringAfterLast('/')
        if (space.isEmpty()) return null
        val listed = root + prefix
        val tail = "/$space/$prefix"
        val roots = paths.mapNotNull { p ->
            val q = if (p.endsWith('/')) p else "$p/"
            val shorter = if (q.length <= listed.length) q else listed
            if ((listed.endsWith(q) || q.endsWith(listed)) && shorter.endsWith(tail)) q.removeSuffix(prefix) else null
        }.toSet()
        return roots.singleOrNull()
    }

    /** A URI from [text], with raw spaces (which some servers leave in hrefs) encoded. */
    private fun uri(text: String): URI = URI(text.replace(" ", "%20"))

    private fun ok(status: String): Boolean = status.trim().split(' ').getOrNull(1)?.startsWith('2') == true

    /** The direct child elements of [parent] named [name] in the `DAV:` namespace. */
    private fun elements(parent: Element, name: String): List<Element> {
        val out = ArrayList<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n is Element && n.namespaceURI == DAV && n.localName == name) out += n
        }
        return out
    }

    /**
     * Parses [bytes] with no DTD at all. The parser features are set where the platform supports them (the JVM's parser);
     * Android's parser refuses unknown features and resolves no external entity, so a DOCTYPE is also refused by looking for it
     * in the bytes (UTF-8 and UTF-16) and in the parsed document.
     */
    private fun parse(bytes: ByteArray): org.w3c.dom.Document {
        if (hasDoctype(bytes)) throw IllegalArgumentException(UNREADABLE)
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.isValidating = false
        runCatching { factory.isExpandEntityReferences = false }
        runCatching { factory.isXIncludeAware = false }
        for ((feature, on) in listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
            "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
            XMLConstants.FEATURE_SECURE_PROCESSING to true,
        )) runCatching { factory.setFeature(feature, on) }
        val doc = try {
            factory.newDocumentBuilder().apply { setErrorHandler(Silent) }.parse(ByteArrayInputStream(bytes))
        } catch (e: Exception) { throw IllegalArgumentException(UNREADABLE) }
        if (doc.doctype != null || doc.documentElement == null) throw IllegalArgumentException(UNREADABLE)
        return doc
    }

    /** Fails on every parse error without printing it. */
    private object Silent : org.xml.sax.ErrorHandler {
        override fun warning(e: org.xml.sax.SAXParseException) {}
        override fun error(e: org.xml.sax.SAXParseException) { throw e }
        override fun fatalError(e: org.xml.sax.SAXParseException) { throw e }
    }

    private fun hasDoctype(bytes: ByteArray): Boolean {
        val texts = listOf(Charsets.UTF_8, Charsets.UTF_16BE, Charsets.UTF_16LE).map { String(bytes, it) }
        return texts.any { it.contains("<!DOCTYPE", ignoreCase = true) || it.contains("<!ENTITY", ignoreCase = true) }
    }
}
