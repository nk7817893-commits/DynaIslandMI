package com.poco.dynamicisland.receiver

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService

class ServiceRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context?.applicationContext ?: return
        try {
            NotificationListenerService.requestRebind(
                ComponentName(ctx, com.poco.dynamicisland.service.IslandNotificationService::class.java)
            )
        } catch (_: Exception) {
        }
    }
}
