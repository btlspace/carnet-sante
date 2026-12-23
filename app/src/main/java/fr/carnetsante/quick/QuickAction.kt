package fr.carnetsante.quick

import android.content.Context
import android.content.Intent
import android.net.Uri
import fr.carnetsante.MainActivity

/** Activity intent of a widget button or an app shortcut: opens the app, after the unlock, on [EXTRA_TARGET]'s form. */
const val ACTION_QUICK = "fr.carnetsante.QUICK"
const val EXTRA_TARGET = "target"
/** The journal note to open, when the widget shows one (the id of the mood it noted). */
const val EXTRA_ENTRY = "entry"

/** Where a widget or a shortcut leads, once the vault is open. [code] is the value of [EXTRA_TARGET]. */
enum class QuickAction(val code: String) {
    MOOD("mood"), MEASURE("measure"), INTAKE("intake"), DOCUMENT("document"), SEARCH("search"), TODAY("today"),
    /** The running breastfeeding's timer, and its « Terminer » (the meal form filled from the timer): from its notification (rule 40). */
    NURSING("nursing"), NURSING_DONE("nursing-done"),
    /** The baby widget (rule 27): the meal form on Tétée or Biberon, the diaper form, for the profile chosen at the unlock. */
    BABY_BREAST("baby-breast"), BABY_BOTTLE("baby-bottle"), BABY_DIAPER("baby-diaper"),
    /** An appointment reminder's notification (rule 54): the appointment's page, on its profile. */
    APPOINTMENT("appointment");

    val baby: Boolean get() = this == BABY_BREAST || this == BABY_BOTTLE || this == BABY_DIAPER

    companion object {
        fun of(intent: Intent?): QuickAction? =
            if (intent?.action != ACTION_QUICK) null else intent.getStringExtra(EXTRA_TARGET)?.let { code -> entries.find { it.code == code } }
    }
}

/**
 * The intent that opens [action], on [entry] if given; each one gets its own data so that Android keeps one pending intent
 * per target and note.
 */
fun quickIntent(context: Context, action: QuickAction, entry: String = ""): Intent =
    Intent(context, MainActivity::class.java).setAction(ACTION_QUICK).setData(Uri.parse("carnet-quick://${action.code}/${Uri.encode(entry)}"))
        .putExtra(EXTRA_TARGET, action.code).putExtra(EXTRA_ENTRY, entry)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
