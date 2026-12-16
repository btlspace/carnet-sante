package fr.carnetsante

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.reminders.Alarms
import fr.carnetsante.reminders.StockAlertReceiver
import fr.carnetsante.reminders.StockAlerts
import fr.carnetsante.reminders.VaccineAlertReceiver
import fr.carnetsante.reminders.VaccineAlerts
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** B7: the stock and vaccine alerts come back when the app is opened after a force stop, as the medication reminders do. */
@RunWith(AndroidJUnit4::class)
class AlarmsRestoreTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    // The alarms' intents, as DayAlerts sets them.
    private val stock = Intent(context, StockAlertReceiver::class.java).setAction("fr.carnetsante.STOCK_ALERT").setData(Uri.parse("carnet-stock://alert"))
    private val vaccine = Intent(context, VaccineAlertReceiver::class.java).setAction("fr.carnetsante.VACCINE_ALERT").setData(Uri.parse("carnet-vaccine://alert"))

    private fun alarm(intent: Intent): PendingIntent? = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)

    /** What a force stop does: every alarm of the app and its pending intents are gone. */
    private fun forceStop(intent: Intent) {
        alarm(intent)?.let { context.getSystemService(AlarmManager::class.java).cancel(it); it.cancel() }
        assertNull(alarm(intent))
    }

    @After fun clear() {
        StockAlerts.replace(context, emptyList()); VaccineAlerts.replace(context, emptyList())
    }

    @Test fun openingTheAppSetsTheStockAndVaccineAlertsAgain() {
        val soon = LocalDate.now().plusDays(3)
        StockAlerts.replace(context, listOf(soon)); VaccineAlerts.replace(context, listOf(soon.plusDays(1)))
        assertNotNull(alarm(stock)); assertNotNull(alarm(vaccine))
        forceStop(stock); forceStop(vaccine)
        // MainActivity.onCreate and ReminderBootReceiver both call this.
        Alarms.restore(context)
        assertNotNull(alarm(stock)); assertNotNull(alarm(vaccine))
    }
}
