package fr.carnetsante.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Test
import java.util.Base64
import kotlin.test.*

class ShareLocalTest {
    private val dev = "0123456789abcdef"
    private val now = 1_800_000_000_000L
    private val DAY = 86_400_000L
    private val key = ByteArray(32) { it.toByte() }
    private val meta = ShareMeta("esp", "a", dev)
    private val profiles = listOf(Profile("a", "Sam"), Profile("o", "Lou"))
    private val visit = Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Visite", "2026-11-10")).copy(id = "e1")
    private val withA = Snapshot(profiles = profiles, entries = listOf(visit))
    private val withoutA = Snapshot(profiles = profiles.filter { it.id != "a" })
    private val target = ShareTarget("webdav", "https://nc.example/dav", "lea", "secret")
    private val shareA = ShareState(meta, Base64.getUrlEncoder().withoutPadding().encodeToString(key), target)
    private val shareO = ShareState(ShareMeta("esp2", "o", dev), shareA.key, target)
    private fun op(n: Int) = ShareOp("ENTRY/e$n", "entry", JsonPrimitive(n), Hlc(now + n, 0, dev).toString())

    @Test fun spaceRootHasOneSlash() {
        assertEquals("https://nc.example/remote.php/dav/files/a/Carnet/esp1/", ShareTarget("webdav", "https://nc.example/remote.php/dav/files/a/Carnet/").spaceRoot("esp1"))
        assertEquals("https://nc.example/dav/esp1/", ShareTarget("webdav", "https://nc.example/dav").spaceRoot("esp1"))
    }

    @Test fun recordAllAppendsOpsOnlyToTheEditedSharedProfile() {
        val edited = withA.copy(entries = listOf(visit.copy(notes = "RAS")))
        val out = ShareLocal.recordAll(withA, edited, mapOf("a" to shareA, "o" to shareO))
        val a = out.getValue("a")
        assertEquals(1, a.meta.pending.size)
        assertEquals("ENTRY/e1", a.meta.pending.single().row)
        assertEquals(a.meta.pending.single().at, a.meta.clock)
        assertSame(shareO, out.getValue("o"))
    }

    @Test fun aDamagedShareFailsOnlyItselfWhenAsked() {
        val edited = withA.copy(entries = listOf(visit.copy(notes = "RAS")))
        val damaged = shareO.copy(meta = shareO.meta.copy(clock = "pas une horloge"))
        assertFails { ShareLocal.recordAll(withA, edited, mapOf("a" to shareA, "o" to damaged)) }
        val failed = HashSet<String>()
        val out = ShareLocal.recordAll(withA, edited, mapOf("a" to shareA, "o" to damaged), failed)
        assertEquals(setOf("o"), failed)
        assertEquals(setOf("a"), out.keys)
        assertEquals(1, out.getValue("a").meta.pending.size)
    }

    @Test fun deletingTheSharedProfileDropsItsShare() {
        assertFalse("a" in ShareLocal.recordAll(withA, withoutA, mapOf("a" to shareA)))
    }

    @Test fun afterPushKeepsOpsAddedDuringThePush() {
        val before = meta.copy(pending = listOf(op(1), op(2)))
        val pushed = before.copy(pending = emptyList(), nextPacket = 2)
        val current = before.copy(pending = listOf(op(1), op(2), op(3)))
        assertEquals(listOf(op(3)), ShareLocal.afterPush(before, pushed, current).pending)
        assertEquals(2, ShareLocal.afterPush(before, pushed, current).nextPacket)
    }

    @Test fun checkpointRule() {
        assertTrue(ShareLocal.checkpointDue(meta.copy(nextPacket = 51), ShareStatus(checkpointPacket = 0, lastCheckpoint = now), now))
        assertFalse(ShareLocal.checkpointDue(meta.copy(nextPacket = 50), ShareStatus(checkpointPacket = 0, lastCheckpoint = now), now))
        assertTrue(ShareLocal.checkpointDue(meta.copy(nextPacket = 3), ShareStatus(checkpointPacket = 1, lastCheckpoint = now - 7 * DAY), now))
        assertFalse(ShareLocal.checkpointDue(meta.copy(nextPacket = 2), ShareStatus(checkpointPacket = 1, lastCheckpoint = 0), now))
    }

    @Test fun clockAheadAfterOneDay() {
        assertTrue(ShareLocal.clockAhead(meta.copy(clock = Hlc(now + DAY + 1, 0, dev).toString()), now))
        assertFalse(ShareLocal.clockAhead(meta.copy(clock = Hlc(now + DAY, 0, dev).toString()), now))
        assertFalse(ShareLocal.clockAhead(meta.copy(clock = ""), now))
    }

    @Test fun clockResumesFromTheSavedStamp() {
        val saved = Hlc(now + 5, 3, dev)
        val clock = ShareLocal.clock(meta.copy(clock = saved.toString())) { now }
        assertEquals(Hlc(now + 5, 4, dev), clock.tick())
        assertEquals(Hlc(now, 0, dev), ShareLocal.clock(meta) { now }.tick())
    }

    @Test fun theStoreTimeCorrectsAPhoneSetToTheWrongTime() {
        val hour = 3_600_000L
        // A phone a day behind the store stamps on the store's time; one a day ahead too.
        assertEquals(DAY, ShareLocal.clockOffset(ServerClock(now, now - DAY), 0))
        assertEquals(-DAY, ShareLocal.clockOffset(ServerClock(now, now + DAY), 0))
        // A small gap (the header is to the second, the answer travels) keeps the phone's own clock.
        assertEquals(0, ShareLocal.clockOffset(ServerClock(now, now - ShareLocal.CLOCK_DRIFT + 1), 5 * hour))
        // No reading (a phone folder) or a store clock that is not set: the previous offset stays.
        assertEquals(5 * hour, ShareLocal.clockOffset(null, 5 * hour))
        assertEquals(5 * hour, ShareLocal.clockOffset(ServerClock(86_400_000L, now), 5 * hour))
        // The clock built with it stamps on the store's time; the saved stamp still never goes back.
        assertEquals(Hlc(now + DAY, 0, dev), ShareLocal.clock(meta, DAY) { now }.tick())
        assertEquals(Hlc(now + 5, 4, dev), ShareLocal.clock(meta.copy(clock = Hlc(now + 5, 3, dev).toString()), -DAY) { now }.tick())
    }

    @Test fun recordAllStampsOnTheStoreTime() {
        val edited = withA.copy(entries = listOf(visit.copy(notes = "RAS")))
        val before = System.currentTimeMillis()
        val ahead = ShareLocal.recordAll(withA, edited, mapOf("a" to shareA.copy(status = ShareStatus(clockOffset = DAY)))).getValue("a")
        assertTrue(Hlc.parse(ahead.meta.pending.single().at).millis >= before + DAY)
        val plain = ShareLocal.recordAll(withA, edited, mapOf("a" to shareA)).getValue("a")
        assertTrue(Hlc.parse(plain.meta.pending.single().at).millis < before + DAY)
    }

    @Test fun deviceNameIsBoundToItsDevice() {
        val sealed = ShareLocal.sealName(key, "esp", "aaaaaaaaaaaaaaaa", "Téléphone de Léa")
        assertEquals("Téléphone de Léa", ShareLocal.openName(key, "esp", "aaaaaaaaaaaaaaaa", sealed))
        assertFailsWith<IllegalArgumentException> { ShareLocal.openName(key, "esp", "bbbbbbbbbbbbbbbb", sealed) }
        assertFailsWith<IllegalArgumentException> { ShareLocal.openName(key, "autre", "aaaaaaaaaaaaaaaa", sealed) }
        val e = assertFailsWith<IllegalArgumentException> { ShareLocal.openName(key, "esp", "aaaaaaaaaaaaaaaa", byteArrayOf(1, 2, 3)) }
        assertEquals("Paquet de synchronisation illisible.", e.message)
    }

    @Test fun restorePutsTheLostValueBackAsAnOrdinaryEdit() {
        val state = withA.copy(entries = listOf(visit.copy(notes = "nouvelle note")))
        val lost = ShareRows.of(withA.copy(entries = listOf(visit.copy(notes = "ancienne note"))), "a").getValue(RowKey(RowKind.ENTRY, "e1")).getValue(ShareRows.ENTRY_FIELD)
        val conflict = ShareConflict("ENTRY/e1", ShareRows.ENTRY_FIELD, lost, Hlc(now, 0, dev).toString(), Hlc(now + 1, 0, "fedcba9876543210").toString())
        val restored = ShareLocal.restore(state, "a", conflict)
        assertEquals("ancienne note", restored.entries.single().notes)
        val recorded = ShareLocal.recordAll(state, restored, mapOf("a" to shareA)).getValue("a").meta.pending
        assertEquals("ENTRY/e1", recorded.single().row)
        assertEquals(ShareRows.ENTRY_FIELD, recorded.single().field)
        assertFailsWith<IllegalArgumentException> { ShareLocal.restore(state, "a", conflict.copy(restored = true)) }
    }

    @Test fun dismissForgetsOnlyThatConflict() {
        val c1 = ShareConflict("ENTRY/e1", "entry", JsonPrimitive(1), "a", "b")
        val c2 = ShareConflict("ENTRY/e2", "entry", JsonPrimitive(2), "a", "b")
        assertEquals(listOf(c2), ShareLocal.dismiss(meta.copy(conflicts = listOf(c1, c2)), c1).conflicts)
    }

    @Test fun keyAndInvite() {
        assertContentEquals(key, shareA.keyBytes())
        val invite = shareA.invite("Sam")
        assertEquals(ShareInvite("webdav", "esp", "a", shareA.key, "Sam"), invite)
        assertEquals(invite, ShareInvite.decode(invite.encode()))
    }

    private fun inviteJson(share: ShareState) = String(Base64.getUrlDecoder().decode(share.invite("Sam").encode().substringAfterLast(':')), Charsets.UTF_8)

    @Test fun inviteNeverCarriesTheOwnersCredentials() {
        val link = ShareLink("https://nc.example/public.php/dav/files/tok/", "link-pw-123")
        val owner = shareA.copy(target = ShareTarget("webdav", "https://nc.example/remote.php/dav/files/lea/Carnet%20sant%C3%A9", "lea", "app-password-xyz",
            ShareAccess.OWNER, "https://nc.example", link, "42"))
        val json = inviteJson(owner)
        assertFalse("lea" in json); assertFalse("app-password-xyz" in json); assertFalse("remote.php" in json)
        assertTrue("link-pw-123" in json)
        assertEquals(link, owner.invite("Sam").link)
        val own = shareA.copy(target = ShareTarget("webdav", "https://nas.example.org/dav", "lea", "pw-typed"))
        assertNull(own.invite("Sam").link)
        val ownJson = inviteJson(own)
        assertFalse("lea" in ownJson); assertFalse("pw-typed" in ownJson); assertFalse("nas.example.org" in ownJson)
    }

    @Test fun linkSpaceRootIsTheLinkItself() {
        assertEquals("https://nc.example/public.php/dav/files/tok/", ShareNextcloud.linkTarget("webdav", ShareLink("https://nc.example/public.php/dav/files/tok", "p")).spaceRoot("esp1"))
        assertEquals("https://nc.example/public.php/dav/files/tok/", ShareNextcloud.linkTarget("webdav", ShareLink("https://nc.example/public.php/dav/files/tok/", "p")).spaceRoot("esp1"))
    }

    @Test fun joinedPhoneInvitesWithTheSameLink() {
        val link = ShareLink("https://nc.example/public.php/dav/files/tok/", "p")
        val joined = ShareNextcloud.linkTarget("webdav", link)
        assertEquals(link, joined.publicLink())
        assertEquals(link, shareA.copy(target = joined).invite("Sam").link)
        assertNull(target.publicLink())
    }

    @Test fun storedStateFromAnOlderShapeStillReads() {
        val older = """{"meta":${shareJson.encodeToString(meta)},"key":"${shareA.key}","target":{"transport":"webdav","url":"https://nc.example/dav","user":"lea","secret":"secret","retired":1},"future":true}"""
        val read = ShareState.decode(older)
        assertEquals(target, read.target); assertEquals(ShareAccess.OWN, read.target.access)
        val full = shareA.copy(target = ShareNextcloud.linkTarget("webdav", ShareLink("https://nc.example/public.php/dav/files/tok/", "p")))
        assertEquals(full, ShareState.decode(full.encode()))
    }

    @Test fun stateRoundTripsThroughJson() {
        val share = shareA.copy(meta = meta.copy(pending = listOf(op(1)), clock = op(1).at), status = ShareStatus(lastSync = now, error = "Pas de réseau.", unreadable = 2, clockAhead = true))
        assertEquals(share, shareJson.decodeFromString<ShareState>(shareJson.encodeToString(share)))
    }
}
