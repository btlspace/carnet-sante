package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.carnetsante.CarnetViewModel
import fr.carnetsante.UiState
import fr.carnetsante.core.*
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** Names offered while typing, provided once by [CarnetApp]: the directory's practitioners and medications, and the measurements already entered in the profile's exams. */
data class DirectoryNames(val practitioners: List<String> = emptyList(), val medications: List<String> = emptyList(), val examMeasures: List<String> = emptyList())
val LocalDirectoryNames = staticCompositionLocalOf { DirectoryNames() }

val DirectoryKind.icon: ImageVector get() = when (this) {
    DirectoryKind.PRACTITIONER -> Icons.Outlined.Person
    DirectoryKind.ORGANIZATION -> Icons.Outlined.Apartment
    DirectoryKind.MEDICATION -> Icons.Outlined.Medication
}
/** Practitioners and facilities wear the amber of consultations, medications the violet of treatments. */
@Composable fun DirectoryKind.tone(): Tone = (if (this == DirectoryKind.MEDICATION) Category.TREATMENT else Category.CONSULTATION).tone()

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

/** The low stocks of the selected profile, for the Journal. */
fun lowStocks(snapshot: Snapshot, profileId: String, today: LocalDate = LocalDate.now()): List<Pair<DirectoryCard, StockStatus>> =
    Directory.cards(snapshot, DirectoryKind.MEDICATION, profileId).mapNotNull { c -> Directory.stock(c, today)?.takeIf { it.low }?.let { c to it } }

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
        DirectoryKind.PRACTITIONER -> listOf(item?.specialty.orEmpty(), item?.organization.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { uses }
        DirectoryKind.ORGANIZATION -> listOf(item?.organizationType.orEmpty(), item?.address.orEmpty().lineSequence().firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { uses }
        DirectoryKind.MEDICATION -> Directory.stock(card, today).let { s -> if (s == null) uses.ifBlank { "Stock non suivi" } else stockLine(card, s) }
    }
}

/**
 * The cards of one kind: search, list and « Ajouter ». A card opens its details, where it is completed. Practitioners and
 * facilities are shared by the family; medications are the selected profile's. [openKey] opens that card at once, as
 * the stock alert of the home page does: closing it then goes back where the alert was.
 */
@Composable fun DirectoryListScreen(ui: UiState, vm: CarnetViewModel, kind: DirectoryKind, onBack: () -> Unit, onAllowNotifications: () -> Unit, openKey: String? = null) {
    var query by remember { mutableStateOf("") }
    var openedKey by remember(openKey) { mutableStateOf(openKey) }
    var adding by remember { mutableStateOf(false) }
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
    if (adding) DirectoryForm(null, kind, ui.selectedProfile, onDismiss = { adding = false }) { item, _ -> vm.saveDirectoryItem(item); adding = false; openedKey = item.id }
}

/**
 * A card: what is known (coordinates and the actions they allow, or the stock), « Compléter la fiche », the records that
 * name it, and merging or deleting. [onKey] follows the card when saving gives it another key.
 */
@Composable fun DirectoryDetails(card: DirectoryCard, ui: UiState, vm: CarnetViewModel, onDismiss: () -> Unit, onAllowNotifications: () -> Unit, onKey: (String) -> Unit) {
    val item = card.item
    val uri = LocalUriHandler.current
    var editing by remember { mutableStateOf(false) }
    var stockDialog by remember { mutableStateOf<Boolean?>(null) } // true: new box, false: count
    var merging by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var detailId by remember { mutableStateOf<String?>(null) }
    var editingEntry by remember { mutableStateOf<Entry?>(null) }
    val today = LocalDate.now()
    val stock = if (card.kind == DirectoryKind.MEDICATION) Directory.stock(card, today) else null
    val base = item ?: DirectoryItem(kind = card.kind, name = card.name, profileId = card.profileId, animal = card.animal)
    FullScreenDialog(card.kind.label(card.animal), onDismiss, actions = {
        IconButton(onClick = { editing = true }, enabled = !ui.busy) { Icon(Icons.Outlined.Edit, "Modifier la fiche") }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconBadge(card.kind.icon, card.kind.tone(), 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(card.name, style = MaterialTheme.typography.headlineMedium)
                val sub = when (card.kind) {
                    DirectoryKind.PRACTITIONER -> listOf(item?.specialty.orEmpty(), item?.organization.orEmpty())
                    DirectoryKind.ORGANIZATION -> listOf(item?.organizationType.orEmpty())
                    DirectoryKind.MEDICATION -> listOf(Directory.forms.find { it.code == item?.form }?.label.orEmpty())
                }.filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (item != null && item.aliases.isNotEmpty()) Text("Aussi écrit : ${item.aliases.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (card.kind != DirectoryKind.MEDICATION) {
            val phone = item?.phone.orEmpty(); val email = item?.email.orEmpty(); val address = item?.address.orEmpty()
            if (phone.isNotBlank() || email.isNotBlank() || address.isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (phone.isNotBlank()) FilledTonalButton(onClick = { runCatching { uri.openUri("tel:" + phone.filter { it.isDigit() || it == '+' }) } }) { Icon(Icons.Outlined.Call, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Appeler") }
                if (email.isNotBlank()) FilledTonalButton(onClick = { runCatching { uri.openUri("mailto:$email") } }) { Icon(Icons.Outlined.Email, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Écrire") }
                if (address.isNotBlank()) FilledTonalButton(onClick = { runCatching { uri.openUri("geo:0,0?q=" + java.net.URLEncoder.encode(address.replace('\n', ' '), "UTF-8")) } }) { Icon(Icons.Outlined.Directions, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Itinéraire") }
            }
            val lines = listOfNotNull(
                phone.takeIf { it.isNotBlank() }?.let { "Téléphone" to it }, email.takeIf { it.isNotBlank() }?.let { "E-mail" to it },
                address.takeIf { it.isNotBlank() }?.let { "Adresse" to it }, item?.notes?.takeIf { it.isNotBlank() }?.let { "Notes" to it },
            )
            if (lines.isEmpty()) CompleteCard(card.kind, ui.busy) { editing = true }
            else Section("Coordonnées") { lines.forEachIndexed { index, (label, text) -> if (index > 0) RowDivider(); ListRow(text, overline = label, strong = false) } }
            if (card.kind == DirectoryKind.ORGANIZATION) {
                // The practitioners of the facility's own side (people or animals).
                val staff = ui.snapshot.directory.filter { p -> p.kind == DirectoryKind.PRACTITIONER && p.animal == card.animal && p.organization.isNotBlank() && Directory.key(p.organization) in Directory.keys(base) }
                    .sortedBy { Vocabulary.key(it.name) }
                if (staff.isNotEmpty()) Section(DirectoryKind.PRACTITIONER.plural(card.animal)) { staff.forEachIndexed { index, p -> if (index > 0) RowDivider(); ListRow(p.name, supporting = p.specialty.ifBlank { null }, strong = false) } }
            }
        } else {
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
        // A medication lists its prescriptions, treatments and intakes apart; other cards, every record that names them.
        val groups = if (card.kind == DirectoryKind.MEDICATION) listOf(
            "Ordonnances" to card.entries.filter { it.category == Category.PRESCRIPTION },
            "Traitements" to card.entries.filter { it.category == Category.TREATMENT },
            "Prises" to card.entries.filter { it.category == Category.INTAKE },
        ).filter { it.second.isNotEmpty() } else listOf("Dans le carnet" to card.entries).filter { it.second.isNotEmpty() }
        if (groups.isEmpty()) Section("Dans le carnet") {
            Text("Aucun élément du carnet ne nomme cette fiche pour l'instant.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        val names = ui.snapshot.profiles.associate { it.id to it.name }
        val several = card.kind != DirectoryKind.MEDICATION && card.entries.map { it.profileId }.distinct().size > 1
        groups.forEach { (title, list) ->
            Section(title) {
                list.take(30).forEachIndexed { index, e ->
                    if (index > 0) RowDivider()
                    val summary = when (e.category) { Category.INTAKE -> Journal.summary(e); Category.PRESCRIPTION, Category.TREATMENT -> e.practitioner; else -> "" }
                    ListRow(e.title, overline = listOfNotNull(e.category.addLabel.takeIf { card.kind != DirectoryKind.MEDICATION }, if (several) names[e.profileId] else null).joinToString(" · ").ifBlank { null },
                        supporting = listOf(Dates.display(e.date, short = true), summary).filter { it.isNotBlank() }.joinToString(" · "),
                        onClick = { detailId = e.id }, leading = { CategoryBadge(e.category) })
                }
                if (list.size > 30) Text("Et ${list.size - 30} autres.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
        }
        Column {
            TextButton(onClick = { merging = true }, enabled = !ui.busy) { Icon(Icons.AutoMirrored.Outlined.MergeType, null); Spacer(Modifier.width(8.dp)); Text("Fusionner avec une autre fiche") }
            if (item != null) TextButton(onClick = { deleting = true }, enabled = !ui.busy, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.Outlined.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text("Supprimer la fiche")
            }
        }
    }
    if (editing) DirectoryForm(card, card.kind, card.profileId, onDismiss = { editing = false }) { saved, former -> vm.saveDirectoryItem(saved, former); editing = false; onKey(saved.id) }
    stockDialog?.let { refill ->
        StockDialog(refill, item?.form.orEmpty(), onDismiss = { stockDialog = null }) { quantity ->
            val event = StockEvent(date = fhirDateTime(OffsetDateTime.now(ZoneId.systemDefault())), quantity = quantity, refill = refill)
            vm.saveDirectoryItem(base.copy(stock = base.stock + event)); stockDialog = null; onKey(base.id)
        }
    }
    if (merging) MergeDialog(card, ui, onDismiss = { merging = false }) { target ->
        val into = target.item ?: DirectoryItem(kind = target.kind, name = target.name, profileId = target.profileId, animal = target.animal)
        vm.mergeDirectory(card, into); merging = false; onKey(into.id)
    }
    if (deleting) Confirm("Supprimer la fiche ?", "Les coordonnées, les notes et le stock seront effacés. Les éléments du carnet gardent le nom écrit : tant qu'il y figure, le nom reste dans le répertoire, sans détail.",
        onDismiss = { deleting = false }, confirmLabel = "Supprimer", destructive = true) { vm.deleteDirectoryItem(item!!.id); deleting = false; onDismiss() }
    detailId?.let { id -> ui.snapshot.entries.find { it.id == id }?.let { entry -> EntryDetails(entry, ui, vm, { detailId = null }, { editingEntry = entry; detailId = null }) } }
    editingEntry?.let { e ->
        if (e.category == Category.INTAKE) IntakeForm(e, HealthData.current(ui.snapshot, e.profileId, Category.TREATMENT), null, onDismiss = { editingEntry = null }) { vm.saveEntry(it, e); editingEntry = null }
        else EntryForm(e, onDismiss = { editingEntry = null }, notificationsOff = !ui.reminderAccess.notifications, onAllowNotifications = onAllowNotifications) { vm.saveEntry(it, e); editingEntry = null }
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
@Composable fun DirectoryForm(card: DirectoryCard?, initialKind: DirectoryKind, profileId: String, onDismiss: () -> Unit, onSave: (DirectoryItem, String) -> Unit) {
    val prior = card?.item
    var kind by remember { mutableStateOf(prior?.kind ?: initialKind) }
    var name by remember { mutableStateOf(prior?.name ?: card?.name.orEmpty()) }
    var specialty by remember { mutableStateOf(prior?.specialty.orEmpty()) }
    var organization by remember { mutableStateOf(prior?.organization.orEmpty()) }
    var organizationType by remember { mutableStateOf(prior?.organizationType.orEmpty()) }
    var phone by remember { mutableStateOf(prior?.phone.orEmpty()) }
    var email by remember { mutableStateOf(prior?.email.orEmpty()) }
    var address by remember { mutableStateOf(prior?.address.orEmpty()) }
    var form by remember { mutableStateOf(prior?.form.orEmpty()) }
    var alertDays by remember { mutableStateOf((prior?.alertDays ?: Directory.DEFAULT_ALERT_DAYS).toString()) }
    var notes by remember { mutableStateOf(prior?.notes.orEmpty()) }
    var error by remember { mutableStateOf("") }
    val names = LocalDirectoryNames.current
    fun save() {
        if (name.isBlank()) { error = "Indiquez un nom."; return }
        val days = alertDays.trim().toIntOrNull()
        if (kind == DirectoryKind.MEDICATION && (days == null || days !in 0..365)) { error = "Alerte : un nombre de jours entre 0 et 365."; return }
        if (email.isNotBlank() && !email.trim().matches(Regex("[^@\\s]+@[^@\\s]+"))) { error = "Adresse e-mail invalide."; return }
        val base = prior ?: DirectoryItem(kind = kind, name = name, profileId = profileId, animal = card?.animal ?: false)
        onSave(base.copy(kind = kind, name = name.trim(), specialty = specialty, organization = organization, organizationType = organizationType, phone = phone, email = email,
            address = address, form = form, alertDays = days ?: base.alertDays, notes = notes), card?.name.orEmpty())
    }
    FullScreenDialog(if (card == null) "Nouvelle fiche" else "Compléter la fiche", onDismiss, confirmLabel = "Enregistrer", onConfirm = ::save) {
        if (error.isNotEmpty()) Notice(error, error = true)
        if (kind != DirectoryKind.MEDICATION) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(DirectoryKind.PRACTITIONER, DirectoryKind.ORGANIZATION).forEachIndexed { index, k ->
                SegmentedButton(selected = kind == k, onClick = { kind = k }, shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(k.label) }
            }
        }
        Field(when (kind) { DirectoryKind.PRACTITIONER -> "Nom (par exemple Dr Martin)"; DirectoryKind.ORGANIZATION -> "Nom de l'établissement"; DirectoryKind.MEDICATION -> "Nom, tel qu'écrit sur la boîte" },
            name, { name = it; error = "" }, supporting = if (card != null && prior?.name != name.trim() && card.name != name.trim()) "L'ancien nom reste reconnu dans vos saisies." else null)
        when (kind) {
            DirectoryKind.PRACTITIONER -> {
                SuggestField("Spécialité", specialty, { specialty = it }, Vocabulary.specialties.map { it.label })
                SuggestField("Établissement où il ou elle exerce", organization, { organization = it }, names.practitioners)
            }
            DirectoryKind.ORGANIZATION -> SuggestField("Type", organizationType, { organizationType = it }, Directory.organizationTypes.map { it.label })
            DirectoryKind.MEDICATION -> {
                ChoiceField("Forme", form, listOf("" to "Non précisée") + Directory.forms.map { it.code to it.label }) { form = it }
                Field("Alerte de stock (jours restants)", alertDays, { alertDays = it.filter(Char::isDigit).take(3); error = "" }, keyboard = KeyboardType.Number,
                    supporting = "Une notification discrète prévient quand le stock ne couvre plus que ces jours-là.")
            }
        }
        if (kind != DirectoryKind.MEDICATION) {
            Field("Téléphone", phone, { phone = it }, keyboard = KeyboardType.Phone)
            Field("E-mail", email, { email = it; error = "" }, keyboard = KeyboardType.Email)
            Field("Adresse", address, { address = it }, 2)
        }
        Field("Notes (horaires, accès, conseils…)", notes, { notes = it }, 3)
        Text("Tous les champs sauf le nom sont facultatifs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A count of what is left ([refill] false) or a new box ([refill] true). */
@Composable private fun StockDialog(refill: Boolean, form: String, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by remember { mutableStateOf("") }
    val value = text.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= 100000 }
    val unit = Directory.forms.find { it.code == form }?.label?.lowercase() ?: "unités"
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (refill) "Nouvelle boîte" else "Combien en reste-t-il ?") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(if (refill) "Nombre de $unit dans la boîte" else "Nombre de $unit restants", text, { text = it }, keyboard = KeyboardType.Decimal)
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
    var target by remember { mutableStateOf<DirectoryCard?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Fusionner « ${card.name} »") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Choisissez la fiche à garder. Elle reconnaîtra aussi « ${card.name} » et reprendra ce qui lui manque.", style = MaterialTheme.typography.bodyMedium)
            if (others.isEmpty()) Text("Aucune autre fiche.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) { others.forEach { c -> RadioRow(c.name, target?.key == c.key, { target = c }, supporting = c.kind.label) } }
        }
    }, confirmButton = { TextButton(enabled = target != null, onClick = { target?.let(onMerge) }) { Text("Fusionner") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}
