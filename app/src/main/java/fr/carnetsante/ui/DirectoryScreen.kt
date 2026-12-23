package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.EntryExtras
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** Names offered while typing, provided once by [CarnetApp]: the directory's practitioners and medications, and the measurements already entered in the profile's exams. */
/**
 * Names offered by the forms of the selected profile. [medicationForms]: the form (comprimé, gélule…) of each medication card that
 * has one, by [Directory.key] of each of its names; [quickIntakes]: the medications offered first for an intake (rule 35).
 */
data class DirectoryNames(val practitioners: List<String> = emptyList(), val medications: List<String> = emptyList(), val examMeasures: List<String> = emptyList(),
    val medicationForms: Map<String, String> = emptyMap(), val quickIntakes: List<QuickIntake> = emptyList())
val LocalDirectoryNames = staticCompositionLocalOf { DirectoryNames() }

val DirectoryKind.icon: ImageVector get() = when (this) {
    DirectoryKind.PRACTITIONER -> Icons.Outlined.Person
    DirectoryKind.ORGANIZATION -> Icons.Outlined.Apartment
    DirectoryKind.MEDICATION -> Icons.Outlined.Medication
}
/** Practitioners and facilities wear teal (mockup FicheSoignant, rule 43), medications the violet of treatments. */
@Composable fun DirectoryKind.tone(): Tone = if (this == DirectoryKind.MEDICATION) Category.TREATMENT.tone() else Tint.TEAL.tone()

/** Names of a kind; an animal's practitioners are its veterinarians. */
fun DirectoryKind.label(animal: Boolean): String = if (animal && this == DirectoryKind.PRACTITIONER) "Vétérinaire" else label
fun DirectoryKind.plural(animal: Boolean): String = if (animal && this == DirectoryKind.PRACTITIONER) "Vétérinaires" else plural

private val directoryKinds = listOf(DirectoryKind.PRACTITIONER, DirectoryKind.ORGANIZATION, DirectoryKind.MEDICATION)
private fun cardCount(n: Int) = if (n == 0) "Aucune fiche" else "$n fiche${if (n > 1) "s" else ""}"

/** The « Répertoire » card of the Carnet: one row per kind, with the number of cards and the low stocks. */
@Composable fun DirectoryEntryCard(ui: UiState, onOpen: (DirectoryKind) -> Unit) {
    val today = LocalDate.now()
    val cards = remember(ui.snapshot, ui.selectedProfile) { directoryKinds.associateWith { Directory.cards(ui.snapshot, it, ui.selectedProfile) } }
    val animal = ui.snapshot.isAnimal(ui.selectedProfile)
    CarnetCard {
        directoryKinds.forEachIndexed { index, kind ->
            if (index > 0) RowDivider()
            val list = cards.getValue(kind)
            val low = if (kind == DirectoryKind.MEDICATION) list.count { Directory.stock(it, today)?.low == true } else 0
            ListRow(kind.plural(animal), supporting = cardCount(list.size), onClick = { onOpen(kind) }, leading = { IconBadge(kind.icon, kind.tone()) },
                trailing = if (low > 0) { { StatusTag(if (low > 1) "$low stocks bas" else "Stock bas", TagTone.ALERT, Icons.Outlined.Inventory2) } } else null)
        }
    }
}

/** "18 comprimés · environ 9 jours", "Épuisé", "Stock non suivi". */
fun stockLine(card: DirectoryCard, stock: StockStatus?): String = when {
    stock == null -> "Stock non suivi"
    stock.remaining <= 0.0 -> "Épuisé"
    else -> listOfNotNull(Directory.quantity(stock.remaining, card.item?.form.orEmpty()) + " restant${if (stock.remaining >= 2) "s" else ""}",
        stock.daysLeft?.let { if (it == 0) "moins d'un jour" else "environ $it jour${if (it > 1) "s" else ""}" }).joinToString(" · ")
}

private fun supportingOf(card: DirectoryCard, today: LocalDate): String {
    val item = card.item
    val uses = if (card.entries.isEmpty()) "" else "${card.entries.size} élément${if (card.entries.size > 1) "s" else ""} du carnet"
    return when (card.kind) {
        DirectoryKind.PRACTITIONER -> listOf(item?.specialty.orEmpty(), item?.organization.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { listOf("Spécialité non renseignée", uses).filter { it.isNotBlank() }.joinToString(" · ") }
        DirectoryKind.ORGANIZATION -> listOf(item?.organizationType.orEmpty(), item?.address.orEmpty().lineSequence().firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { uses }
        DirectoryKind.MEDICATION -> Directory.stock(card, today).let { s -> if (s == null) listOf("Stock non suivi", uses).filter { it.isNotBlank() }.joinToString(" · ") else stockLine(card, s) }
    }
}

/**
 * The cards of one kind: search, list and « Ajouter ». A card opens its details, where it is completed. Practitioners and
 * facilities are shared by the family; medications are the selected profile's. [openKey] opens that card at once, as
 * the stock alert of the home page does: closing it then goes back where the alert was.
 */
@Composable fun DirectoryListScreen(ui: UiState, vm: CarnetViewModel, kind: DirectoryKind, onBack: () -> Unit, onAllowNotifications: () -> Unit, openKey: String? = null) {
    var query by rememberDraft { mutableStateOf("") }
    var openedKey by rememberDraft(openKey) { mutableStateOf(openKey) }
    var adding by rememberDraft { mutableStateOf(false) }
    val today = LocalDate.now()
    val cards = remember(ui.snapshot, ui.selectedProfile, kind) { Directory.cards(ui.snapshot, kind, ui.selectedProfile) }
    val shown = cards.filter { query.isBlank() || Vocabulary.key(it.name + " " + it.item?.aliases.orEmpty().joinToString(" ") + " " + it.item?.specialty.orEmpty()).contains(Vocabulary.key(query)) }
        .sortedBy { Vocabulary.key(it.name) }
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }?.name.orEmpty()
    val animal = ui.snapshot.isAnimal(ui.selectedProfile)
    Column(Modifier.fillMaxSize()) {
    // Outside the list: the page's header must stay registered while the list scrolls.
    SubHeader(kind.plural(animal), onBack, subtitle = if (kind == DirectoryKind.MEDICATION) "Médicaments de $profile" else if (animal) "Communs à tous les animaux" else "Communs à toute la famille")
    Box(Modifier.fillMaxWidth().weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (cards.size > 6) item("search") {
                OutlinedTextField(query, { query = it }, placeholder = { Text("Rechercher") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true,
                    shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth())
            }
            if (cards.isEmpty()) item("empty") {
                EmptyState("Aucune fiche pour l'instant", when (kind) {
                    DirectoryKind.PRACTITIONER -> if (animal) "Les vétérinaires nommés dans les saisies de vos animaux apparaissent ici. Ils sont séparés des soignants des personnes."
                        else "Les soignants nommés dans vos saisies apparaissent ici. Vous pouvez compléter leur fiche quand vous voulez."
                    DirectoryKind.ORGANIZATION -> if (animal) "Les cliniques vétérinaires et pharmacies nommées dans les saisies de vos animaux apparaissent ici."
                        else "Les laboratoires, hôpitaux et pharmacies nommés dans vos saisies apparaissent ici."
                    DirectoryKind.MEDICATION -> "Les médicaments des traitements et des prises apparaissent ici, avec leur stock si vous l'indiquez."
                }, kind.icon)
            } else item("list") {
                CarnetCard {
                    shown.forEachIndexed { index, card ->
                        if (index > 0) RowDivider()
                        val low = kind == DirectoryKind.MEDICATION && Directory.stock(card, today)?.low == true
                        ListRow(card.name, supporting = supportingOf(card, today), onClick = { openedKey = card.key }, leading = { IconBadge(kind.icon, kind.tone()) },
                            trailing = if (low) { { StatusTag("Stock bas", TagTone.ALERT, Icons.Outlined.Inventory2) } } else null)
                    }
                    if (shown.isEmpty()) Text("Aucune fiche ne correspond.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { if (!ui.busy) adding = true }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("Ajouter") },
            containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    }
    // Found again after each change: a rename or a merge gives the card another key.
    // While a save is running the card may have no key yet: the last one shown stays open meanwhile.
    val last = remember { arrayOfNulls<DirectoryCard>(1) }
    openedKey?.let { key -> (cards.find { it.key == key }?.also { last[0] = it } ?: last[0]?.takeIf { ui.busy })?.let { card -> DirectoryDetails(card, ui, vm, onDismiss = { if (openKey != null && openedKey == openKey) onBack() else openedKey = null }, onAllowNotifications, onKey = { openedKey = it }) } }
    if (adding) DirectoryForm(null, kind, ui.selectedProfile, ui.snapshot.directory, animal = animal, onDismiss = { adding = false }) { item, _ -> if (vm.saveDirectoryItem(item)) { adding = false; openedKey = item.id } }
}

/**
 * A card opened from a record (a prescription's line or prescriber, a treatment, an intake), found again after each
 * change: a rename or a merge gives it another key, and a medication named only on prescriptions has a page of its own.
 */
@Composable fun OpenedCard(first: DirectoryCard, profileId: String, ui: UiState, vm: CarnetViewModel, onDismiss: () -> Unit, onAllowNotifications: () -> Unit = {}) {
    var key by rememberDraft(first.key) { mutableStateOf(first.key) }
    val kinds = if (first.kind == DirectoryKind.MEDICATION) listOf(DirectoryKind.MEDICATION) else listOf(DirectoryKind.PRACTITIONER, DirectoryKind.ORGANIZATION)
    val found = remember(ui.snapshot, key) {
        kinds.flatMap { Directory.cards(ui.snapshot, it, profileId) }.find { it.key == key }
            ?: if (key == first.key && first.kind == DirectoryKind.MEDICATION) MedicationPage.cardOf(ui.snapshot, profileId, first.name) else null
    }
    // While a save is running the card may have no key yet: the last one shown stays open meanwhile.
    val last = remember { arrayOfNulls<DirectoryCard>(1) }
    (found?.also { last[0] = it } ?: last[0]?.takeIf { ui.busy })?.let { card -> DirectoryDetails(card, ui, vm, onDismiss, onAllowNotifications, onKey = { key = it }) }
}

/**
 * A card: what is known (coordinates and the actions they allow, or the stock), « Compléter la fiche », the records that
 * name it, and merging or deleting. [onKey] follows the card when saving gives it another key.
 */
@Composable fun DirectoryDetails(card: DirectoryCard, ui: UiState, vm: CarnetViewModel, onDismiss: () -> Unit, onAllowNotifications: () -> Unit, onKey: (String) -> Unit) {
    val item = card.item
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    var editing by rememberDraft { mutableStateOf(false) }
    var stockDialog by rememberDraft { mutableStateOf<Boolean?>(null) } // true: new box, false: count
    var merging by remember { mutableStateOf(false) }
    var deleting by rememberDraft { mutableStateOf(false) }
    var detailId by rememberDraft { mutableStateOf<String?>(null) }
    var editingEntry by rememberDraft { mutableStateOf<Entry?>(null) }
    // A medication's page: its treatment started, stopped or taken from here.
    var starting by rememberDraft { mutableStateOf<ClinicalInput?>(null) }
    var stopping by rememberDraft { mutableStateOf<Entry?>(null) }
    var taking by remember { mutableStateOf<Entry?>(null) }
    // The card's history: [history] the category chosen, null for all of them.
    var historyOpen by rememberDraft { mutableStateOf(false) }
    var history by rememberDraft { mutableStateOf<Category?>(null) }
    // Rule 49: an appointment whose time has gone by is no longer « Prochain rendez-vous ».
    val now = rememberNow()
    val today = now.toLocalDate()
    val stock = if (card.kind == DirectoryKind.MEDICATION) Directory.stock(card, today) else null
    val base = item ?: DirectoryItem(kind = card.kind, name = card.name, profileId = card.profileId, animal = card.animal)
    val names = ui.snapshot.profiles.associate { it.id to it.name }
    val several = card.kind != DirectoryKind.MEDICATION && card.entries.map { it.profileId }.distinct().size > 1
    FullScreenDialog(card.kind.label(card.animal), onDismiss, back = true, actions = {
        if (card.kind != DirectoryKind.MEDICATION) IconButton(onClick = { if (!ContactActions.share(context, base)) vm.message("Aucune application ne peut recevoir la fiche.") }) {
            Icon(Icons.Outlined.Share, "Partager la fiche (vCard)")
        }
        IconButton(onClick = { editing = true }, enabled = !ui.busy) { Icon(Icons.Outlined.Edit, "Modifier la fiche") }
    }) {
        // Mockup boards FicheSoignant and Medicament: a tinted band carries the kind, the name and its facts as white pills.
        val (currentNow, _) = if (card.kind == DirectoryKind.MEDICATION) MedicationPage.treatments(card) else (emptyList<Entry>() to emptyList<Entry>())
        val chips = when (card.kind) {
            DirectoryKind.PRACTITIONER -> listOf(card.kind.icon to item?.specialty.orEmpty(), Icons.Outlined.Business to item?.organization.orEmpty())
            DirectoryKind.ORGANIZATION -> listOf(card.kind.icon to item?.organizationType.orEmpty())
            // Form and route together (« Comprimés · voie orale »): the route is shown here only, not on each treatment.
            DirectoryKind.MEDICATION -> listOf(formGlyph(item?.form.orEmpty()) to MedicationPage.describe(card).replaceFirstChar { it.uppercaseChar() },
                Icons.Outlined.Person to currentNow.firstOrNull()?.practitioner.orEmpty())
        }.filter { it.second.isNotBlank() }
        DetailBand(if (card.kind == DirectoryKind.MEDICATION) formGlyph(item?.form.orEmpty()) else card.kind.icon, card.kind.tone(), card.kind.label(card.animal), card.name, chips,
            // « En cours » only when a treatment is really taken: a suspended one says so further down, with its pause.
            current = card.kind == DirectoryKind.MEDICATION && currentNow.any { Clinical.details(it)["status"] != "on-hold" })
        if (item != null && item.aliases.isNotEmpty()) Text("Aussi écrit : ${item.aliases.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (card.kind != DirectoryKind.MEDICATION) {
            val phone = item?.phone.orEmpty(); val email = item?.email.orEmpty(); val address = item?.address.orEmpty(); val website = item?.website.orEmpty()
            val open = { link: String, missing: String -> openOrSay(context, uri, link, missing) }
            val call = { open("tel:" + phone.filter { it.isDigit() || it == '+' }, "Aucune application de téléphone sur cet appareil.") }
            val write = { open("mailto:$email", "Aucune application d'e-mail sur cet appareil.") }
            val route = { open("geo:0,0?q=" + java.net.URLEncoder.encode(address.replace('\n', ' '), "UTF-8"), "Aucune application de cartes sur cet appareil.") }
            val visit = { open(website, "Aucun navigateur pour ouvrir ce lien.") }
            val site = Directory.siteName(website)
            val quick = listOfNotNull(
                (Icons.Outlined.Call to "Appeler" to call).takeIf { phone.isNotBlank() }, (Icons.Outlined.Email to "Écrire" to write).takeIf { email.isNotBlank() },
                (Icons.Outlined.Directions to "Itinéraire" to route).takeIf { address.isNotBlank() },
                ((if (site == "Site") Icons.Outlined.Language else Icons.Outlined.EventAvailable) to site to visit).takeIf { website.isNotBlank() },
            )
            if (quick.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
                quick.forEach { (look, action) -> QuickAction(look.first, look.second, Modifier.weight(1f), action) }
                // Always four columns: the buttons keep their place whatever is filled in.
                repeat(4 - quick.size) { Spacer(Modifier.weight(1f)) }
            }
            val lines = listOfNotNull(
                phone.takeIf { it.isNotBlank() }?.let { Coordinate("Téléphone", it, null, call, Icons.Outlined.Call) },
                email.takeIf { it.isNotBlank() }?.let { Coordinate("E-mail", it, null, write, Icons.Outlined.Email) },
                address.takeIf { it.isNotBlank() }?.let { Coordinate("Adresse", it, null, route, Icons.Outlined.Place) },
                website.takeIf { it.isNotBlank() }?.let { Coordinate(if (site == "Site") "Site internet" else "Prise de rendez-vous", Directory.displayLink(it), Icons.AutoMirrored.Outlined.OpenInNew, visit, Icons.Outlined.EventAvailable) },
            )
            // « Prochain rendez-vous » (board FicheSoignant): the next appointment that names this card, with its date block.
            val ids = card.entries.map { it.id }.toSet()
            val next = remember(ui.snapshot, card, now) { Appointments.upcoming(ui.snapshot, ui.selectedProfile, now.toLocalDate(), now.zone, now).firstOrNull { it.id in ids } }
            next?.let { a -> Section("Prochain rendez-vous") { AppointmentRow(a, today) { detailId = a.id } } }
            if (lines.isEmpty() && item?.notes.isNullOrBlank()) CompleteCard(card.kind, ui.busy) { editing = true }
            if (lines.isNotEmpty()) Section("Coordonnées") {
                lines.forEachIndexed { index, line ->
                    if (index > 0) RowDivider()
                    val icon = line.icon
                    val tint = card.kind.tone()
                    ListRow(line.text, overline = line.label, strong = false, onClick = line.open, chevron = false,
                        leading = line.leading?.let { l -> { IconBadge(l, tint.copy(vivid = tint.container, onVivid = tint.content), 36.dp) } },
                        trailing = if (icon != null) { { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) } } else null)
                }
                RowDivider()
                ActionItem(Icons.Outlined.PersonAdd, "Ajouter aux contacts du téléphone") {
                    if (!ContactActions.addToContacts(context, base)) vm.message("Aucune application de contacts n'est disponible.")
                }
            }
            item?.notes?.takeIf { it.isNotBlank() }?.let { Section("Notes") { ListRow(it, strong = false) } }
            if (card.kind == DirectoryKind.ORGANIZATION) {
                // The practitioners of the facility's own side (people or animals).
                val staff = ui.snapshot.directory.filter { p -> p.kind == DirectoryKind.PRACTITIONER && p.animal == card.animal && p.organization.isNotBlank() && Directory.key(p.organization) in Directory.keys(base) }
                    .sortedBy { Vocabulary.key(it.name) }
                if (staff.isNotEmpty()) Section(DirectoryKind.PRACTITIONER.plural(card.animal)) { staff.forEachIndexed { index, p -> if (index > 0) RowDivider(); ListRow(p.name, supporting = p.specialty.ifBlank { null }, strong = false) } }
            }
        } else {
            val (current, past) = MedicationPage.treatments(card)
            Section("Comment je le prends") {
                current.forEachIndexed { index, t ->
                    if (index > 0) RowDivider()
                    TreatmentNow(t, enabled = !ui.busy, onTake = { taking = t }, onEdit = { editingEntry = t }, onStop = { stopping = t }, onRecord = { detailId = t.id })
                }
                if (current.isEmpty()) Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (past.isEmpty()) "Pas encore de traitement pour ce médicament." else "Pas de traitement en cours.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { starting = MedicationPage.startInput(card, today) }, enabled = !ui.busy) { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Commencer") }
                }
            }
            Section("Stock") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (stock == null) {
                        Text("Indiquez combien il en reste pour suivre le stock : il baisse chaque jour selon le traitement en cours, ou selon les prises notées ce jour-là.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(Directory.quantity(stock.remaining, item?.form.orEmpty()), style = MaterialTheme.typography.displaySmall, color = if (stock.low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            if (stock.low) StatusTag("Stock bas", TagTone.ALERT, Icons.Outlined.Inventory2)
                        }
                        val left = stock.daysLeft?.let { if (it == 0) "Moins d'un jour" else "Environ $it jour${if (it > 1) "s" else ""}" }
                        val pace = stock.perDay?.let { "${Directory.quantity(it, item?.form.orEmpty())} par jour" }
                        Text(listOfNotNull(left, pace).joinToString(" · ").ifBlank { "Rythme inconnu : indiquez la dose (par exemple 1 comprimé) et la fréquence du traitement en cours pour estimer les jours restants." },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        StockGauge(stock)
                        Text("Compté le ${Dates.display(stock.counted, short = true)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (stock.estimatedDays > 0) Text("Estimé d'après le traitement en cours pour ${stock.estimatedDays} jour${if (stock.estimatedDays > 1) "s" else ""} sans prise notée.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (stock.unmeasured > 0) Text("${stock.unmeasured} prise${if (stock.unmeasured > 1) "s" else ""} sans dose chiffrée, non décomptée${if (stock.unmeasured > 1) "s" else ""}.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                RowDivider()
                if (stock != null) { ActionItem(Icons.Outlined.AddBox, "Nouvelle boîte", "Ajoute au stock actuel", enabled = !ui.busy) { stockDialog = true }; RowDivider() }
                ActionItem(Icons.Outlined.EditNote, if (stock == null) "Indiquer le nombre restant" else "Corriger le compte", enabled = !ui.busy) { stockDialog = false }
            }
            if (stock != null) Text("Alerte quand il reste ${base.alertDays} jour${if (base.alertDays > 1) "s" else ""} ou moins. Elle est discrète : elle ne nomme pas le médicament.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
            item?.notes?.takeIf { it.isNotBlank() }?.let { Section("Notes") { ListRow(it, strong = false) } }
            if (item == null) CompleteCard(card.kind, ui.busy) { editing = true }
        }
        // A medication shows its intakes, the prescriptions that name it and its past treatments; other cards, every record that names them.
        if (card.kind == DirectoryKind.MEDICATION) {
            // Recomputed each minute: a dose turns « Sans réponse » as soon as its 2 hours have passed.
            val waiting = remember(ui.snapshot, card, now) { MedicationPage.unanswered(ui.snapshot, card, now) }
            MedicationHistory(card, waiting, ui.busy, onOpen = { detailId = it.id }) { dose, status -> vm.saveEntry(JournalData.doseInput(dose, status, nowDateTime())) }
        }
        // Other cards: one row per category with its latest record, opening the card's history (mockup « Fiche d'un soignant »).
        if (card.kind != DirectoryKind.MEDICATION) {
            val groups = remember(card.entries) { byCategory(card.entries) }
            if (groups.isEmpty()) Section("Dans le carnet") {
                Text("Aucun élément du carnet ne nomme cette fiche pour l'instant.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            } else Section("Dans le carnet · ${card.entries.size}") {
                groups.forEachIndexed { index, (category, list) ->
                    if (index > 0) RowDivider()
                    // Rule 49: the latest of what has happened; an appointment to come has its own section above.
                    val last = list.firstOrNull { !Appointments.isUpcoming(it, today, now.zone, now) } ?: list.first()
                    ListRow(last.title.ifBlank { category.addLabel }, overline = "${category.label} · ${list.size}",
                        supporting = listOfNotNull(day(last), if (several) names[last.profileId] else null).joinToString(" · "),
                        onClick = { history = category; historyOpen = true }, leading = { CategoryBadge(category) })
                }
                RowDivider()
                ActionItem(Icons.Outlined.Search, "Tout l'historique avec ${card.name}") { history = null; historyOpen = true }
            }
        }
        Column {
            TextButton(onClick = { merging = true }, enabled = !ui.busy) { Icon(Icons.AutoMirrored.Outlined.MergeType, null); Spacer(Modifier.width(8.dp)); Text("Fusionner avec une autre fiche") }
            if (item != null) TextButton(onClick = { deleting = true }, enabled = !ui.busy, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.Outlined.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text("Supprimer la fiche")
            }
        }
    }
    if (editing) DirectoryForm(card, card.kind, card.profileId, ui.snapshot.directory, onDismiss = { editing = false }) { saved, former -> if (vm.saveDirectoryItem(saved, former)) { editing = false; onKey(saved.id) } }
    stockDialog?.let { refill ->
        StockDialog(refill, item?.form.orEmpty(), onDismiss = { stockDialog = null }) { quantity ->
            val event = StockEvent(date = fhirDateTime(OffsetDateTime.now(ZoneId.systemDefault())), quantity = quantity, refill = refill)
            if (vm.saveDirectoryItem(base.copy(stock = base.stock + event))) { stockDialog = null; onKey(base.id) }
        }
    }
    if (merging) MergeDialog(card, ui, onDismiss = { merging = false }) { target ->
        val into = target.item ?: DirectoryItem(kind = target.kind, name = target.name, profileId = target.profileId, animal = target.animal)
        vm.mergeDirectory(card, into); merging = false; onKey(into.id)
    }
    if (deleting) Confirm("Supprimer la fiche ?", "Les coordonnées, les notes et le stock seront effacés. Les éléments du carnet gardent le nom écrit : tant qu'il y figure, le nom reste dans le répertoire, sans détail.",
        onDismiss = { deleting = false }, confirmLabel = "Supprimer", destructive = true) { vm.deleteDirectoryItem(item!!.id); deleting = false; onDismiss() }
    if (historyOpen) CardHistory(card, history, names.takeIf { several }.orEmpty(), onDismiss = { historyOpen = false }, onOpen = { detailId = it.id })
    // A treatment opened from its medication's page shows itself (documents, dossiers, links), not the page again.
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editingEntry = entry; detailId = null }, asRecord = true, onAllowNotifications = onAllowNotifications) } }
    starting?.let { input -> VaultEntryForm(null, ui, vm, onClose = { starting = null }, initialCategory = Category.TREATMENT, onAllowNotifications = onAllowNotifications, initialInput = input, profileId = card.profileId) }
    taking?.let { t -> IntakeForm(null, HealthData.current(ui.snapshot, t.profileId, Category.TREATMENT), preset = t, onDismiss = { taking = null }, warning = { vm.intakeWarning(it, null, t.profileId) }) { if (vm.saveEntry(it, extras = EntryExtras(profileId = t.profileId))) taking = null } }
    stopping?.let { t ->
        Confirm("Arrêter ce traitement ?", "Il passe dans « Avant », arrêté aujourd'hui. Ses rappels s'arrêtent ; ses prises restent dans le carnet.",
            onDismiss = { stopping = null }, confirmLabel = "Arrêter") { if (vm.saveEntry(MedicationPage.stopInput(t, today), t)) stopping = null }
    }
    editingEntry?.let { e ->
        if (e.category == Category.INTAKE) IntakeForm(e, HealthData.current(ui.snapshot, e.profileId, Category.TREATMENT), null, onDismiss = { editingEntry = null }, warning = { vm.intakeWarning(it, e.id) }) { if (vm.saveEntry(it, e)) editingEntry = null }
        else VaultEntryForm(e, ui, vm, onClose = { editingEntry = null }, onAllowNotifications = onAllowNotifications)
    }
}

/** The records naming a card, one group per category: the category of the latest record first, each group latest first. */
internal fun byCategory(entries: List<Entry>): List<Pair<Category, List<Entry>>> =
    entries.groupBy { it.category }.map { (category, list) -> category to list.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id }) }
        .sortedWith(compareByDescending<Pair<Category, List<Entry>>> { it.second.first().date }.thenBy { it.first.ordinal })

/**
 * A card's history once filtered: [category] keeps that category (null: all), [query] looks in the title, practitioner,
 * details and notes, every word. Grouped by year as read on this device, latest first. With [today], the appointments still
 * to come make a first group [HealthData.UPCOMING], soonest first, and the years only hold the past (rule 49).
 */
internal fun historyGroups(entries: List<Entry>, category: Category?, query: String, today: LocalDate? = null, zone: ZoneId = ZoneId.systemDefault(), now: java.time.ZonedDateTime? = null): List<Pair<String, List<Entry>>> {
    val words = Vocabulary.key(query).split(" ").filter { it.isNotEmpty() }
    val kept = entries.filter { e -> (category == null || e.category == category) &&
            (words.isEmpty() || Vocabulary.key(Clinical.searchText(e) + " " + HealthData.subtitle(e)).let { text -> words.all { it in text } }) }
    val (soon, past) = if (today == null) emptyList<Entry>() to kept else Appointments.splitUpcoming(kept, today, zone, now)
    return (if (soon.isEmpty()) emptyList() else listOf(HealthData.UPCOMING to soon)) +
        past.sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })
            .groupBy { e -> Dates.localDateTime(e.date.trim())?.year?.toString() ?: e.date.trim().take(4).ifBlank { "Sans date" } }
            .map { it.key to it.value }
}

/**
 * Every record naming a card, with a search and one chip per category ([initial] checked, from the row touched on the card;
 * unchecking it shows all categories). [names] gives each record's profile when the records span several.
 */
@Composable private fun CardHistory(card: DirectoryCard, initial: Category?, names: Map<String, String>, onDismiss: () -> Unit, onOpen: (Entry) -> Unit) {
    var query by rememberDraft { mutableStateOf("") }
    var category by rememberDraft(initial) { mutableStateOf(initial) }
    val categories = remember(card.entries) { byCategory(card.entries).map { it.first } }
    val now = rememberNow()
    val today = now.toLocalDate()
    val allGroups = remember(card.entries, category, query, now) { historyGroups(card.entries, category, query, today, now.zone, now) }
    val upcoming = allGroups.firstOrNull()?.takeIf { it.first == HealthData.UPCOMING }?.second.orEmpty()
    val groups = if (upcoming.isEmpty()) allGroups else allGroups.drop(1)
    // The date scrubber (rule 26) follows the lazy indexes of the list below: « À venir » in one item, then per year its heading and rows.
    val marks = remember(allGroups) {
        var index = if (allGroups.isEmpty()) 1 else 0
        val soonAt = index
        if (upcoming.isNotEmpty()) index++
        DateRail.withUpcoming(soonAt, upcoming.map { it.date }, DateRail.marks(groups.flatMap { (_, list) -> index++; list.map { e -> index++ to DateRail.month(e.date) } }))
    }
    val listState = rememberLazyListState()
    // The search and the chips stay on top; only the list scrolls, with its scrubber.
    FullScreenDialog("Avec ${card.name}", onDismiss, back = true, scroll = false) {
        OutlinedTextField(query, { query = it }, placeholder = { Text("Titre, motif, notes…") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Effacer la recherche") } }) else null,
            singleLine = true, shape = CircleShape, modifier = Modifier.fillMaxWidth())
        if (categories.size > 1) SlidingRow {
            categories.forEach { c ->
                val on = category == c
                FilterChip(selected = on, onClick = { category = if (on) null else c }, label = { Text(c.label) },
                    leadingIcon = if (on) ({ Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }) else null)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                if (allGroups.isEmpty()) item("none") {
                    Text("Aucun élément ne correspond.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 24.dp))
                }
                if (upcoming.isNotEmpty()) item("upcoming") {
                    UpcomingGroup(upcoming, today, Modifier.padding(bottom = 6.dp), overline = { names[it.profileId] }) { onOpen(it) }
                }
                groups.forEachIndexed { g, (year, list) ->
                    // One card per year, one lazy item per row (as the rubrique lists), so that the scrubber reaches each month.
                    item("y-$year") { SectionLabel("$year · ${list.size}", Modifier.padding(top = if (g == 0 && upcoming.isEmpty()) 0.dp else 16.dp, bottom = 6.dp)) }
                    itemsIndexed(list, key = { _, e -> e.id }) { index, e ->
                        CardSlice(index == 0, index == list.lastIndex) {
                            ListRow(e.title.ifBlank { e.category.addLabel }, overline = listOfNotNull(e.category.addLabel, names[e.profileId]).joinToString(" · "),
                                supporting = listOf(day(e), HealthData.subtitle(e)).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                                onClick = { onOpen(e) }, leading = { CategoryBadge(e.category) })
                        }
                    }
                }
            }
            DateScrubber(listState, marks)
        }
    }
}

/** A coordinate of a card: its row opens it (call, e-mail, map, website), [icon] marks the main ones. */
private data class Coordinate(val label: String, val text: String, val icon: ImageVector?, val open: () -> Unit, val leading: ImageVector? = null)

/** A round quick action of a practitioner's or a facility's card, its label below (maquette « Fiche d'un soignant »). */
@Composable private fun QuickAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // The whole column is one button, read by its label.
    Column(modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Solid round actions (board FicheSoignant): the green of actions, a white glyph.
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(56.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, null) }
        }
        MiddleText(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/** Shown while a card has nothing but its name: completing it is never required. */
@Composable private fun CompleteCard(kind: DirectoryKind, busy: Boolean, onClick: () -> Unit) {
    CarnetCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Seul le nom est connu", style = MaterialTheme.typography.titleSmall)
            Text(when (kind) {
                DirectoryKind.PRACTITIONER -> "Ajoutez la spécialité, le téléphone ou l'adresse si vous le souhaitez."
                DirectoryKind.ORGANIZATION -> "Ajoutez le type, le téléphone ou l'adresse si vous le souhaitez."
                DirectoryKind.MEDICATION -> "Ajoutez la forme (comprimés, gélules…) et des notes si vous le souhaitez."
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        RowDivider()
        ActionItem(Icons.Outlined.EditNote, "Compléter la fiche", enabled = !busy, onClick = onClick)
    }
}

/** New card ([card] null) or completing one. Only the name is required; a practitioner can become a facility and back. */
@Composable fun DirectoryForm(card: DirectoryCard?, initialKind: DirectoryKind, profileId: String, existing: List<DirectoryItem>, animal: Boolean = card?.animal ?: false, onDismiss: () -> Unit, onSave: (DirectoryItem, String) -> Unit) {
    val prior = card?.item
    var kind by rememberDraft { mutableStateOf(prior?.kind ?: initialKind) }
    var name by rememberDraft { mutableStateOf(prior?.name ?: card?.name.orEmpty()) }
    var specialty by rememberDraft { mutableStateOf(prior?.specialty.orEmpty()) }
    var organization by rememberDraft { mutableStateOf(prior?.organization.orEmpty()) }
    var organizationType by rememberDraft { mutableStateOf(prior?.organizationType.orEmpty()) }
    var phone by rememberDraft { mutableStateOf(prior?.phone.orEmpty()) }
    var email by rememberDraft { mutableStateOf(prior?.email.orEmpty()) }
    var address by rememberDraft { mutableStateOf(prior?.address.orEmpty()) }
    var website by rememberDraft { mutableStateOf(prior?.website.orEmpty()) }
    var form by rememberDraft { mutableStateOf(prior?.form.orEmpty()) }
    // A medication's route, written on its treatments: until the card has one, the route its treatments used.
    var route by rememberDraft { mutableStateOf(prior?.route?.ifBlank { null } ?: card?.takeIf { it.kind == DirectoryKind.MEDICATION }?.let(MedicationPage::route).orEmpty()) }
    var alertDays by rememberDraft { mutableStateOf((prior?.alertDays ?: Directory.DEFAULT_ALERT_DAYS).toString()) }
    var notes by rememberDraft { mutableStateOf(prior?.notes.orEmpty()) }
    // Rule 48: each error under its field, keyed by the field it concerns.
    var errors by rememberDraft { mutableStateOf(emptyMap<String, String>()) }
    fun errorOf(field: String) = errors[field].orEmpty()
    fun fix(field: String) { if (field in errors) errors = errors - field }
    val names = LocalDirectoryNames.current
    fun save() {
        if (name.isBlank()) { errors = mapOf("name" to "Indiquez un nom."); return }
        val days = alertDays.trim().toIntOrNull()
        if (kind == DirectoryKind.MEDICATION && (days == null || days !in 0..365)) { errors = mapOf("alert" to "Indiquez un nombre de jours entre 0 et 365."); return }
        // The same rule as Directory.validate, said here so that the form stays open with what was typed: people and animals ([animal]) each have their own cards.
        val mine = (listOf(name) + prior?.aliases.orEmpty()).map { Directory.key(it) }.filter { it.isNotEmpty() }.toSet()
        val twin = existing.firstOrNull { other ->
            other.id != prior?.id && (if (kind == DirectoryKind.MEDICATION) other.kind == DirectoryKind.MEDICATION && other.profileId == profileId
            else other.kind != DirectoryKind.MEDICATION && other.animal == animal) && Directory.keys(other).any { it in mine }
        }
        if (twin != null) { errors = mapOf("name" to "Une fiche porte déjà ce nom : ${twin.name}. Changez le nom, ou complétez cette fiche-là."); return }
        if (kind != DirectoryKind.MEDICATION && phone.isNotBlank() && (phone.any { !it.isDigit() && it !in " .-+()" } || phone.count { it.isDigit() } < 3)) {
            errors = mapOf("phone" to "Des chiffres seulement, par exemple 01 23 45 67 89."); return
        }
        if (email.isNotBlank() && !email.trim().matches(Regex("[^@\\s]+@[^@\\s]+"))) { errors = mapOf("email" to "Cette adresse e-mail n'est pas complète, par exemple nom@exemple.fr."); return }
        val link = if (kind == DirectoryKind.MEDICATION || website.isBlank()) "" else Directory.webLink(website) ?: run { errors = mapOf("website" to "Ce lien ne s'ouvre pas : collez l'adresse de la page, par exemple doctolib.fr/…"); return }
        val base = prior ?: DirectoryItem(kind = kind, name = name, profileId = profileId, animal = card?.animal ?: false)
        onSave(base.copy(kind = kind, name = name.trim(), specialty = specialty, organization = organization, organizationType = organizationType, phone = phone, email = email,
            address = address, website = if (kind == DirectoryKind.MEDICATION) base.website else link, form = form, route = if (kind == DirectoryKind.MEDICATION) route.trim() else base.route, alertDays = days ?: base.alertDays, notes = notes), card?.name.orEmpty())
    }
    FullScreenDialog(if (card == null) "Nouvelle fiche" else "Compléter la fiche", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        // Rule 41 (mockup board SaisieSoignant): Soignant or Établissement as two illustrated tiles.
        if (kind != DirectoryKind.MEDICATION) ChoiceTiles(FormTiles.practitionerKinds, if (kind == DirectoryKind.ORGANIZATION) "organization" else "practitioner",
            { kind = if (it == "organization") DirectoryKind.ORGANIZATION else DirectoryKind.PRACTITIONER })
        ErrorField(when (kind) { DirectoryKind.PRACTITIONER -> "Nom (par exemple Dr Martin)"; DirectoryKind.ORGANIZATION -> "Nom de l'établissement"; DirectoryKind.MEDICATION -> "Nom, tel qu'écrit sur la boîte" },
            name, { name = it; fix("name") }, errorOf("name"), supporting = if (card != null && prior?.name != name.trim() && card.name != name.trim()) "L'ancien nom reste reconnu dans vos saisies." else null)
        when (kind) {
            DirectoryKind.PRACTITIONER -> {
                SuggestField("Spécialité", specialty, { specialty = it }, Vocabulary.specialties.map { it.label })
                SuggestField("Établissement où il ou elle exerce", organization, { organization = it }, names.practitioners)
            }
            DirectoryKind.ORGANIZATION -> SuggestField("Type", organizationType, { organizationType = it }, Directory.organizationTypes.map { it.label })
            DirectoryKind.MEDICATION -> {
                ChoiceField("Forme", form, listOf("" to "Non précisée") + Directory.forms.map { it.code to it.label }) { form = it }
                SuggestField("Voie", route, { route = it }, Vocabulary.routes.map { it.label })
                ErrorField("Alerte de stock (jours restants)", alertDays, { alertDays = it.filter(Char::isDigit).take(3); fix("alert") }, errorOf("alert"), keyboard = KeyboardType.Number,
                    supporting = "Une notification discrète prévient quand le stock ne couvre plus que ces jours-là.")
            }
        }
        if (kind != DirectoryKind.MEDICATION) {
            ErrorField("Téléphone", phone, { phone = it; fix("phone") }, errorOf("phone"), keyboard = KeyboardType.Phone)
            ErrorField("E-mail", email, { email = it; fix("email") }, errorOf("email"), keyboard = KeyboardType.Email)
            Field("Adresse", address, { address = it }, 2)
            ErrorField("Site ou page de rendez-vous", website, { website = it; fix("website") }, errorOf("website"), keyboard = KeyboardType.Uri,
                supporting = "Collez le lien de sa page Doctolib, Maiia ou de son site. Il s'ouvre depuis la fiche.")
        }
        Field("Notes (horaires, accès, conseils…)", notes, { notes = it }, 3)
        Text("Tous les champs sauf le nom sont facultatifs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A count of what is left ([refill] false) or a new box ([refill] true). */
@Composable internal fun StockDialog(refill: Boolean, form: String, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by rememberDraft { mutableStateOf("") }
    val value = text.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= 100000 }
    val unit = Directory.forms.find { it.code == form }?.label?.lowercase() ?: "unités"
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (refill) "Nouvelle boîte" else "Combien en reste-t-il ?") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(if (refill) "Contenu de la boîte ($unit)" else "Nombre restant ($unit)", text, { text = it }, keyboard = KeyboardType.Decimal)
            Text(if (refill) "S'ajoute au stock actuel." else "Remplace le compte précédent. Les prises notées ensuite le feront baisser.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(enabled = value != null && (!refill || value > 0), onClick = { value?.let(onSave) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}

/** Chooses the card that [card] joins: it then answers to both names. */
@Composable private fun MergeDialog(card: DirectoryCard, ui: UiState, onDismiss: () -> Unit, onMerge: (DirectoryCard) -> Unit) {
    val kinds = if (card.kind == DirectoryKind.MEDICATION) listOf(DirectoryKind.MEDICATION) else listOf(DirectoryKind.PRACTITIONER, DirectoryKind.ORGANIZATION)
    val others = remember(ui.snapshot, card) { kinds.flatMap { Directory.cards(ui.snapshot, it, ui.selectedProfile) }.filter { it.key != card.key }.sortedBy { Vocabulary.key(it.name) } }
    var target by rememberDraft { mutableStateOf<DirectoryCard?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Fusionner « ${card.name} »") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Choisissez la fiche à garder. Elle reconnaîtra aussi « ${card.name} » et reprendra ce qui lui manque.", style = MaterialTheme.typography.bodyMedium)
            if (others.isEmpty()) Text("Aucune autre fiche.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) { others.forEach { c -> RadioRow(c.name, target?.key == c.key, { target = c }, supporting = c.kind.label) } }
        }
    }, confirmButton = { TextButton(enabled = target != null, onClick = { target?.let(onMerge) }) { Text("Fusionner") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}

/**
 * A treatment in progress on its medication's page (mockup « Page d'un médicament », « Comment je le prends »): how it is
 * taken, since and until when, its reminder, then « Noter une prise », « Modifier », « Arrêter » and its record.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun TreatmentNow(treatment: Entry, enabled: Boolean, onTake: () -> Unit, onEdit: () -> Unit, onStop: () -> Unit, onRecord: () -> Unit) {
    val d = Clinical.details(treatment)
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(MedicationPage.howTaken(treatment) ?: "Dose non précisée", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                // The route is the medication's, shown under its name at the top of the page.
                if (treatment.practitioner.isNotBlank()) Text("Prescrit par ${treatment.practitioner}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val status = Vocabulary.medicationStatuses.find { it.code == d["status"] }?.label ?: "En cours"
            // Rule 44: a treatment in progress is a play mark, a suspended one a pause, never the check of what is done.
            StatusTag(status, TagTone.ACTIVE, if (d["status"] == "on-hold") Icons.Outlined.Pause else Icons.Outlined.PlayArrow)
        }
        val times = d["times"].orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.sorted()
        val facts = listOfNotNull(
            "Depuis" to Dates.display(treatment.date, short = true),
            d["endDate"]?.takeIf { it.isNotBlank() }?.let { "Jusqu'au" to Dates.display(it, short = true) },
            if (d["status"] == "active" && d["reminder"] in Reminders.MODES && times.isNotEmpty()) "Rappel" to times.joinToString(" · ", transform = Hours::text) else null,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            facts.forEach { (label, value) ->
                Column { Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(value, style = MaterialTheme.typography.titleSmall) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onTake, enabled = enabled) { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Noter une prise") }
            if (treatment.source == Source.MANUAL) {
                OutlinedButton(onClick = onEdit, enabled = enabled) { Text("Modifier") }
                OutlinedButton(onClick = onStop, enabled = enabled) { Text("Arrêter") }
            }
        }
    }
    RowDivider()
    ActionItem(Icons.Outlined.FolderOpen, "Documents, dossiers et liens", "Ce qui est joint à ce traitement", enabled = enabled, onClick = onRecord)
}

/** The rest of a medication's page: its last intakes, the prescriptions that name it (« Prescrit sur ») and its past treatments (« Avant »). */
@Composable private fun MedicationHistory(card: DirectoryCard, waiting: List<Dose>, busy: Boolean, onOpen: (Entry) -> Unit, onAnswer: (Dose, String) -> Unit) {
    val intakes = MedicationPage.intakes(card)
    // Rule 54 (board Medicament): a dose « Sans réponse » takes its place among the intakes, by date, with « Pris » and « Pas pris ».
    val rows: List<Any> = remember(intakes, waiting) {
        (intakes.map { (HealthData.instant(it) ?: java.time.Instant.EPOCH) to it } + waiting.map { it.scheduled.toInstant() to it }).sortedByDescending { it.first }.map { it.second }
    }
    if (rows.isNotEmpty()) Section("Dernières prises") {
        LimitedRows(rows.take(200), "prises") { row ->
            when (row) {
                is Entry -> ListRow(Dates.display(row.date, short = true), supporting = Journal.details(row)["dose"], strong = false, onClick = { onOpen(row) }, chevron = false, trailing = { IntakeTag(row) })
                is Dose -> Column {
                    val at = fhirDateTime(row.scheduled.toOffsetDateTime())
                    ListRow(Dates.display(at, short = true), supporting = "Sans réponse au rappel", strong = false, leading = { UnansweredDisc() })
                    DoseAnswers("${row.treatment.title} ${Dates.display(at, short = true)}", busy) { onAnswer(row, it) }
                }
            }
        }
    }
    val prescriptions = MedicationPage.prescriptions(card)
    if (prescriptions.isNotEmpty()) Section("Prescrit sur") {
        LimitedRows(prescriptions.take(60), "ordonnances") { p ->
            val line = MedicationPage.line(p, card)
            ListRow("Ordonnance du ${Dates.display(p.date, short = true)}", supporting = listOfNotNull(p.practitioner.ifBlank { null }, line?.let(Prescriptions::summary)?.ifBlank { null }).joinToString(" · ").ifBlank { null },
                onClick = { onOpen(p) }, leading = { CategoryBadge(Category.PRESCRIPTION, 36.dp) })
        }
    }
    val past = MedicationPage.treatments(card).second
    if (past.isNotEmpty()) Section("Avant") {
        LimitedRows(past.take(60), "anciens traitements") { t ->
            val d = Clinical.details(t)
            val span = listOfNotNull(Dates.display(t.date, short = true), d["endDate"]?.takeIf { it.isNotBlank() }?.let { Dates.display(it, short = true) }).joinToString(" au ")
            ListRow(MedicationPage.howTaken(t) ?: "Dose non précisée", supporting = listOfNotNull(span, t.practitioner.ifBlank { null }).joinToString(" · "), onClick = { onOpen(t) },
                trailing = { StatusTag(Vocabulary.medicationStatuses.find { it.code == d["status"] }?.label ?: "Terminé") })
        }
    }
}
