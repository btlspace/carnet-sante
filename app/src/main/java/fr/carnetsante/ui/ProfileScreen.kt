package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*

private val sexLabels = mapOf("female" to "Féminin", "male" to "Masculin", "other" to "Autre")
private val animalSexLabels = mapOf("female" to "Femelle", "male" to "Mâle")

/**
 * The page « Profil », opened from the profile menu (touch the name at the top of the screen, then « Voir le profil »): who
 * the record is for (identity, its cards and papers, body metrics), its link to Health Connect and its removal. The app settings are not here:
 * they have their own page, opened from the same menu (maquette, rule 28).
 */
@Composable fun ProfileScreen(
    ui: UiState, vm: CarnetViewModel, onHealthPermission: () -> Unit, onHealthSettings: () -> Unit, onEditProfile: (Profile) -> Unit, onBack: () -> Unit,
) {
    var route by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf(false) }
    BackHandler(enabled = route != null) { route = null }
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }
    val weight = remember(ui.snapshot, ui.selectedProfile) { HealthData.series(ui.snapshot, ui.selectedProfile, "Weight") }
    val height = remember(ui.snapshot, ui.selectedProfile) { HealthData.series(ui.snapshot, ui.selectedProfile, "Height") }
    when (val r = route) {
        "health" -> { HealthConnectScreen(ui, vm, onHealthPermission, onHealthSettings, onBack = { route = null }); return }
        "Weight", "Height" -> {
            SeriesScreen(HealthData.label(r), if (r == "Weight") "kg" else "cm", if (r == "Weight") weight else height, ui, vm, onBack = { route = null },
                icon = measureIcon(r), tone = measureTone(r), measureType = r)
            return
        }
    }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Profil", onBack)
        if (profile == null) { LaunchedEffect(Unit) { onBack() }; return@Column }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // The identity on a tinted band, like the head of a detail page (rule 19), with its one action.
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ProfileAvatar(profile, 72.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            MiddleText(profile.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2)
                            Text(profileFacts(profile).ifEmpty { "Date de naissance non renseignée" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    // Masked until asked for: the screen may be seen by someone else (rule 37).
                    if (profile.nir.isNotEmpty()) {
                        var shown by remember(profile.id) { mutableStateOf(false) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Numéro de sécurité sociale", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(if (shown) Nir.format(profile.nir) else Nir.masked(profile.nir), style = MaterialTheme.typography.bodyLarge)
                            }
                            IconButton(onClick = { shown = !shown }, modifier = Modifier.size(48.dp)) {
                                Icon(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown) "Masquer le numéro de sécurité sociale" else "Afficher le numéro de sécurité sociale")
                            }
                        }
                    }
                    OutlinedButton(onClick = { onEditProfile(profile) }, enabled = !ui.busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Modifier le profil")
                    }
                }
            }

            // What is sent at the counter: the carte Vitale, the mutuelle… (rule 39).
            PapersSection(ui, vm, profile)

            // Rule 40: offered before three years old, on by itself for a baby under one; the switch keeps the choice made here.
            val today = java.time.LocalDate.now()
            if (BabyLog.offered(ui.snapshot, profile, today)) {
                val on = BabyLog.enabled(ui.snapshot, profile, today)
                SectionLabel("Suivi bébé", Modifier.padding(top = 14.dp))
                CarnetCard {
                    ListRow("Repas et couches", supporting = "Tétées, biberons et couches, avec leurs statistiques ; Tétée, Biberon et Couche sur l'Accueil",
                        onClick = { if (!ui.busy) vm.saveProfile(profile.copy(babyTracking = !on)) }, chevron = false,
                        leading = { IconBadge(BabyGlyphs.Bottle, Category.FEEDING.tone()) },
                        trailing = { Switch(checked = on, onCheckedChange = null, enabled = !ui.busy) })
                }
            }

            SectionLabel("Corps", Modifier.padding(top = 14.dp))
            CarnetCard {
                MeasureRow("Weight", weight) { route = "Weight" }
                RowDivider()
                MeasureRow("Height", height) { route = "Height" }
                // The body mass index is a human measure.
                if (!profile.animal) {
                    RowDivider()
                    val bmi = HealthData.bmiFrom(weight.firstOrNull(), height.firstOrNull())
                    ListRow("Indice de masse corporelle", supporting = bmi?.let { "${HealthData.bmiLabel(it)} · calculé" } ?: "Calculé dès qu'un poids et une taille sont saisis",
                        leading = { Icon(Icons.Outlined.Speed, null, tint = MaterialTheme.colorScheme.primary) },
                        trailing = bmi?.let { { ValueText(HealthData.number(it, 1)) } })
                }
            }

            // Health Connect can never be linked to an animal.
            if (!profile.animal) {
                val sync = ui.snapshot.sync
                val linked = sync.profileId == profile.id
                SectionLabel("Applications de santé", Modifier.padding(top = 14.dp))
                CarnetCard {
                    ListRow(if (linked) "Associé à Health Connect" else "Non associé à Health Connect",
                        supporting = if (linked) healthSummary(sync) else ui.snapshot.profiles.find { it.id == sync.profileId }?.let { "Health Connect échange avec ${it.name}" } ?: "Lire et écrire les mesures du téléphone",
                        onClick = { route = "health" }, leading = { Icon(Icons.Outlined.MonitorHeart, null, tint = MaterialTheme.colorScheme.primary) })
                }
                Text("Un seul profil échange avec Health Connect.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp))
            }

            TextButton(onClick = { removing = true }, enabled = !ui.busy, modifier = Modifier.padding(top = 12.dp).heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.PersonRemove, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(8.dp))
                Text("Supprimer le profil de ${profile.name}", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (removing && profile != null) Confirm(
        "Supprimer ${profile.name} ?",
        "Ses données, PDF et dossiers seront supprimés du coffre. Les données déjà publiées dans Health Connect y resteront. Faites une sauvegarde si vous souhaitez les conserver.",
        { removing = false }, confirmLabel = "Supprimer", destructive = true,
    ) { vm.deleteProfile(profile.id); removing = false; onBack() }
}

/** « 39 ans · Née le 14 mars 1987 · Féminin », or for an animal « Chat · 4 ans · Mâle ». */
internal fun profileFacts(profile: Profile): String = listOfNotNull(
    profile.species.takeIf { profile.animal && it.isNotBlank() },
    Dates.age(profile.birthDate).ifEmpty { null },
    profile.birthDate.takeIf { it.isNotBlank() }?.let { "${when (profile.gender) { "female" -> "Née"; "male" -> "Né"; else -> "Naissance :" }} ${if (it.length == 10) "le " else "en "}${Dates.display(it)}".replace(": le ", ": ").replace(": en ", ": ") },
    (if (profile.animal) animalSexLabels else sexLabels)[profile.gender],
).joinToString(" · ")

/** « 8 types lus, 3 écrits · dernier échange le 4 déc. » : what the linked profile exchanges with Health Connect. */
internal fun healthSummary(sync: SyncConfig): String {
    val read = sync.readTypes.size; val written = sync.writeTypes.size
    val types = when {
        read == 0 && written == 0 -> "Aucun type choisi"
        written == 0 -> "$read type${if (read > 1) "s" else ""} lu${if (read > 1) "s" else ""}"
        read == 0 -> "$written type${if (written > 1) "s" else ""} écrit${if (written > 1) "s" else ""}"
        else -> "$read type${if (read > 1) "s" else ""} lu${if (read > 1) "s" else ""}, $written écrit${if (written > 1) "s" else ""}"
    }
    val last = sync.lastSync.takeIf { it.isNotBlank() }?.let { "dernier échange le ${Dates.display(it, short = true)}" } ?: "aucun échange"
    return "$types · $last"
}
