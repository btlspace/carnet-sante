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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.carnetsante.*
import fr.carnetsante.core.*

private val sexLabels = mapOf("female" to "Féminin", "male" to "Masculin", "other" to "Autre")
private val animalSexLabels = mapOf("female" to "Femelle", "male" to "Mâle")

/**
 * « Profil et réglages », opened from the profile sheet (touch the name at the top of the screen): who the record is
 * for (identity, body metrics), family members and the app settings. Also reachable without any profile, for a restore.
 */
@Composable fun ProfileScreen(
    ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onHealthPermission: () -> Unit, onHealthSettings: () -> Unit,
    onPrivacy: () -> Unit, onEditProfile: (Profile?) -> Unit, onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit,
    onBack: () -> Unit,
) {
    var route by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf(false) }
    BackHandler(enabled = route != null) { route = null }
    val profile = ui.snapshot.profiles.find { it.id == ui.selectedProfile }
    val weight = remember(ui.snapshot, ui.selectedProfile) { HealthData.series(ui.snapshot, ui.selectedProfile, "Weight") }
    val height = remember(ui.snapshot, ui.selectedProfile) { HealthData.series(ui.snapshot, ui.selectedProfile, "Height") }
    when (val r = route) {
        "settings" -> { SettingsScreen(ui, vm, onPick, onHealthPermission, onHealthSettings, onPrivacy, onAllowNotifications, onAllowExactAlarms, onBack = { route = null }); return }
        "Weight", "Height" -> {
            SeriesScreen(HealthData.label(r), if (r == "Weight") "kg" else "cm", if (r == "Weight") weight else height, ui, vm, onBack = { route = null },
                icon = measureIcon(r), tone = measureTone(r), measureType = r)
            return
        }
    }
    Column(Modifier.fillMaxSize()) {
        SubHeader("Profil et réglages", onBack, subtitle = profile?.name)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (profile != null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder(), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ProfileAvatar(profile, 64.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(profile.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val facts = listOfNotNull(
                                profile.species.takeIf { profile.animal && it.isNotBlank() },
                                Dates.age(profile.birthDate).ifEmpty { null },
                                profile.birthDate.takeIf { it.isNotBlank() }?.let { "${when (profile.gender) { "female" -> "Née"; "male" -> "Né"; else -> "Naissance :" }} ${if (it.length == 10) "le " else "en "}${Dates.display(it)}".replace(": le ", ": ").replace(": en ", ": ") },
                                (if (profile.animal) animalSexLabels else sexLabels)[profile.gender],
                            )
                            Text(facts.joinToString(" · ").ifEmpty { "Date de naissance non renseignée" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onEditProfile(profile) }, enabled = !ui.busy) { Icon(Icons.Outlined.Edit, "Modifier le profil") }
                    }
                }

                SectionLabel("Corps")
                MeasureCard("Weight", weight) { route = "Weight" }
                MeasureCard("Height", height) { route = "Height" }
                val bmi = HealthData.bmiFrom(weight.firstOrNull(), height.firstOrNull())
                // The body mass index is a human measure.
                if (!profile.animal) Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        IconBadge(Icons.Outlined.Speed, Category.MEASURE.tone())
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Indice de masse corporelle", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (bmi == null) Text("Calculé dès qu'un poids et une taille sont saisis", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else {
                                Text(HealthData.number(bmi, 1), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                Text(HealthData.bmiLabel(bmi), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else {
                EmptyState("Aucun profil", "Créez votre profil pour commencer le carnet.", Icons.Outlined.PersonAdd) {
                    Button(onClick = { onEditProfile(null) }) { Icon(Icons.Outlined.PersonAdd, null); Spacer(Modifier.width(8.dp)); Text("Créer un profil") }
                }
            }

            val others = ui.snapshot.profiles.filter { it.id != ui.selectedProfile }.sortedBy { it.name.lowercase() }
            Section("Famille", Modifier.padding(top = 14.dp)) {
                others.forEach { p ->
                    ListItem(
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text(listOf(p.species.takeIf { p.animal }.orEmpty(), Dates.age(p.birthDate)).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "Afficher ce profil" }) },
                        leadingContent = { ProfileAvatar(p) },
                        trailingContent = { Icon(Icons.Outlined.SwapHoriz, "Afficher ce profil") },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Afficher ce profil") { vm.selectProfile(p.id) },
                    )
                }
                ActionItem(Icons.Outlined.PersonAdd, "Ajouter un profil", "Un carnet séparé pour chaque personne ou animal", enabled = !ui.busy) { onEditProfile(null) }
            }

            Section("Application", Modifier.padding(top = 14.dp)) {
                ActionItem(Icons.Outlined.Settings, "Réglages", "Verrouillage, sauvegarde, import, Health Connect") { route = "settings" }
                ActionItem(Icons.Outlined.PrivacyTip, "Confidentialité", "Ce que l'application fait de vos données", onClick = onPrivacy)
                ActionItem(Icons.Outlined.Lock, "Verrouiller maintenant", onClick = vm::lock)
            }
            if (profile != null) TextButton(onClick = { removing = true }, enabled = !ui.busy, modifier = Modifier.padding(top = 8.dp)) {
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
    ) { vm.deleteProfile(profile.id); removing = false }
}
