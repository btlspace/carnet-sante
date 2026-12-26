package fr.carnetsante

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.provider.Settings
import fr.carnetsante.advanced.AdvancedSettings
import fr.carnetsante.advanced.ModelDownloader
import fr.carnetsante.core.DownloadState
import fr.carnetsante.core.ShareLocal
import fr.carnetsante.core.Uptime
import fr.carnetsante.quick.AppShortcuts
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

class CarnetApplication : Application() {
    /** Settings of « Lecture avancée des ordonnances » (rule of the mockup page Carnet, row « Lecture avancée »). */
    val advancedSettings by lazy { AdvancedSettings(this) }
    /**
     * The download of its model, in the application's scope: it goes on when the screen changes and stops with the process.
     * Its own client (not the one of sharing), nothing added to OkHttp's headers. Kept outside the vault and the backups.
     */
    val modelDownloader by lazy {
        val connectivity = getSystemService(ConnectivityManager::class.java)
        ModelDownloader(
            File(noBackupFilesDir, "lecture-avancee"),
            OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build(),
            onWifi = { connectivity?.getNetworkCapabilities(connectivity.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true },
            free = { noBackupFilesDir.usableSpace },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            remember = { advancedSettings.downloading = it },
        ).also { downloader ->
            connectivity?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = downloader.networkChanged()
                override fun onLost(network: Network) = downloader.networkChanged()
            })
        }
    }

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
        // A download stopped with the process (not paused) goes on where it was; nothing is asked otherwise.
        if (advancedSettings.downloading && modelDownloader.state.value !is DownloadState.Ready) modelDownloader.start(advancedSettings.wifiOnly.value)
    }
}
