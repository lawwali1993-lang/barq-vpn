package com.ali.barq

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.ali.barq.core.Prefs
import com.ali.barq.data.ServerStore
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        ServerStore.init(this)
        createChannels()
        try {
            val base = filesDir.also { it.mkdirs() }
            val working = (getExternalFilesDir(null) ?: File(filesDir, "work")).also { it.mkdirs() }
            val temp = cacheDir.also { it.mkdirs() }
            Libbox.setup(
                SetupOptions().also {
                    it.basePath = base.path
                    it.workingPath = working.path
                    it.tempPath = temp.path
                    it.fixAndroidStack = true
                    it.logMaxLines = 2000
                    it.debug = false
                }
            )
        } catch (e: Throwable) {
            Log.e("Barq", "libbox setup failed", e)
        }
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_VPN, "حالة الـVPN", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(NotificationChannel(CHANNEL_EVENTS, "تنبيهات", NotificationManager.IMPORTANCE_DEFAULT))
    }

    companion object {
        const val CHANNEL_VPN = "vpn"
        const val CHANNEL_EVENTS = "events"
        lateinit var instance: App
            private set
        val ctx: Context get() = instance
        val connectivity: ConnectivityManager by lazy { instance.getSystemService(ConnectivityManager::class.java) }
    }
}
