package com.muizweb.akukatsini

import android.app.Notification
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Lepas phone restart, Android tak bagi buka mic sendiri, jadi kita ingatkan je. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!Prefs.enabled(c)) return
        try {
            ListenService.createChannels(c)
            val n = Notification.Builder(c, ListenService.CH_INFO)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Aku Kat Sini belum hidup")
                .setContentText("Phone baru restart. Tap untuk hidupkan semula.")
                .setContentIntent(ListenService.openAppIntent(c))
                .setAutoCancel(true)
                .build()
            c.getSystemService(NotificationManager::class.java).notify(ListenService.NOTIF_INFO, n)
        } catch (e: Exception) { }
    }
}
