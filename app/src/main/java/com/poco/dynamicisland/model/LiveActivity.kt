package com.poco.dynamicisland.model

import android.app.PendingIntent
import android.graphics.Bitmap
import android.media.session.MediaController

enum class ActivityType(val priority: Int, val defaultBadge: String) {
    CALL(100, "Call"),
    TEST(90, "Test"),
    MUSIC(80, "Music"),
    ONGOING(60, "Live"),
    HOTSPOT(40, "Hotspot"),
    TORCH(30, "Torch")
}

data class CallAction(
    val label: String,
    val pendingIntent: PendingIntent,
    val isAnswer: Boolean,
    val isDecline: Boolean
)

data class LiveActivity(
    val id: String,
    val type: ActivityType,
    val title: String,
    val subtitle: String = "",
    val badgeLabel: String = type.defaultBadge,
    val packageName: String? = null,
    val iconBitmap: Bitmap? = null,
    val iconResId: Int? = null,
    val contentIntent: PendingIntent? = null,
    val mediaController: MediaController? = null,
    val isPlaying: Boolean = false,
    val callActions: List<CallAction> = emptyList(),
    val torchCameraId: String? = null,
    val chronometerBase: Long = 0L,
    val isCountDown: Boolean = false,
    val ongoingActionIntent: PendingIntent? = null,
    val ongoingActionLabel: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

data class IslandSnapshot(
    val items: List<LiveActivity>,
    val selectedItem: LiveActivity?,
    val selectedIndex: Int,
    val isExpanded: Boolean
)
