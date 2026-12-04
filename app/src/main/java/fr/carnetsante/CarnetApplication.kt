package fr.carnetsante

import android.app.Application
import fr.carnetsante.quick.AppShortcuts
import java.io.File

class CarnetApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // A dead process must never leave its decrypted viewer/export files behind on next launch.
        File(cacheDir, "viewer").deleteRecursively()
        File(cacheDir, "exports").deleteRecursively()
        AppShortcuts.publish(this)
    }
}
