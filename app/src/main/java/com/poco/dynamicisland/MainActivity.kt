package com.poco.dynamicisland

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import com.poco.dynamicisland.data.PrefsManager
import com.poco.dynamicisland.service.IslandAccessibilityService
import com.poco.dynamicisland.state.IslandStateManager

class MainActivity : AppCompatActivity() {

    private lateinit var prefsManager: PrefsManager

    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var tvNotificationStatus: TextView
    private lateinit var tvBatteryStatus: TextView

    private lateinit var tvOffsetXVal: TextView
    private lateinit var tvOffsetYVal: TextView
    private lateinit var tvWidthVal: TextView
    private lateinit var tvHeightVal: TextView

    private lateinit var seekOffsetX: SeekBar
    private lateinit var seekOffsetY: SeekBar
    private lateinit var seekWidth: SeekBar
    private lateinit var seekHeight: SeekBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefsManager = PrefsManager(this)
        bindViews()
        loadSliderValues()
        setupListeners()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatuses()
    }

    private fun bindViews() {
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        tvNotificationStatus = findViewById(R.id.tvNotificationStatus)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)

        tvOffsetXVal = findViewById(R.id.tvOffsetXVal)
        tvOffsetYVal = findViewById(R.id.tvOffsetYVal)
        tvWidthVal = findViewById(R.id.tvWidthVal)
        tvHeightVal = findViewById(R.id.tvHeightVal)

        seekOffsetX = findViewById(R.id.seekOffsetX)
        seekOffsetY = findViewById(R.id.seekOffsetY)
        seekWidth = findViewById(R.id.seekWidth)
        seekHeight = findViewById(R.id.seekHeight)
    }

    private fun loadSliderValues() {
        val cfg = prefsManager.getConfig()
        seekOffsetX.max = OFFSET_X_RANGE * 2
        seekOffsetX.progress = (cfg.offsetX + OFFSET_X_RANGE).coerceIn(0, seekOffsetX.max)

        seekOffsetY.max = OFFSET_Y_MAX
        seekOffsetY.progress = cfg.offsetY.coerceIn(0, seekOffsetY.max)

        seekWidth.max = WIDTH_MAX_DP - WIDTH_MIN_DP
        seekWidth.progress = (cfg.widthDp - WIDTH_MIN_DP).coerceIn(0, seekWidth.max)

        seekHeight.max = HEIGHT_MAX_DP - HEIGHT_MIN_DP
        seekHeight.progress = (cfg.heightDp - HEIGHT_MIN_DP).coerceIn(0, seekHeight.max)

        updateSliderLabels(cfg.offsetX, cfg.offsetY, cfg.widthDp, cfg.heightDp)
    }

    private fun updateSliderLabels(x: Int, y: Int, w: Int, h: Int) {
        tvOffsetXVal.text = "${x} px"
        tvOffsetYVal.text = "${y} px"
        tvWidthVal.text = "${w} dp"
        tvHeightVal.text = "${h} dp"
    }

    private fun setupListeners() {
        findViewById<Button>(R.id.btnTestPopup).setOnClickListener {
            if (!isAccessibilityServiceEnabled()) {
                Toast.makeText(
                    this,
                    "Enable Accessibility Service first so the overlay can appear",
                    Toast.LENGTH_LONG
                ).show()
                openAccessibilitySettings()
            } else {
                IslandStateManager.triggerTestPopup(6000L)
            }
        }

        findViewById<Button>(R.id.btnResetLayout).setOnClickListener {
            prefsManager.resetDefaults()
            loadSliderValues()
            IslandStateManager.notifyLayoutConfigChanged()
        }

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            openAccessibilitySettings()
        }

        findViewById<Button>(R.id.btnNotificationAccess).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: Exception) {
                openAppDetailsSettings()
            }
        }

        findViewById<Button>(R.id.btnBatteryOptimization).setOnClickListener {
            requestIgnoreBatteryOptimizations()
        }

        findViewById<Button>(R.id.btnAutostart).setOnClickListener {
            openMiuiAutostartSettings()
        }

        val sliderListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val x = seekOffsetX.progress - OFFSET_X_RANGE
                val y = seekOffsetY.progress
                val w = seekWidth.progress + WIDTH_MIN_DP
                val h = seekHeight.progress + HEIGHT_MIN_DP

                prefsManager.setOffsetX(x)
                prefsManager.setOffsetY(y)
                prefsManager.setWidthDp(w)
                prefsManager.setHeightDp(h)
                updateSliderLabels(x, y, w, h)
                IslandStateManager.notifyLayoutConfigChanged()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        }

        seekOffsetX.setOnSeekBarChangeListener(sliderListener)
        seekOffsetY.setOnSeekBarChangeListener(sliderListener)
        seekWidth.setOnSeekBarChangeListener(sliderListener)
        seekHeight.setOnSeekBarChangeListener(sliderListener)
    }

    private fun refreshPermissionStatuses() {
        val accEnabled = isAccessibilityServiceEnabled()
        val notifEnabled = isNotificationAccessEnabled()
        val batteryIgnored = isIgnoringBatteryOptimizations()

        tvAccessibilityStatus.text = if (accEnabled) "Accessibility: Active" else "Accessibility: Off"
        tvAccessibilityStatus.setTextColor(getColor(if (accEnabled) R.color.status_ok else R.color.status_warn))

        tvNotificationStatus.text = if (notifEnabled) "Notifications: Active" else "Notifications: Off"
        tvNotificationStatus.setTextColor(getColor(if (notifEnabled) R.color.status_ok else R.color.status_warn))

        tvBatteryStatus.text = if (batteryIgnored) "Battery: Unrestricted" else "Battery: Restricted"
        tvBatteryStatus.setTextColor(getColor(if (batteryIgnored) R.color.status_ok else R.color.status_warn))
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        if (IslandAccessibilityService.instance != null) return true
        val expectedComponent = ComponentName(this, IslandAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val componentName = ComponentName.unflattenFromString(splitter.next())
            if (componentName == expectedComponent) return true
        }
        return false
    }

    private fun isNotificationAccessEnabled(): Boolean {
        return NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (_: Exception) {
            openAppDetailsSettings()
        }
    }

    private fun requestIgnoreBatteryOptimizations() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                openAppDetailsSettings()
            }
        }
    }

    private fun openMiuiAutostartSettings() {
        val miuiIntents = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permission.AutoStartManagementActivity"
                )
            )
        )
        for (intent in miuiIntents) {
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        Toast.makeText(
            this,
            "Opening App Info — enable Autostart if shown on MIUI/HyperOS",
            Toast.LENGTH_SHORT
        ).show()
        openAppDetailsSettings()
    }

    private fun openAppDetailsSettings() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val OFFSET_X_RANGE = 200
        private const val OFFSET_Y_MAX = 200
        private const val WIDTH_MIN_DP = 110
        private const val WIDTH_MAX_DP = 320
        private const val HEIGHT_MIN_DP = 24
        private const val HEIGHT_MAX_DP = 64
    }
}
