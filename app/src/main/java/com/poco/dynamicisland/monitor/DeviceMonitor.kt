package com.poco.dynamicisland.monitor

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.poco.dynamicisland.R
import com.poco.dynamicisland.model.ActivityType
import com.poco.dynamicisland.model.LiveActivity
import com.poco.dynamicisland.state.IslandStateManager

class DeviceMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraManager =
        appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    private val activeTorchIds = LinkedHashSet<String>()
    private var started = false

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (enabled) {
                activeTorchIds.add(cameraId)
            } else {
                activeTorchIds.remove(cameraId)
            }
            updateTorchActivity()
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            activeTorchIds.remove(cameraId)
            updateTorchActivity()
        }
    }

    private val hotspotReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_WIFI_AP_STATE_CHANGED) {
                val state = intent.getIntExtra(EXTRA_WIFI_AP_STATE, WIFI_AP_STATE_DISABLED)
                updateHotspotActivity(state == WIFI_AP_STATE_ENABLED)
            }
        }
    }

    fun start() {
        if (started) return
        started = true

        try {
            cameraManager?.registerTorchCallback(torchCallback, mainHandler)
        } catch (_: Exception) {
        }

        try {
            val filter = IntentFilter(ACTION_WIFI_AP_STATE_CHANGED)
            ContextCompat.registerReceiver(
                appContext,
                hotspotReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Exception) {
        }

        // Sync initial hotspot state if already enabled before service started
        updateHotspotActivity(queryHotspotEnabledSafely())
    }

    fun stop() {
        if (!started) return
        started = false

        try {
            cameraManager?.unregisterTorchCallback(torchCallback)
        } catch (_: Exception) {
        }

        try {
            appContext.unregisterReceiver(hotspotReceiver)
        } catch (_: Exception) {
        }

        activeTorchIds.clear()
        IslandStateManager.removeActivity(TORCH_ACTIVITY_ID)
        IslandStateManager.removeActivity(HOTSPOT_ACTIVITY_ID)
    }

    private fun updateTorchActivity() {
        val activeId = activeTorchIds.firstOrNull()
        if (activeId != null) {
            IslandStateManager.upsertActivity(
                LiveActivity(
                    id = TORCH_ACTIVITY_ID,
                    type = ActivityType.TORCH,
                    title = "Torch On",
                    subtitle = "Flashlight is active",
                    badgeLabel = "Torch",
                    iconResId = R.drawable.ic_torch_on,
                    torchCameraId = activeId
                ),
                autoSelectIfHigherPriority = false
            )
        } else {
            IslandStateManager.removeActivity(TORCH_ACTIVITY_ID)
        }
    }

    private fun updateHotspotActivity(enabled: Boolean) {
        if (enabled) {
            IslandStateManager.upsertActivity(
                LiveActivity(
                    id = HOTSPOT_ACTIVITY_ID,
                    type = ActivityType.HOTSPOT,
                    title = "Hotspot Active",
                    subtitle = "Portable Wi-Fi hotspot is ON",
                    badgeLabel = "Hotspot",
                    iconResId = R.drawable.ic_hotspot_on
                ),
                autoSelectIfHigherPriority = false
            )
        } else {
            IslandStateManager.removeActivity(HOTSPOT_ACTIVITY_ID)
        }
    }

    private fun queryHotspotEnabledSafely(): Boolean {
        return try {
            val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                ?: return false
            val method = wifiManager.javaClass.getDeclaredMethod("isWifiApEnabled")
            method.isAccessible = true
            (method.invoke(wifiManager) as? Boolean) == true
        } catch (_: Exception) {
            false
        }
    }

    fun turnOffTorch(cameraId: String? = null) {
        val targetId = cameraId ?: activeTorchIds.firstOrNull() ?: "0"
        try {
            cameraManager?.setTorchMode(targetId, false)
            activeTorchIds.remove(targetId)
            updateTorchActivity()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val TORCH_ACTIVITY_ID = "device_torch"
        const val HOTSPOT_ACTIVITY_ID = "device_hotspot"
        private const val ACTION_WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        private const val EXTRA_WIFI_AP_STATE = "wifi_state"
        private const val WIFI_AP_STATE_DISABLED = 11
        private const val WIFI_AP_STATE_ENABLED = 13

        fun openHotspotSettings(context: Context) {
            val candidates = listOf(
                Intent().apply {
                    component = ComponentName(
                        "com.android.settings",
                        "com.android.settings.TetherSettings"
                    )
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            for (intent in candidates) {
                try {
                    context.startActivity(intent)
                    return
                } catch (_: Exception) {
                }
            }
        }

        fun openTorchQuickPanelOrCamera(context: Context) {
            val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
            }
        }

        fun isSpeakerphoneOn(context: Context): Boolean {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val commType = am.communicationDevice?.type
                if (commType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) return true
            }
            @Suppress("DEPRECATION")
            return am.isSpeakerphoneOn
        }

        fun toggleSpeakerphone(context: Context): Boolean {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            val targetOn = !isSpeakerphoneOn(context)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    if (targetOn) {
                        val speaker = am.availableCommunicationDevices.firstOrNull {
                            it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                        }
                        if (speaker != null) {
                            am.setCommunicationDevice(speaker)
                        }
                    } else {
                        am.clearCommunicationDevice()
                    }
                } catch (_: Exception) {
                }
            }

            try {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = targetOn
            } catch (_: Exception) {
            }

            return targetOn
        }
    }
}
