package com.poco.dynamicisland.service

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyManager
import androidx.core.os.BundleCompat
import com.poco.dynamicisland.R
import com.poco.dynamicisland.filter.MediaAppFilter
import com.poco.dynamicisland.model.ActivityType
import com.poco.dynamicisland.model.CallAction
import com.poco.dynamicisland.model.LiveActivity
import com.poco.dynamicisland.receiver.ServiceRestartReceiver
import com.poco.dynamicisland.state.IslandStateManager
import java.util.Locale

class IslandNotificationService : NotificationListenerService(),
    MediaSessionManager.OnActiveSessionsChangedListener {

    private var mediaSessionManager: MediaSessionManager? = null
    private val trackedControllers = LinkedHashMap<MediaSession.Token, MediaController>()
    private val controllerCallbacks = LinkedHashMap<MediaSession.Token, MediaController.Callback>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isConnected = false

    private val callStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == TelephonyManager.ACTION_PHONE_STATE_CHANGED) {
                val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                if (state == TelephonyManager.EXTRA_STATE_IDLE) {
                    IslandStateManager.replaceByType(ActivityType.CALL, emptyList())
                    mainHandler.postDelayed({ syncActiveNotifications() }, 500L)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        mediaSessionManager =
            getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        try {
            mediaSessionManager?.addOnActiveSessionsChangedListener(
                this,
                ComponentName(this, IslandNotificationService::class.java),
                mainHandler
            )
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
        refreshActiveMediaSessions()
        syncActiveNotifications()
        try {
            registerReceiver(
                callStateReceiver,
                IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            )
        } catch (_: Exception) {
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
        cleanupMediaCallbacks()
        try {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(this)
        } catch (_: Exception) {
        }
        IslandStateManager.replaceByType(ActivityType.MUSIC, emptyList())
        IslandStateManager.replaceByType(ActivityType.CALL, emptyList())
        IslandStateManager.replaceByType(ActivityType.ONGOING, emptyList())

        try {
            requestRebind(ComponentName(this, IslandNotificationService::class.java))
        } catch (_: Exception) {
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        scheduleOneSecondRestart()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        cleanupMediaCallbacks()
        try {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(this)
        } catch (_: Exception) {
        }
        try {
            unregisterReceiver(callStateReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun scheduleOneSecondRestart() {
        try {
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val restartIntent = Intent(applicationContext, ServiceRestartReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                applicationContext,
                RESTART_REQUEST_CODE,
                restartIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val triggerAt = SystemClock.elapsedRealtime() + 1000L
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAt,
                pendingIntent
            )
        } catch (_: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (!isConnected) return
        syncActiveNotifications()
        refreshActiveMediaSessions()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (!isConnected) return
        syncActiveNotifications()
        refreshActiveMediaSessions()
    }

    override fun onActiveSessionsChanged(controllers: MutableList<MediaController>?) {
        bindControllers(controllers.orEmpty())
        evaluateMediaActivities()
    }

    private fun refreshActiveMediaSessions() {
        val msm = mediaSessionManager ?: return
        val sessions = try {
            msm.getActiveSessions(ComponentName(this, IslandNotificationService::class.java))
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        bindControllers(sessions)
        evaluateMediaActivities()
    }

    private fun bindControllers(controllers: List<MediaController>) {
        val incomingTokens = controllers.map { it.sessionToken }.toSet()

        val staleTokens = trackedControllers.keys.filter { it !in incomingTokens }
        for (token in staleTokens) {
            val controller = trackedControllers.remove(token)
            val callback = controllerCallbacks.remove(token)
            if (controller != null && callback != null) {
                try {
                    controller.unregisterCallback(callback)
                } catch (_: Exception) {
                }
            }
        }

        for (controller in controllers) {
            val token = controller.sessionToken
            if (trackedControllers.containsKey(token)) continue
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    evaluateMediaActivities()
                }

                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    evaluateMediaActivities()
                }

                override fun onSessionDestroyed() {
                    trackedControllers.remove(token)
                    controllerCallbacks.remove(token)
                    evaluateMediaActivities()
                }
            }
            trackedControllers[token] = controller
            controllerCallbacks[token] = callback
            try {
                controller.registerCallback(callback, mainHandler)
            } catch (_: Exception) {
            }
        }
    }

    private fun cleanupMediaCallbacks() {
        for ((token, controller) in trackedControllers) {
            val cb = controllerCallbacks[token]
            if (cb != null) {
                try {
                    controller.unregisterCallback(cb)
                } catch (_: Exception) {
                }
            }
        }
        trackedControllers.clear()
        controllerCallbacks.clear()
    }

    private fun evaluateMediaActivities() {
        val notifications = getSafeActiveNotifications()
        val notifByPkg = HashMap<String, StatusBarNotification>()
        for (sbn in notifications) {
            if (!notifByPkg.containsKey(sbn.packageName)) {
                notifByPkg[sbn.packageName] = sbn
            }
        }

        val musicItems = ArrayList<LiveActivity>()
        val seenPackages = HashSet<String>()

        for (controller in trackedControllers.values) {
            val pkg = controller.packageName ?: continue
            if (pkg in seenPackages) continue

            val playbackState = controller.playbackState?.state
            if (!MediaAppFilter.isPlaybackStateActive(playbackState)) continue

            val metadata = controller.metadata
            val matchingSbn = notifByPkg[pkg]
            val notifHint = matchingSbn?.notification?.extras?.let { extras ->
                val t = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val sub = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
                "$t $sub"
            }

            if (!MediaAppFilter.isAllowedAudioSession(pkg, metadata, notifHint)) {
                continue
            }

            seenPackages.add(pkg)

            val songTitle = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?: matchingSbn?.notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?: getAppLabel(pkg)

            val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                ?: matchingSbn?.notification?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                ?: getAppLabel(pkg)

            val albumArt = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                ?: extractNotificationBitmap(matchingSbn, pkg)

            val contentIntent = matchingSbn?.notification?.contentIntent ?: controller.sessionActivity

            musicItems.add(
                LiveActivity(
                    id = "music:$pkg",
                    type = ActivityType.MUSIC,
                    title = songTitle.ifBlank { getAppLabel(pkg) },
                    subtitle = artist,
                    badgeLabel = "Music",
                    packageName = pkg,
                    iconBitmap = albumArt,
                    iconResId = R.drawable.ic_music_note,
                    contentIntent = contentIntent,
                    mediaController = controller,
                    isPlaying = true
                )
            )
        }

        IslandStateManager.replaceByType(ActivityType.MUSIC, musicItems)
    }

    private fun syncActiveNotifications() {
        val notifications = getSafeActiveNotifications()
        val callItems = ArrayList<LiveActivity>()
        val ongoingItems = ArrayList<LiveActivity>()

        for (sbn in notifications) {
            if (sbn.packageName == packageName) continue
            val kind = MediaAppFilter.classifyNotification(sbn) ?: continue
            val notif = sbn.notification
            val extras = notif.extras

            when (kind) {
                MediaAppFilter.OngoingKind.CALL -> {
                    val callerName = extractCallerName(notif)
                        ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                        ?: getAppLabel(sbn.packageName)
                    val callStatus = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                        ?: "Ongoing Call"
                    val actions = extractCallActions(notif)
                    val iconBmp = extractNotificationBitmap(sbn, sbn.packageName)

                    callItems.add(
                        LiveActivity(
                            id = "call:${sbn.key}",
                            type = ActivityType.CALL,
                            title = callerName,
                            subtitle = callStatus,
                            badgeLabel = "Call",
                            packageName = sbn.packageName,
                            iconBitmap = iconBmp,
                            iconResId = R.drawable.ic_call_phone,
                            contentIntent = notif.contentIntent,
                            callActions = actions
                        )
                    )
                }

                MediaAppFilter.OngoingKind.TIMER_CHRONOMETER,
                MediaAppFilter.OngoingKind.SCREEN_RECORDING,
                MediaAppFilter.OngoingKind.NAVIGATION -> {
                    val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                        ?.takeIf { it.isNotBlank() }
                        ?: when (kind) {
                            MediaAppFilter.OngoingKind.TIMER_CHRONOMETER -> "Active Timer"
                            MediaAppFilter.OngoingKind.SCREEN_RECORDING -> "Screen Recording"
                            MediaAppFilter.OngoingKind.NAVIGATION -> "Navigation"
                            else -> "Live Activity"
                        }
                    val subtitle = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

                    val badge = when (kind) {
                        MediaAppFilter.OngoingKind.TIMER_CHRONOMETER -> "Timer"
                        MediaAppFilter.OngoingKind.SCREEN_RECORDING -> "Rec"
                        MediaAppFilter.OngoingKind.NAVIGATION -> "Maps"
                        else -> "Live"
                    }
                    val fallbackIcon = when (kind) {
                        MediaAppFilter.OngoingKind.TIMER_CHRONOMETER -> R.drawable.ic_timer_live
                        MediaAppFilter.OngoingKind.SCREEN_RECORDING -> R.drawable.ic_screen_rec
                        MediaAppFilter.OngoingKind.NAVIGATION -> R.drawable.ic_nav_arrow
                        else -> R.drawable.ic_island_sparkle
                    }

                    val showsChrono = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
                    val chronoBase = if (showsChrono && notif.`when` > 0L) {
                        val elapsedOffset = System.currentTimeMillis() - notif.`when`
                        SystemClock.elapsedRealtime() - elapsedOffset
                    } else {
                        0L
                    }
                    val isCountDown = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)
                    } else {
                        false
                    }

                    val firstAction = notif.actions?.firstOrNull()
                    ongoingItems.add(
                        LiveActivity(
                            id = "ongoing:${sbn.key}",
                            type = ActivityType.ONGOING,
                            title = title,
                            subtitle = subtitle,
                            badgeLabel = badge,
                            packageName = sbn.packageName,
                            iconBitmap = extractNotificationBitmap(sbn, sbn.packageName),
                            iconResId = fallbackIcon,
                            contentIntent = notif.contentIntent,
                            chronometerBase = chronoBase,
                            isCountDown = isCountDown,
                            ongoingActionIntent = firstAction?.actionIntent,
                            ongoingActionLabel = firstAction?.title?.toString()
                        )
                    )
                }
            }
        }

        IslandStateManager.replaceByType(ActivityType.CALL, callItems)
        IslandStateManager.replaceByType(ActivityType.ONGOING, ongoingItems)
    }

    private fun extractCallerName(notif: Notification): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val person = BundleCompat.getParcelable(
                notif.extras,
                Notification.EXTRA_CALL_PERSON,
                Person::class.java
            )
            val name = person?.name?.toString()
            if (!name.isNullOrBlank()) return name
        }
        return null
    }

    private fun extractCallActions(notif: Notification): List<CallAction> {
        val rawActions = notif.actions ?: return emptyList()
        val result = ArrayList<CallAction>()
        for (action in rawActions) {
            val pi = action.actionIntent ?: continue
            val rawLabel = action.title?.toString()?.trim().orEmpty()
            val lower = rawLabel.lowercase(Locale.ROOT)
            val semantic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                action.semanticAction
            } else {
                0
            }

            val isAnswer = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                semantic == Notification.Action.SEMANTIC_ACTION_CALL) ||
                lower.contains("answer") ||
                lower.contains("accept") ||
                lower.contains("pick up")

            val isDecline = lower.contains("decline") ||
                lower.contains("reject") ||
                lower.contains("hang") ||
                lower.contains("end") ||
                lower.contains("dismiss") ||
                lower.contains("cancel")

            if (isAnswer || isDecline || rawLabel.isNotBlank()) {
                result.add(
                    CallAction(
                        label = rawLabel.ifBlank { if (isAnswer) "Answer" else "End Call" },
                        pendingIntent = pi,
                        isAnswer = isAnswer,
                        isDecline = isDecline
                    )
                )
            }
        }
        return result
    }

    private fun getSafeActiveNotifications(): Array<StatusBarNotification> {
        return try {
            activeNotifications ?: emptyArray()
        } catch (_: Exception) {
            emptyArray()
        }
    }

    private fun getAppLabel(pkg: String): String {
        return try {
            val appInfo = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            pkg
        }
    }

    private fun extractNotificationBitmap(sbn: StatusBarNotification?, pkg: String): Bitmap? {
        if (sbn != null) {
            try {
                val large = sbn.notification.getLargeIcon()?.loadDrawable(this)
                if (large != null) {
                    return drawableToBitmap(large)
                }
            } catch (_: Exception) {
            }
        }
        return try {
            val appIcon = packageManager.getApplicationIcon(pkg)
            drawableToBitmap(appIcon)
        } catch (_: Exception) {
            null
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    companion object {
        private const val RESTART_REQUEST_CODE = 4410
    }
}