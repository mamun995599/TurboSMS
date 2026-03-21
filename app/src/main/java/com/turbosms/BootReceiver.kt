package com.turbosms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == "android.intent.action.QUICKBOOT_POWERON") {

            val prefs = context.getSharedPreferences("TurboSMS", Context.MODE_PRIVATE)
            val wasRunning = prefs.getBoolean("wasRunning", false)

            if (wasRunning) {
                val port = prefs.getInt("port", 9000)
                val serviceIntent = Intent(context, SmsServerService::class.java).apply {
                    action = SmsServerService.ACTION_START
                    putExtra("port", port)
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
            }
        }
    }
}