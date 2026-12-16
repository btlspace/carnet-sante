package fr.carnetsante.core

import org.junit.Test
import kotlin.test.*

class ShareDavTest {
    private val root = "/remote.php/dav/files/a/Carnet/esp/"
    private val unreadable = "Réponse du stockage illisible."

    private fun response(href: String, folder: Boolean, status: String = "HTTP/1.1 200 OK") = """
        <d:response><d:href>$href</d:href><d:propstat><d:prop>
        <d:resourcetype>${if (folder) "<d:collection/>" else ""}</d:resourcetype>
        </d:prop><d:status>$status</d:status></d:propstat></d:response>"""

    private fun multistatus(vararg responses: String) =
        """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns" xmlns:oc="http://owncloud.org/ns">${responses.joinToString("")}</d:multistatus>"""
            .toByteArray(Charsets.UTF_8)

    @Test fun childrenAreRelativeToTheSpaceRoot() {
        val xml = multistatus(
            response("/remote.php/dav/files/a/Carnet/esp/paquets/", folder = true),
            response("/remote.php/dav/files/a/%43arnet/esp/paquets/0123456789abcdef/", folder = true),
            response("https://nc.example.org/remote.php/dav/files/a/Carnet/esp/paquets/fedcba9876543210/", folder = true),
            response("/remote.php/dav/files/a/Ailleurs/paquets/aaaaaaaaaaaaaaaa/", folder = true),
            response("/remote.php/dav/files/a/Carnet/esp/paquets/0123456789abcdef/000000000001", folder = false),
        )
        assertEquals(listOf("paquets/0123456789abcdef/", "paquets/fedcba9876543210/"), ShareDav.children(xml, root, "paquets/"))
        assertEquals(listOf("paquets/0123456789abcdef/", "paquets/fedcba9876543210/"), ShareDav.children(xml, "https://nc.example.org$root", "paquets/"))
    }

    @Test fun filesHaveNoTrailingSlash() {
        val xml = multistatus(
            response("/remote.php/dav/files/a/Carnet/esp/appareils/", folder = true),
            response("/remote.php/dav/files/a/Carnet/esp/appareils/0123456789abcdef", folder = false),
        )
        assertEquals(listOf("appareils/0123456789abcdef"), ShareDav.children(xml, root, "appareils/"))
    }

    @Test fun folderWithoutTrailingSlashInHrefStillEndsWithSlash() {
        val xml = multistatus(
            response("/remote.php/dav/files/a/Carnet/esp", folder = true),
            response("/remote.php/dav/files/a/Carnet/esp/paquets", folder = true),
            response("/remote.php/dav/files/a/Carnet/esp/instantane", folder = false),
        )
        assertEquals(listOf("instantane", "paquets/"), ShareDav.children(xml, root, ""))
    }

    @Test fun encodedRootAndMissingResponsesAreHandled() {
        val spaced = "https://nas.example.org/dav/Carnet%20sant%C3%A9/esp/"
        val xml = multistatus(
            response("/dav/Carnet%20sant%C3%A9/esp/paquets/", folder = true),
            response("/dav/Carnet%20sant%c3%a9/esp/paquets/0123456789abcdef/", folder = true),
            "<d:response><d:href>/dav/Carnet%20sant%C3%A9/esp/paquets/1111111111111111/</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response>",
            response("/dav/Carnet%20sant%C3%A9/esp/paquets/2222222222222222/", folder = true, status = "HTTP/1.1 404 Not Found"),
        )
        // A missing resource (status of the response) is left out; a missing property (status of a propstat) is not.
        assertEquals(listOf("paquets/0123456789abcdef/", "paquets/2222222222222222/"), ShareDav.children(xml, spaced, "paquets/"))
    }

    @Test fun hrefsOutsideTheSpaceFailLoudly() {
        val outside = "Le stockage répond avec des adresses hors du dossier du partage : vérifiez l'adresse du serveur (sous-dossier, proxy)."
        // Every href elsewhere (a NAS that rewrites paths): never an empty listing that would read as a sync with nobody.
        val elsewhere = multistatus(
            response("/autre/dossier/paquets/", folder = true),
            response("/autre/dossier/paquets/0123456789abcdef/", folder = true),
        )
        assertEquals(outside, assertFailsWith<IllegalArgumentException> { ShareDav.children(elsewhere, root, "paquets/") }.message)
        // The parent folder answering instead of the space: its name is missing, so no suffix match either.
        val parent = multistatus(response("/remote.php/dav/files/a/Carnet/paquets/", folder = true))
        assertEquals(outside, assertFailsWith<IllegalArgumentException> { ShareDav.children(parent, "/proxy$root", "paquets/") }.message)
        // An empty multistatus says nothing about the hrefs: an empty folder.
        assertEquals(emptyList(), ShareDav.children(multistatus(), root, "paquets/"))
    }

    @Test fun reverseProxySubPathIsMatchedBySuffix() {
        // The phone reaches Nextcloud under /nextcloud/, the server names its paths without it (overwritewebroot not set).
        val xml = multistatus(
            response("/remote.php/dav/files/a/Carnet/esp/paquets/", folder = true),
            response("/remote.php/dav/files/a/Carnet/esp/paquets/0123456789abcdef/", folder = true),
            response("/remote.php/dav/files/a/Carnet/esp/paquets/0123456789abcdef/000000000001", folder = false),
        )
        assertEquals(listOf("paquets/0123456789abcdef/"), ShareDav.children(xml, "https://nc.example.org/nextcloud$root", "paquets/"))
        // The other way round: the server adds a sub-path the phone's address does not have.
        val longer = multistatus(
            response("/cloud/remote.php/dav/files/a/Carnet/esp/", folder = true),
            response("/cloud/remote.php/dav/files/a/Carnet/esp/instantane", folder = false),
            response("/cloud/remote.php/dav/files/a/Carnet/esp/paquets/", folder = true),
        )
        assertEquals(listOf("instantane", "paquets/"), ShareDav.children(longer, root, ""))
    }

    @Test fun doctypeIsRefused() {
        val xxe = """<?xml version="1.0"?><!DOCTYPE d [<!ENTITY x SYSTEM "file:///etc/passwd">]>
            <d:multistatus xmlns:d="DAV:"><d:response><d:href>/remote.php/dav/files/a/Carnet/esp/paquets/&x;/</d:href></d:response></d:multistatus>"""
        assertEquals(unreadable, assertFailsWith<IllegalArgumentException> { ShareDav.children(xxe.toByteArray(), root, "paquets/") }.message)
    }

    @Test fun utf16DoctypeIsRefused() {
        val xxe = """<?xml version="1.0" encoding="UTF-16"?><!DOCTYPE d [<!ENTITY x "y">]><d:multistatus xmlns:d="DAV:"/>"""
        assertEquals(unreadable, assertFailsWith<IllegalArgumentException> { ShareDav.children(xxe.toByteArray(Charsets.UTF_16), root, "paquets/") }.message)
    }

    @Test fun garbageIsRefused() {
        for (body in listOf("<html><body>Connexion au Wi-Fi</body></html>", "<d:multistatus xmlns:d=\"DAV:\"><d:response>", "", "<multistatus/>"))
            assertEquals(unreadable, assertFailsWith<IllegalArgumentException> { ShareDav.children(body.toByteArray(), root, "paquets/") }.message)
    }

    @Test fun urlRule() {
        for (url in listOf("https://nas.example.org", "http://192.168.1.20", "http://192.168.1.5", "http://10.0.0.2:8080/dav", "http://172.20.1.1",
            "http://127.0.0.1", "http://localhost:3000", "http://box.tail1234.ts.net/dav", "http://x.ts.net"))
            assertTrue(ShareDav.isSecureUrl(url), url)
        for (url in listOf("http://example.org", "http://nas.example.org", "http://192.169.1.20", "http://nas.example.org/x?h=192.168.1.20",
            "ftp://nas.example.org", "nas.example.org", "https://", "http://300.168.1.1"))
            assertFalse(ShareDav.isSecureUrl(url), url)
    }

    @Test fun encodePathKeepsSlashesAndEncodesTheRest() {
        assertEquals("paquets/0123456789abcdef/000000000001", ShareDav.encodePath("paquets/0123456789abcdef/000000000001"))
        assertEquals("a%20b/%C3%A9t%C3%A9%3F%23%25/", ShareDav.encodePath("a b/été?#%/"))
    }

    @Test fun propfindAsksForTheResourceType() {
        val body = ShareDav.propfindBody()
        assertTrue(body.contains("propfind") && body.contains("resourcetype") && body.contains("DAV:"))
    }
}
