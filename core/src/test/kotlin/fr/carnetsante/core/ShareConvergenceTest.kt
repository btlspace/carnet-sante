package fr.carnetsante.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.*

/**
 * Convergence at random: three phones share profile "a", write through the vault's real write paths, send and receive packets
 * in random orders, with duplicates and packets held back for a while. Once everyone has received everything and nothing is
 * left to send, every phone must hold the same data ([ShareRows.of]) and a vault that validates. Fixed seeds: a failure
 * names its seed, and replays the same way.
 */
class ShareConvergenceTest {
    private val devices = listOf("aaaaaaaaaaaaaaaa", "bbbbbbbbbbbbbbbb", "cccccccccccccccc")
    private val practitioners = listOf("Dr Martin", "Docteur Martin", "Dr Durand", "Clinique du Parc", "Dr Petit")
    private val medications = listOf("Doliprane 1000 mg", "Lévothyroxine 75 µg", "Ventoline")

    /** One run: its random source, the shared wall time, the ids handed out, the packets sent so far and what happened. */
    private class World(val seed: Int) {
        val random = Random(seed)
        var time = 1_765_000_000_000L
        var next = 0
        fun id(prefix: String) = "$prefix${next++}"
        val packets = ArrayList<Pair<Int, List<ShareOp>>>()
        val log = ArrayList<String>()
    }

    /** One phone sharing profile "a": its vault, its sync metadata and its clock (wall time plus its own [skew]). */
    private abstract inner class Device(val index: Int, val world: World, skew: Long) {
        val name = devices[index].first().toString()
        val clock = ShareClock(devices[index], now = { world.time++ + skew })
        var state = Snapshot()
        var meta = ShareMeta("space", "a", devices[index])

        /** Writes [change] as the app does (validated, then diffed); a write the vault refuses changes nothing. */
        fun edit(what: String, change: (Snapshot) -> Snapshot) {
            val next = runCatching { change(state).validate() }.getOrNull() ?: return
            if (next == state) return
            meta = ShareDiff.record(state, next, meta, clock); state = next
            world.log += "$name $what"
        }
        fun rows() = ShareRows.of(state, "a")
    }

    /** A phone that exchanges op lists directly: any order, duplicates, gaps. */
    private inner class Phone(index: Int, world: World, skew: Long) : Device(index, world, skew) {
        /** Packet numbers received, each at least once. */
        val received = HashSet<Int>()
        fun send() {
            if (meta.pending.isEmpty()) return
            world.packets += index to meta.pending; meta = meta.copy(pending = emptyList())
            world.log += "$name sends #${world.packets.size - 1}"
        }
        fun receive(numbers: List<Int>) {
            val result = ShareMerge.apply(state, meta, numbers.flatMap { world.packets[it].second }.sortedBy { it.at }, clock)
            state = result.state; meta = result.meta; received += numbers
            world.log += "$name receives $numbers"
        }
    }

    /** A phone that syncs through [ShareEngine] and a store in memory: packets of a device in sequence, pieces, checkpoint and join. */
    private inner class EnginePhone(index: Int, world: World, skew: Long, val store: MemoryTransport) : Device(index, world, skew) {
        val engine = ShareEngine(store, key)
        val pieces = HashSet<String>()
        var joined = false
        fun read(doc: Document): ByteArray = pdf(doc.id)
        fun start() { meta = engine.start(state, "a", devices[index], clock, readDocument = ::read); joined = true; world.log += "$name starts" }
        fun join(space: String) { keep(engine.join(state, space, "a", devices[index], clock)); joined = true; world.log += "$name joins" }
        fun push() { if (meta.pending.isNotEmpty()) { meta = engine.push(meta, state, ::read); world.log += "$name pushes" } }
        fun pull() { keep(engine.pull(state, meta, clock) { it in pieces }); world.log += "$name pulls ${meta.applied}" }
        fun checkpoint() { engine.checkpoint(state, meta, ::read); world.log += "$name writes the checkpoint" }
        private fun keep(p: Pulled) {
            state = p.result.state; meta = p.result.meta
            p.pieces.forEach { (id, bytes) -> val doc = state.documents.single { it.id == id }; assertEquals(doc.sha256, Crypto.sha256(bytes)); pieces += doc.sha256 }
        }
    }

    private val key = Crypto.randomKey()
    private fun pdf(id: String) = "%PDF-1.7 $id".toByteArray()

    private fun <T> Random.pick(items: List<T>): T? = if (items.isEmpty()) null else items[nextInt(items.size)]

    private fun record(w: World, s: Snapshot): Entry? = w.random.pick(s.entries.filter { it.profileId == "a" })

    /** One random write of [p], through the vault's write paths (those of the app's screens). */
    private fun write(p: Device) {
        val w = p.world; val r = w.random
        val s = p.state
        val day = "2026-11-${(10 + r.nextInt(18)).toString().padStart(2, '0')}"
        fun document() = w.id("d").let { id -> val bytes = pdf(id); (p as? EnginePhone)?.pieces?.add(Crypto.sha256(bytes)); Document(id, "a", "$id.pdf", Crypto.sha256(bytes), bytes.size.toLong()) }
        // Odd seeds delete more: a third of their writes deletes a record, a link, a dossier, a PDF or a card.
        val action = if (w.seed % 2 == 1 && r.nextInt(3) == 0) listOf(6, 9, 12, 15, 17)[r.nextInt(5)] else r.nextInt(22)
        when (action) {
            0, 1 -> {                                                              // a consultation, maybe with a PDF, dossiers, a related record
                val id = w.id("e")
                val input = ClinicalInput(Category.CONSULTATION, "Visite $id", day, practitioner = if (r.nextBoolean()) r.pick(practitioners)!! else "")
                val attached = if (r.nextInt(4) == 0) listOf(document()) else emptyList()
                val dossiers = s.dossiers.filter { it.profileId == "a" && r.nextInt(3) == 0 }.map { it.id }.toSet()
                val related = if (r.nextInt(3) == 0) record(w, s)?.id else null
                p.edit("creates $id ${input.practitioner} related $related") { it.putEntry(Clinical.create("a", input, id), attached, dossiers, related) }
            }
            2 -> {                                                                 // a treatment
                val id = w.id("e")
                p.edit("creates treatment $id") { it.putEntry(Clinical.create("a", ClinicalInput(Category.TREATMENT, r.pick(medications)!!, day, details = mapOf("status" to "active")), id)) }
            }
            3 -> {                                                                 // an intake, of a treatment or not
                val id = w.id("e")
                val treatment = r.pick(s.entries.filter { it.profileId == "a" && it.category == Category.TREATMENT })
                val details = mapOf("dose" to "1 comprimé", "intakeStatus" to "completed") + (treatment?.let { mapOf("treatment" to it.id) } ?: emptyMap())
                p.edit("creates intake $id") { it.putEntry(Clinical.create("a", ClinicalInput(Category.INTAKE, treatment?.title ?: r.pick(medications)!!, "${day}T08:00:00+01:00", details = details), id)) }
            }
            4, 5 -> {                                                              // revises a record
                val e = record(w, s) ?: return
                val revised = if (e.category == Category.CONSULTATION)
                    Clinical.revise(e, ClinicalInput(Category.CONSULTATION, e.title, e.date, notes = "Note ${w.id("n")}", practitioner = if (r.nextBoolean()) r.pick(practitioners)!! else e.practitioner))
                else e.copy(notes = "Note ${w.id("n")}", version = e.version + 1)
                p.edit("revises ${e.id} ${revised.practitioner}") { it.putEntry(revised) }
            }
            6, 7 -> { val e = record(w, s) ?: return; p.edit("deletes ${e.id}") { it.deleteEntry(e.id) } }
            8 -> {                                                                 // relates two records
                val a = record(w, s) ?: return; val b = record(w, s) ?: return
                p.edit("relates ${a.id} ${b.id}") { it.relate(a.id, b.id) }
            }
            9 -> {
                val e = s.entries.filter { it.profileId == "a" && it.related.isNotEmpty() }.let { r.pick(it) } ?: return
                val other = r.pick(e.related)!!
                p.edit("unrelates ${e.id} $other") { it.unrelate(e.id, other) }
            }
            10 -> {                                                                // a dossier, maybe holding a record
                val id = w.id("x")
                p.edit("adds dossier $id") { it.addDossier(Dossier(id, "a", "Dossier $id"), record(w, s)?.id) }
            }
            11 -> {                                                                // renames a dossier (CarnetViewModel.saveDossier)
                val d = r.pick(s.dossiers.filter { it.profileId == "a" }) ?: return
                p.edit("renames ${d.id}") { it.copy(dossiers = it.dossiers.filterNot { x -> x.id == d.id } + d.copy(title = "Dossier ${w.id("t")}")) }
            }
            12 -> {                                                                // deletes a dossier (CarnetViewModel.deleteDossier)
                val d = r.pick(s.dossiers.filter { it.profileId == "a" }) ?: return
                p.edit("deletes dossier ${d.id}") { it.copy(dossiers = it.dossiers.filterNot { x -> x.id == d.id }, links = it.links.filterNot { l -> l.dossierId == d.id }) }
            }
            13 -> {                                                                // files a record in other dossiers
                val e = record(w, s) ?: return
                val ids = s.dossiers.filter { it.profileId == "a" && r.nextBoolean() }.map { it.id }.toSet()
                p.edit("files ${e.id} in $ids") { it.setDossiers(e.id, ids) }
            }
            14 -> {                                                                // attaches a new PDF, or one another record holds
                val e = record(w, s) ?: return
                val doc = (if (r.nextBoolean()) r.pick(s.documents.filter { it.profileId == "a" && it.paper.isEmpty() }) else null) ?: document()
                p.edit("attaches ${doc.id} to ${e.id}") { it.putEntry(e.copy(version = e.version + 1), listOf(doc)) }
            }
            15 -> {
                val e = s.entries.filter { it.profileId == "a" && it.attachmentIds.isNotEmpty() }.let { r.pick(it) } ?: return
                val doc = r.pick(e.attachmentIds)!!
                p.edit("detaches $doc from ${e.id}") { it.detach(e.id, doc) }
            }
            16 -> {                                                                // a practitioner card (homonyms across phones on purpose)
                val id = w.id("c"); val name = r.pick(practitioners)!!
                p.edit("saves card $id $name") { Directory.save(it, DirectoryItem(id, DirectoryKind.PRACTITIONER, name, phone = "01020304${r.nextInt(10, 99)}")) }
            }
            17 -> {                                                                // edits or renames a card, or removes its details
                val c = r.pick(s.directory) ?: return
                when (r.nextInt(3)) {
                    0 -> p.edit("edits card ${c.id}") { Directory.save(it, c.copy(notes = "Note ${w.id("n")}", email = "c${r.nextInt(9)}@example.org")) }
                    1 -> { val name = if (c.kind == DirectoryKind.MEDICATION) r.pick(medications)!! else r.pick(practitioners)!!
                        p.edit("renames card ${c.id} $name") { Directory.save(it, c.copy(name = name)) } }
                    else -> p.edit("deletes card ${c.id}") { Directory.delete(it, c.id) }
                }
            }
            18 -> {                                                                // a medication of the profile
                val id = w.id("m")
                p.edit("saves medication $id") { Directory.save(it, DirectoryItem(id, DirectoryKind.MEDICATION, r.pick(medications)!!, profileId = "a", form = "comprimé")) }
            }
            19, 20 -> {                                                            // a stock count or refill (DirectoryScreen)
                val c = r.pick(s.directory.filter { it.kind == DirectoryKind.MEDICATION && it.profileId == "a" }) ?: return
                val event = StockEvent(w.id("s"), "${day}T0${r.nextInt(10)}:00:00+01:00", r.nextInt(0, 60).toDouble(), refill = r.nextBoolean())
                p.edit("counts ${c.id}") { Directory.save(it, c.copy(stock = c.stock + event)) }
            }
            else -> {                                                              // edits the profile
                val profile = s.profiles.singleOrNull { it.id == "a" } ?: return
                p.edit("edits the profile") { it.putProfile(profile.copy(birthDate = "19${r.nextInt(50, 99)}-0${r.nextInt(1, 9)}-1${r.nextInt(9)}")) }
            }
        }
    }

    private val base = Snapshot(profiles = listOf(Profile("a", "Sam")), dossiers = listOf(Dossier("x-base", "a", "Suivi")),
        entries = listOf(Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Visite", "2026-11-10", practitioner = "Dr Martin"), "e-base")),
        directory = listOf(DirectoryItem("m-base", DirectoryKind.MEDICATION, "Doliprane 1000 mg", profileId = "a", form = "comprimé")))

    private fun skew(w: World) = w.random.nextLong(0, 2 * 86_400_000L)

    /**
     * [steps] random steps for [seed] with op lists exchanged directly: writes, sends, and receptions of any subset of the packets
     * not received yet, in any order, sometimes with one received before (a duplicate). Then everyone sends and receives
     * everything, in random orders, until nothing is left to send.
     */
    private fun runMerges(seed: Int, steps: Int) {
        val w = World(seed)
        val phones = devices.indices.map { Phone(it, w, skew(w)) }
        val (a, b, c) = phones
        a.edit("creates the profile") { base }
        a.send()
        b.receive(listOf(0)); c.receive(listOf(0))
        repeat(steps) {
            val p = phones[w.random.nextInt(phones.size)]
            when (w.random.nextInt(10)) {
                in 0..4 -> write(p)
                5, 6 -> p.send()
                else -> {
                    val others = w.packets.indices.filter { w.packets[it].first != p.index }
                    val fresh = others.filter { it !in p.received }.shuffled(w.random)
                    val batch = fresh.take(w.random.nextInt(0, fresh.size + 1)).toMutableList()
                    if (w.random.nextInt(4) == 0) w.random.pick(others.filter { it in p.received })?.let { batch += it }
                    if (batch.isNotEmpty()) p.receive(batch)
                }
            }
        }
        var rounds = 0
        while (phones.any { it.meta.pending.isNotEmpty() } || phones.any { p -> w.packets.indices.any { w.packets[it].first != p.index && it !in p.received } }) {
            assertTrue(++rounds <= 20, "seed $seed: still sending after 20 rounds\n${w.log.takeLast(40).joinToString("\n")}")
            phones.forEach { it.send() }
            for (p in phones.shuffled(w.random))
                w.packets.indices.filter { w.packets[it].first != p.index && it !in p.received }.shuffled(w.random).forEach { p.receive(listOf(it)) }
        }
        assertConverged(seed, w, phones)
    }

    /**
     * [steps] random steps for [seed] through [ShareEngine]: A starts the space, B joins at once and C at a random step (from
     * the checkpoint a random phone wrote last); writes, pushes, pulls, checkpoints, and packets taken off the store for a while
     * (a gap: the device's later packets wait behind it). Then everyone pushes and pulls until nothing is left to send.
     */
    private fun runEngines(seed: Int, steps: Int) {
        val w = World(seed)
        val store = MemoryTransport()
        val phones = devices.indices.map { EnginePhone(it, w, skew(w), store) }
        val (a, b, c) = phones
        a.state = base; a.start()
        b.join(a.meta.space)
        val joinAt = w.random.nextInt(steps / 2)
        val hidden = HashMap<String, ByteArray>()
        repeat(steps) { step ->
            if (step == joinAt) c.join(a.meta.space)
            val p = phones.filter { it.joined }.let { it[w.random.nextInt(it.size)] }
            when (w.random.nextInt(20)) {
                in 0..9 -> write(p)
                10, 11, 12 -> p.push()
                13, 14, 15, 16 -> p.pull()
                17 -> p.checkpoint()
                18 -> store.files.keys.filter { it.startsWith("paquets/") }.let { w.random.pick(it) }?.let { path -> hidden[path] = store.files.remove(path)!!; w.log += "hides $path" }
                else -> w.random.pick(hidden.keys.toList())?.let { path -> store.files[path] = hidden.remove(path)!!; w.log += "shows $path" }
            }
        }
        store.files += hidden
        var rounds = 0
        do {
            assertTrue(++rounds <= 20, "seed $seed: still sending after 20 rounds\n${w.log.takeLast(40).joinToString("\n")}")
            phones.forEach { it.push() }
            phones.shuffled(w.random).forEach { it.pull() }
        } while (phones.any { it.meta.pending.isNotEmpty() })
        assertConverged(seed, w, phones)
    }

    /** The same data on every phone, a vault that validates, nothing in quarantine. */
    private fun assertConverged(seed: Int, w: World, phones: List<Device>) {
        val first = phones[0].rows()
        for (p in phones) {
            val rows = p.rows()
            val mismatch = (first.keys + rows.keys).filter { first[it] != rows[it] }
            assertTrue(mismatch.isEmpty(), "seed $seed: ${p.name} differs from a on $mismatch\n" +
                mismatch.take(3).joinToString("\n") { "a: ${first[it]}\n${p.name}: ${rows[it]}" } + "\n" + w.log.joinToString("\n"))
            p.state.validate()
            assertTrue(p.meta.quarantine.isEmpty(), "seed $seed: ${p.name} quarantines ${p.meta.quarantine}")
        }
    }

    /** Runs [run] for every seed, and names all the seeds that fail. */
    private fun forSeeds(seeds: List<Int>, run: (Int) -> Unit) {
        val failures = seeds.mapNotNull { seed -> runCatching { run(seed) }.exceptionOrNull()?.let { seed to it } }
        assertTrue(failures.isEmpty(), "seeds ${failures.map { it.first }} fail; the first:\n${failures.firstOrNull()?.second?.message}")
    }

    @Test fun threePhonesConvergeWhateverTheDeliveryOrder() = forSeeds((1..120).toList()) { runMerges(it, steps = 250) }

    @Test fun threePhonesConvergeThroughTheEngineWithGapsAndALateJoin() = forSeeds((1..60).toList()) { runEngines(it, steps = 250) }
}
