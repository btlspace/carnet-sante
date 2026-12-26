package fr.carnetsante.core

import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToLong

/** Le modèle de la lecture avancée, épinglé : adresse à une révision fixe, taille et empreinte vérifiées à l'arrivée. */
object AdvancedModel {
    const val FILE = "Qwen3.5-2B-Q4_K_M.gguf"
    const val HOST = "huggingface.co"
    const val URL = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/f6d5376be1edb4d416d56da11e5397a961aca8ae/Qwen3.5-2B-Q4_K_M.gguf"
    const val SHA256 = "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223"
    const val BYTES: Long = 1_280_835_840
    /** Place demandée avant de commencer : le fichier et un quart de marge. */
    const val NEEDED: Long = BYTES + BYTES / 4
}

enum class DownloadFailure { HASH, NETWORK, SPACE }

sealed interface DownloadState {
    data object Off : DownloadState
    data class Running(val done: Long, val bytesPerSecond: Long) : DownloadState
    /** En attente du Wi-Fi (« En Wi-Fi uniquement »). */
    data class Waiting(val done: Long) : DownloadState
    data class Paused(val done: Long) : DownloadState
    data class Failed(val reason: DownloadFailure) : DownloadState
    /** [day] : AAAA-MM-JJ du téléchargement. */
    data class Ready(val day: String) : DownloadState
}

/** Les phrases du téléchargement du modèle. Tailles en unités décimales, comme les affiche Android (1 Go = 10⁹ octets). */
object ModelDownload {
    private const val MB = 1_000_000L
    private const val GB = 1_000_000_000L
    private val MONTHS = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")

    /** « 420 Mo », « 1,3 Go », « 96 Go ». */
    fun size(bytes: Long): String = when {
        bytes < GB -> "${(bytes.toDouble() / MB).roundToLong().coerceAtMost(999)} Mo"
        bytes < 10 * GB -> String.format(Locale.FRANCE, "%.1f Go", bytes.toDouble() / GB)
        else -> "${(bytes.toDouble() / GB).roundToLong()} Go"
    }

    /** « 420 Mo sur 1,3 Go · environ 4 min » ; sans durée quand le débit est nul. */
    fun progress(state: DownloadState.Running): String {
        val head = "${size(state.done)} sur ${size(AdvancedModel.BYTES)}"
        if (state.bytesPerSecond <= 0) return head
        val seconds = (AdvancedModel.BYTES - state.done).coerceAtLeast(0) / state.bytesPerSecond
        val left = if (seconds < 60) "moins d'une minute" else "environ ${(seconds / 60.0).roundToLong()} min"
        return "$head · $left"
    }

    /** Part téléchargée, de 0 à 100. */
    fun percent(done: Long): Int = (100 * done / AdvancedModel.BYTES).toInt().coerceIn(0, 100)

    /** La ligne sous « Lecture avancée des ordonnances » dans Réglages. [enabled] : « Analyser les ordonnances ». */
    fun settingsLine(state: DownloadState, enabled: Boolean): String = when (state) {
        DownloadState.Off -> "Désactivée · un modèle d'IA à télécharger"
        is DownloadState.Running -> "Téléchargement · ${percent(state.done)} %"
        is DownloadState.Waiting -> "En attente du Wi-Fi"
        is DownloadState.Paused -> "Téléchargement en pause"
        is DownloadState.Failed -> "Le téléchargement a échoué"
        is DownloadState.Ready -> if (enabled) "Activée" else "Installée · désactivée"
    }

    /** « Il vous reste 96 Go libres sur ce téléphone. » */
    fun space(free: Long): String = "Il vous reste ${size(free)} libres sur ce téléphone."

    /** « Il faut 1,6 Go libres. Il vous reste 0,9 Go. », ou null si la place suffit. Les deux tailles en Go, pour les comparer. */
    fun spaceMissing(free: Long): String? =
        if (free >= AdvancedModel.NEEDED) null else "Il faut ${gigabytes(AdvancedModel.NEEDED)} libres. Il vous reste ${gigabytes(free)}."

    private fun gigabytes(bytes: Long) = if (bytes >= 10 * GB) size(bytes) else String.format(Locale.FRANCE, "%.1f Go", bytes.toDouble() / GB)

    /** Le message d'un échec ; la place manquante se dit avec [spaceMissing]. */
    fun failure(reason: DownloadFailure, free: Long): String = when (reason) {
        DownloadFailure.HASH -> "Le fichier reçu ne correspond pas à l'empreinte attendue. Il a été supprimé."
        DownloadFailure.NETWORK -> "Le téléchargement a échoué."
        DownloadFailure.SPACE -> spaceMissing(free) ?: "Le téléchargement a échoué."
    }

    /** « 1,3 Go · téléchargé le 23 déc. 2026 depuis huggingface.co ». */
    fun installed(state: DownloadState.Ready): String {
        val day = runCatching { LocalDate.parse(state.day) }.getOrNull()
        val on = day?.let { " le ${it.dayOfMonth} ${MONTHS[it.monthValue - 1]} ${it.year}" } ?: ""
        return "${size(AdvancedModel.BYTES)} · téléchargé$on depuis ${AdvancedModel.HOST}"
    }
}
