package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.Profile
import fr.carnetsante.core.ProfileKind

/**
 * The line icons of an animal's avatar (rule 9, mockup board Profils): never an emoji, whose drawing changes from one phone
 * to another. [code] is what [Profile.icon] stores.
 */
enum class AnimalIcon(val code: String, val label: String) {
    DOG("dog", "Chien"), CAT("cat", "Chat"), RABBIT("rabbit", "Lapin"), RODENT("rodent", "Rongeur"),
    BIRD("bird", "Oiseau"), FISH("fish", "Poisson"), TURTLE("turtle", "Tortue"), OTHER("other", "Autre");

    companion object {
        /** The emoji that older versions stored, read as the icon that replaces them. */
        private val emoji = mapOf(
            "🐶" to DOG, "🐱" to CAT, "🐰" to RABBIT, "🐹" to RODENT, "🐭" to RODENT, "🐦" to BIRD, "🦜" to BIRD, "🐔" to BIRD,
            "🐠" to FISH, "🐢" to TURTLE, "🦎" to TURTLE, "🐴" to OTHER, "🐷" to OTHER, "🐑" to OTHER, "🐐" to OTHER, "🐾" to OTHER,
        )

        /** The icon stored as [icon] (a code, or an emoji of an older version); null for the initials. */
        fun stored(icon: String): AnimalIcon? = entries.find { it.code == icon } ?: emoji[icon]

        /** The icon a species suggests (« Chien », « cochon d'Inde »…), [OTHER] when none fits. */
        fun ofSpecies(species: String): AnimalIcon {
            val s = species.trim().lowercase()
            return when {
                s.isEmpty() -> OTHER
                "chien" in s || "chiot" in s -> DOG
                "chat" in s -> CAT
                "lapin" in s -> RABBIT
                listOf("cochon d'inde", "cochon d’inde", "hamster", "rongeur", "rat", "souris", "gerbille", "chinchilla", "octodon").any { it in s } -> RODENT
                listOf("oiseau", "perruche", "perroquet", "canari", "poule", "pigeon").any { it in s } -> BIRD
                "poisson" in s -> FISH
                listOf("tortue", "reptile", "lézard", "serpent", "gecko").any { it in s } -> TURTLE
                else -> OTHER
            }
        }

        /** The icon of an animal's avatar: the one chosen, else none (the initials). A person always shows initials. */
        fun of(profile: Profile): AnimalIcon? = if (profile.kind == ProfileKind.ANIMAL) stored(profile.icon) else null
    }
}

/** The drawing of [icon]: 24 dp, 1.8 stroke, round ends, tinted by [Icon]. Paths from the mockup (Lucide, ISC licence). */
fun animalGlyph(icon: AnimalIcon): ImageVector = glyphs.getOrPut(icon) {
    val paths = when (icon) {
        AnimalIcon.DOG -> listOf("M11.25 16.25h1.5L12 17z", "M16 14v.5", "M4.42 11.247A13.2 13.2 0 0 0 4 14.556C4 18.728 7.582 21 12 21s8-2.272 8-6.444a11.7 11.7 0 0 0-.493-3.309", "M8 14v.5",
            "M8.5 8.5c-.384 1.05-1.083 2.028-2.344 2.5-1.931.722-3.576-.297-3.656-1-.113-.994 1.177-6.53 4-7 1.923-.321 3.651.845 3.651 2.235A7.5 7.5 0 0 1 14 5.277c0-1.39 1.844-2.598 3.767-2.277 2.823.47 4.113 6.006 4 7-.08.703-1.725 1.722-3.656 1-1.261-.472-1.855-1.45-2.239-2.5")
        AnimalIcon.CAT -> listOf("M12 5c.67 0 1.35.09 2 .26 1.78-2 5.03-2.84 6.42-2.26 1.4.58-.42 7-.42 7 .57 1.07 1 2.24 1 3.44C21 17.9 16.97 21 12 21s-9-3-9-7.56c0-1.25.5-2.4 1-3.44 0 0-1.89-6.42-.5-7s4.72.23 6.5 2.23A9 9 0 0 1 12 5",
            "M8 14v.5", "M16 14v.5", "M11.25 16.25h1.5L12 17z")
        AnimalIcon.RABBIT -> listOf("M13 16a3 3 0 0 1 2.24 5", "M18 12h.01", "M18 21h-8a4 4 0 0 1-4-4 7 7 0 0 1 7-7h.2L9.6 6.4a1 1 0 1 1 2.8-2.8L15.8 7h.2c3.3 0 6 2.7 6 6v1a2 2 0 0 1-2 2h-1a3 3 0 0 0-3 3",
            "M20 8.54V4a2 2 0 1 0-4 0v3", "M7.612 12.524a3 3 0 1 0-1.6 4.3")
        AnimalIcon.RODENT -> listOf("M13 22H4a2 2 0 0 1 0-4h12", "M13.236 18a3 3 0 0 0-2.2-5", "M16 9h.01",
            "M16.82 3.94a3 3 0 1 1 3.237 4.868l1.815 2.587a1.5 1.5 0 0 1-1.5 2.1l-2.872-.453a3 3 0 0 0-3.5 3", "M17 4.988a3 3 0 1 0-5.2 2.052A7 7 0 0 0 4 14.015 4 4 0 0 0 8 18")
        AnimalIcon.BIRD -> listOf("M16 7h.01", "M3.4 18H12a8 8 0 0 0 8-8V7a4 4 0 0 0-7.28-2.3L2 20", "m20 7 2 .5-2 .5", "M10 18v3", "M14 17.75V21", "M7 18a6 6 0 0 0 3.84-10.61")
        AnimalIcon.FISH -> listOf("M6.5 12c.94-3.46 4.94-6 8.5-6s6.06 2.54 7 6c-.94 3.47-3.44 6-7 6s-7.56-2.53-8.5-6", "M18 12v.5", "M16 17.93a9.77 9.77 0 0 1 0-11.86",
            "M7 10.67C7 8 5.58 5.97 2.73 5.5c-1 1.5-1 5 .23 6.5-1.24 1.5-1.24 5-.23 6.5C5.58 18.03 7 16 7 13.33", "M10.46 7.26C10.2 5.88 9.17 4.24 8 3h5.8a2 2 0 0 1 1.98 1.67l.23 1.4",
            "m16.01 17.93-.23 1.4A2 2 0 0 1 13.8 21H9.5a5.96 5.96 0 0 0 1.49-3.98")
        AnimalIcon.TURTLE -> listOf("m12 10 2 4v3a1 1 0 0 0 1 1h2a1 1 0 0 0 1-1v-3a8 8 0 1 0-16 0v3a1 1 0 0 0 1 1h2a1 1 0 0 0 1-1v-3l2-4z", "M4.82 7.9 8 10", "M15.18 7.9 12 10", "M16.93 10H20a2 2 0 0 1 0 4H2")
        AnimalIcon.OTHER -> listOf("M9 4a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", "M16 8a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", "M18 16a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z",
            "M9 10a5 5 0 0 1 5 5v3.5a3.5 3.5 0 0 1-6.84 1.045q-.64-2.065-2.7-2.705A3.5 3.5 0 0 1 5.5 10Z")
    }
    ImageVector.Builder("Animal${icon.name}", 24.dp, 24.dp, 24f, 24f).apply {
        paths.forEach { d -> addPath(addPathNodes(d), fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
    }.build()
}

private val glyphs = mutableMapOf<AnimalIcon, ImageVector>()

/** An animal's avatar (rule 9, board Profils): its line icon in deep amber on the tinted amber pastille. */
@Composable fun AnimalAvatar(icon: AnimalIcon, size: Dp = 40.dp) {
    val amber = Tint.AMBER.tone()
    Box(Modifier.size(size).clip(CircleShape).background(amber.container).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Icon(animalGlyph(icon), null, Modifier.size(size * 0.55f), tint = amber.content)
    }
}

/** The avatar of [profile]: an animal's line icon, else the initials (rule 9: no emoji). */
@Composable fun ProfileBadge(profile: Profile, size: Dp = 40.dp) {
    val icon = AnimalIcon.of(profile)
    if (icon != null) AnimalAvatar(icon, size) else ProfileAvatar(profile.name, size)
}
