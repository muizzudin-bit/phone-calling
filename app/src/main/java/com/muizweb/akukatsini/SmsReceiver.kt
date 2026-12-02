package com.muizweb.akukatsini

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Telephony

/**
 * Backup: hantar SMS berisi kod rahsia (default CARIPHONE) dari mana-mana phone.
 * Guna rangkaian telco biasa, tak perlu internet.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!Prefs.smsOn(c)) return
        val code = Prefs.smsCode(c).trim().lowercase()
        if (code.isEmpty()) return
        val msgs = try { Telephony.Sms.Intents.getMessagesFromIntent(intent) } catch (e: Exception) { null }
        if (msgs.isNullOrEmpty()) return
        val body = msgs.joinToString("") { it?.messageBody ?: "" }.lowercase()
        if (!body.contains(code)) return

        val svc = ListenService.instance
        if (svc != null) {
            svc.triggerAlert("SMS")
        } else {
            val pending = goAsync()
            AlertPlayer.start(c)
            Handler(Looper.getMainLooper()).postDelayed({ pending.finish() }, 9000)
        }
    }
}
