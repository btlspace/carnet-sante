package fr.carnetsante

import android.app.Application
import android.os.SystemClock
import android.provider.Settings
import fr.carnetsante.core.ShareLocal
import fr.carnetsante.core.Uptime
import fr.carnetsante.quick.AppShortcuts
import java.io.File

class CarnetApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // The share stamps on the store's time carried by the uptime, which a change of the phone's time does not move.
        ShareLocal.uptime = {
            Uptime(Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0).toLong(), SystemClock.elapsedRealtime())
        }
        // A dead process must never leave its decrypted viewer/export files behind on next launch.
        File(cacheDir, "viewer").deleteRecursively()
        File(cacheDir, "exports").deleteRecursively()
        AppShortcuts.publish(this)
    }
}
