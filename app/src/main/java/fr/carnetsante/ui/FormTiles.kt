package fr.carnetsante.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.Category
import fr.carnetsante.core.Option
import fr.carnetsante.core.PregnancyBasis

/**
 * The illustrated choices of the forms (rule 41 of the mockup « Système de design »): which icon and tint each fixed option
 * wears. Tints are the category pastilles only; rust (a [TileOption.warning]) only for the « Élevée » gravity of an allergy.
 */
object FormTiles {
    /** The tiles of a [Vocabulary][fr.carnetsante.core.Vocabulary] choice of [category], or null when it stays a list of chips. */
    fun detail(category: Category, key: String, options: List<Option>): List<TileOption>? {
        val table = when {
            category == Category.ALLERGY && key == "allergyType" -> mapOf(
                "allergy" to Look(FormGlyphs.Alert, Tint.ROSE), "intolerance" to Look(FormGlyphs.Ban, Tint.AMBER))
            category == Category.ALLERGY && key == "allergyCategory" -> mapOf(
                "medication" to Look(FormGlyphs.Pill, Tint.VIOLET), "food" to Look(FormGlyphs.Food, Tint.AMBER),
                "environment" to Look(FormGlyphs.Leaf, Tint.GREEN, "Environnement", "pollen, acariens, animaux"),
                "biologic" to Look(FormGlyphs.Drop, Tint.BLUE, "Produit biologique", "vaccin, sang"))
            category == Category.ALLERGY && key == "criticality" -> mapOf(
                "low" to Look(FormGlyphs.Level1, Tint.AMBER), "high" to Look(FormGlyphs.Level3, Tint.ROSE, "Élevée", warning = true),
                "unable-to-assess" to Look(FormGlyphs.Dots, Tint.GREY))
            category == Category.CONSULTATION && key == "setting" -> mapOf(
                "AMB" to Look(FormGlyphs.Stethoscope, Tint.TEAL), "VR" to Look(FormGlyphs.Video, Tint.BLUE), "EMER" to Look(FormGlyphs.Siren, Tint.ROSE),
                "IMP" to Look(FormGlyphs.Bed, Tint.VIOLET), "HH" to Look(FormGlyphs.Home, Tint.GREEN))
            category == Category.TREATMENT && key == "status" -> mapOf(
                "active" to Look(FormGlyphs.Play, Tint.TEAL), "on-hold" to Look(FormGlyphs.Clock, Tint.AMBER),
                "completed" to Look(FormGlyphs.Done, Tint.GREEN), "stopped" to Look(FormGlyphs.Stop, Tint.GREY))
            else -> return null
        }
        return options.mapNotNull { o -> table[o.code]?.let { TileOption(o.code, it.label ?: o.label, it.icon, it.tint, it.supporting, warning = it.warning) } }
            .takeIf { it.size == options.size }
    }

    /** The frequencies of a treatment offered as tiles; any other is typed under « Autre » (mockup board SaisieTraitement). */
    const val OTHER = "other"
    val frequencies = listOf(
        TileOption("Le matin", "Le matin", FormGlyphs.Sun, Tint.AMBER),
        TileOption("Le soir", "Le soir", FormGlyphs.Moon, Tint.VIOLET),
        TileOption("Matin et soir", "Matin et soir", FormGlyphs.Sun, Tint.AMBER, secondIcon = FormGlyphs.Moon, secondTint = Tint.VIOLET),
        TileOption("3 fois par jour", "3 fois par jour", FormGlyphs.Times3, Tint.TEAL),
        TileOption("Si besoin", "Si besoin", FormGlyphs.IfNeeded, Tint.BLUE),
        TileOption(OTHER, "Autre", FormGlyphs.Dots, Tint.GREY),
    )

    /** The type of a document classified by hand (board LectureEchec), coded by its [Category] name. */
    val documentKinds = listOf(
        documentKind(Category.DOCUMENT, "Document", FormGlyphs.Report),
        documentKind(Category.PRESCRIPTION, "Ordonnance", FormGlyphs.Report),
        documentKind(Category.LAB, "Bilan", FormGlyphs.Flask),
        documentKind(Category.EXAM, "Examen", FormGlyphs.Pulse),
        documentKind(Category.CONSULTATION, "Consultation", FormGlyphs.Stethoscope),
    )

    private fun documentKind(category: Category, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) =
        TileOption(category.name, label, icon, category.tint())

    /** « Pris » (date known) or « À prendre » (date to fix) of an appointment form. */
    val booking = listOf(
        TileOption("booked", "Pris", FormGlyphs.CalendarCheck, Tint.AMBER, "date connue"),
        TileOption("toBook", "À prendre", FormGlyphs.Phone, Tint.AMBER, "date à fixer", dashed = true),
    )

    val practitionerKinds = listOf(TileOption("practitioner", "Soignant", FormGlyphs.Stethoscope, Tint.TEAL), TileOption("organization", "Établissement", FormGlyphs.Building, Tint.BLUE))
    val profileKinds = listOf(TileOption("human", "Personne", FormGlyphs.User, Tint.TEAL), TileOption("animal", "Animal", FormGlyphs.Paw, Tint.AMBER))

    fun pregnancyBases() = PregnancyBasis.entries.map { b ->
        when (b) {
            PregnancyBasis.LMP -> TileOption(b.code, b.label, FormGlyphs.Drop, Tint.ROSE)
            PregnancyBasis.CONCEPTION -> TileOption(b.code, b.label, FormGlyphs.Sprout, Tint.GREEN)
            PregnancyBasis.DUE -> TileOption(b.code, b.label, FormGlyphs.CalendarCheck, Tint.AMBER)
        }
    }
    val babies = listOf(TileOption("1", "1", FormGlyphs.Baby1, Tint.TEAL), TileOption("2", "2", FormGlyphs.Baby2, Tint.TEAL), TileOption("3", "3 ou plus", FormGlyphs.Baby3, Tint.TEAL))

    /** The five faces of the quality of a night: the mood scale, from red to teal (rule 43, R31), not the violet of sleep. */
    fun sleepQualities(options: List<Option>) = options.mapIndexed { i, o ->
        TileOption(o.code, o.label, listOf(FormGlyphs.Face1, FormGlyphs.Face2, FormGlyphs.Face3, FormGlyphs.Face4, FormGlyphs.Face5)[i.coerceIn(0, 4)], Tint.VIOLET,
            scale = i.coerceIn(0, 4) + 1)
    }

    /** « Maintenant » (with the time [now]) or « Plus tôt » of an intake. */
    fun moment(now: String) = listOf(
        TileOption("now", "Maintenant", FormGlyphs.Clock, Tint.TEAL, now),
        TileOption("earlier", "Plus tôt", FormGlyphs.Earlier, Tint.GREY, "choisir l'heure"),
    )

    /** A paper's kind: those of a person as on the mockup, those of an animal in the same spirit, then « Autre… ». */
    fun paperKind(label: String): TileOption = when (label) {
        "Carte Vitale" -> TileOption(label, label, FormGlyphs.Card, Tint.GREEN)
        "Carte mutuelle" -> TileOption(label, label, FormGlyphs.ShieldPlus, Tint.BLUE)
        "Attestation de droits" -> TileOption(label, label, FormGlyphs.Doc, Tint.VIOLET)
        "Pièce d’identité", "Passeport" -> TileOption(label, label, FormGlyphs.IdCard, Tint.AMBER)
        "Carte d’identification" -> TileOption(label, label, FormGlyphs.Paw, Tint.GREEN)
        "Assurance" -> TileOption(label, label, FormGlyphs.ShieldPlus, Tint.BLUE)
        else -> TileOption(label, label, FormGlyphs.Dots, Tint.GREY)
    }

    private data class Look(val icon: androidx.compose.ui.graphics.vector.ImageVector, val tint: Tint, val label: String? = null, val supporting: String? = null, val warning: Boolean = false)
}

/** A titled choice of tiles, as the fields of a form: its [label] above the [ChoiceTiles]. */
@Composable fun TileField(
    label: String, options: List<TileOption>, selected: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier,
    columns: Int = if (options.size == 2) 2 else minOf(options.size, 4), wide: Boolean = options.size == 2, allowClear: Boolean = false,
    onReselect: ((String) -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        ChoiceTiles(options, selected, onSelect, columns = columns, allowClear = allowClear, onReselect = onReselect, wide = wide)
    }
}
