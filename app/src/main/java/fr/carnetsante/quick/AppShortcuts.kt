package fr.carnetsante.quick

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import fr.carnetsante.R

/**
 * The shortcuts of a long press on the app's icon (mockup: Widgets et raccourcis, rule 27). Dynamic rather than in a
 * shortcuts.xml, whose intents would need the package name of each build (debug has its own). Each opens the app, which
 * asks for the unlock, then the form.
 */
object AppShortcuts {
    private val ITEMS = listOf(
        Item(QuickAction.MOOD, R.string.shortcut_mood_short, R.string.shortcut_mood, R.drawable.ic_w_mood4),
        Item(QuickAction.MEASURE, R.string.shortcut_measure_short, R.string.shortcut_measure, R.drawable.ic_w_measure),
        Item(QuickAction.DOCUMENT, R.string.shortcut_document_short, R.string.shortcut_document, R.drawable.ic_w_document),
        Item(QuickAction.SEARCH, R.string.shortcut_search, R.string.shortcut_search, R.drawable.ic_w_search),
    )

    fun publish(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        val shortcuts = ITEMS.take(manager.maxShortcutCountPerActivity.coerceAtLeast(1)).mapIndexed { rank, item ->
            ShortcutInfo.Builder(context, item.action.code)
                .setShortLabel(context.getString(item.short)).setLongLabel(context.getString(item.long))
                .setIcon(Icon.createWithResource(context, item.icon))
                .setIntent(quickIntent(context, item.action))
                .setRank(rank)
                .build()
        }
        runCatching { manager.dynamicShortcuts = shortcuts }
    }

    private class Item(val action: QuickAction, val short: Int, val long: Int, val icon: Int)
}
