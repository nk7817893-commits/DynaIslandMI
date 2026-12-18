package com.poco.dynamicisland.filter

import android.app.Notification
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Build
import android.service.notification.StatusBarNotification
import java.util.Locale

object MediaAppFilter {

    private const val FILES_BY_GOOGLE_PKG = "com.google.android.apps.nbu.files"

    private val BLOCKED_VIDEO_PACKAGES = setOf(
        "com.google.android.youtube",
        "com.google.android.apps.youtube.kids",
        "com.mxtech.videoplayer.ad",
        "com.mxtech.videoplayer.pro",
        "org.videolan.vlc",
        "com.miui.gallery",
        "com.miui.video",
        "com.miui.videoplayer",
        "com.google.android.apps.photos",
        "com.android.gallery3d",
        "com.sec.android.gallery3d",
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "org.mozilla.firefox",
        "com.brave.browser",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.microsoft.emmx",
        "com.sec.android.app.sbrowser",
        "com.UCMobile.intl",
        "com.mi.globalbrowser",
        "com.instagram.android",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.facebook.katana",
        "com.facebook.orca",
        "com.twitter.android",
        "com.reddit.frontpage",
        "com.netflix.mediaclient",
        "com.amazon.avod.thirdpartyclient",
        "in.startv.hotstar",
        "com.jio.media.ondemand",
        "com.disney.disneyplus",
        "tv.twitch.android.app",
        "com.dailymotion.dailymotion",
        "com.vimeo.android.videoapp",
        "com.bsplayer.bspandroid.free",
        "com.kmplayer",
        "com.brouken.player",
        "is.xyz.mpv"
    )

    private val ALLOWED_MUSIC_PACKAGES = setOf(
        "com.spotify.music",
        "com.spotify.lite",
        "com.google.android.apps.youtube.music",
        "com.jio.media.jiobeats",
        "com.bsbportal.music", // Wynk
        "com.apple.android.music",
        "com.miui.player",
        "com.xiaomi.music",
        "com.android.music",
        "com.google.android.music",
        "com.sec.android.app.music",
        "com.oppo.music",
        "com.heytap.music",
        "com.vivo.music",
        "com.oneplus.music",
        "com.gaana",
        "com.hungama.myplay.activity",
        "com.amazon.mp3",
        "com.soundcloud.android",
        "com.aspiro.tidal",
        "deezer.android.app",
        "com.pandora.android",
        "com.maxmpz.audioplayer", // Poweramp
        "in.krosbits.musicolet",
        "code.name.monkey.retromusic",
        "com.aimp.player",
        "com.rhmsoft.pulsar",
        "com.rhmsoft.pulsar.pro",
        "com.piyush.music",
        "org.oxygene.auxio",
        "com.shaiban.audioplayer.mplayer",
        "com.foobar2000.foobar2000",
        "org.lineageos.eleven",
        "com.cyanogenmod.eleven",
        "com.kabouzeid.gramophone",
        "com.tbig.playerpro",
        "com.jetappfactory.jetaudio",
        "com.doubleTwist.androidPlayer",
        "com.neutroncode.mp",
        "com.bandcamp.android",
        "com.audible.application",
        "com.bambuna.podcastaddict"
    )

    private val VIDEO_EXTENSIONS = listOf(
        ".mp4", ".mkv", ".avi", ".mov", ".webm", ".3gp", ".flv", ".wmv", ".m4v", ".ts"
    )

    fun isPlaybackStateActive(state: Int?): Boolean {
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
    }

    fun isAllowedAudioSession(
        packageName: String,
        metadata: MediaMetadata?,
        notificationTextHint: String? = null
    ): Boolean {
        val pkg = packageName.lowercase(Locale.ROOT)
        if (pkg in BLOCKED_VIDEO_PACKAGES) return false

        // Reject obvious unlisted video / browser packages
        if (pkg.contains("video") ||
            pkg.contains("browser") ||
            pkg.contains("gallery") ||
            pkg.contains("youtube") && pkg != "com.google.android.apps.youtube.music"
        ) {
            return false
        }

        if (pkg == FILES_BY_GOOGLE_PKG) {
            return !isVideoMetadata(metadata, notificationTextHint)
        }

        if (pkg in ALLOWED_MUSIC_PACKAGES) {
            return true
        }

        // Allow local/third-party dedicated audio/music players not on blocklist
        if ((pkg.contains("music") || pkg.contains("audioplayer") || pkg.contains("podcast")) &&
            !isVideoMetadata(metadata, notificationTextHint)
        ) {
            return true
        }

        return false
    }

    private fun isVideoMetadata(metadata: MediaMetadata?, notificationTextHint: String?): Boolean {
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: ""
        val mediaUri = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_URI) ?: ""
        val iconUri = metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI) ?: ""
        val hint = notificationTextHint ?: ""

        val combined = "$title $mediaUri $iconUri $hint".lowercase(Locale.ROOT)
        if (VIDEO_EXTENSIONS.any { combined.contains(it) }) {
            return true
        }
        if (combined.contains("video/") || combined.contains("playing video")) {
            return true
        }
        return false
    }

    enum class OngoingKind {
        CALL,
        TIMER_CHRONOMETER,
        SCREEN_RECORDING,
        NAVIGATION
    }

    fun classifyNotification(sbn: StatusBarNotification): OngoingKind? {
        val notification = sbn.notification ?: return null
        val pkg = sbn.packageName.lowercase(Locale.ROOT)
        val category = notification.category
        val extras = notification.extras

        // Strictly ignore chat, SMS, email, social, and promotional notifications
        if (category == Notification.CATEGORY_MESSAGE ||
            category == Notification.CATEGORY_SOCIAL ||
            category == Notification.CATEGORY_EMAIL ||
            category == Notification.CATEGORY_RECOMMENDATION ||
            category == Notification.CATEGORY_PROMO
        ) {
            return null
        }

        // a) Live Phone Calls
        if (category == Notification.CATEGORY_CALL) {
            return OngoingKind.CALL
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val styleClass = extras.getString(Notification.EXTRA_TEMPLATE)
            if (styleClass != null && styleClass.contains("CallStyle")) {
                return OngoingKind.CALL
            }
        }

        // Remaining categories require FLAG_ONGOING_EVENT
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        if (!isOngoing) return null

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.lowercase(Locale.ROOT) ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.lowercase(Locale.ROOT) ?: ""
        val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (notification.channelId ?: "").lowercase(Locale.ROOT)
        } else {
            ""
        }
        val combined = "$title $text $channelId"

        // e1) Screen Recording
        val isSystemOrRecorder = pkg == "com.android.systemui" ||
            pkg.contains("screenrecord") ||
            pkg.contains("recorder")
        if (isSystemOrRecorder &&
            (combined.contains("screen record") ||
                combined.contains("recording screen") ||
                combined.contains("screen_record") ||
                (pkg.contains("screenrecord") && combined.contains("record")))
        ) {
            return OngoingKind.SCREEN_RECORDING
        }

        // e2) Maps Navigation
        if (category == Notification.CATEGORY_NAVIGATION ||
            ((pkg == "com.google.android.apps.maps" || pkg == "com.waze") &&
                (combined.contains("min") || combined.contains("turn") ||
                    combined.contains("route") || combined.contains("navigat") ||
                    combined.contains("exit") || combined.contains("arriving")))
        ) {
            return OngoingKind.NAVIGATION
        }

        // e3) Active Chronometer / Timer / Stopwatch
        val showsChronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
        val hasCountdown = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)
        } else {
            false
        }
        val isClockOrTimerPkg = pkg.contains("clock") ||
            pkg.contains("deskclock") ||
            pkg.contains("timer") ||
            pkg.contains("stopwatch")

        if (showsChronometer || hasCountdown ||
            (category == Notification.CATEGORY_ALARM && isClockOrTimerPkg)
        ) {
            // Avoid generic static "connected" services that abuse chronometer unless genuinely timer/call/rec/nav
            if (isClockOrTimerPkg || showsChronometer || hasCountdown) {
                return OngoingKind.TIMER_CHRONOMETER
            }
        }

        return null
    }
}
