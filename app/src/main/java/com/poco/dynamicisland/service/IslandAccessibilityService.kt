package com.poco.dynamicisland.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.poco.dynamicisland.MainActivity
import com.poco.dynamicisland.R
import com.poco.dynamicisland.data.PrefsManager
import com.poco.dynamicisland.model.ActivityType
import com.poco.dynamicisland.model.IslandSnapshot
import com.poco.dynamicisland.model.LiveActivity
import com.poco.dynamicisland.monitor.DeviceMonitor
import com.poco.dynamicisland.state.IslandStateManager

class IslandAccessibilityService : AccessibilityService(), IslandStateManager.Listener {

    private lateinit var windowManager: WindowManager
    private lateinit var prefsManager: PrefsManager
    private lateinit var deviceMonitor: DeviceMonitor

    private var rootOverlay: FrameLayout? = null
    private var islandCard: com.poco.dynamicisland.ui.IslandTouchContainer? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var cardBgDrawable: GradientDrawable? = null

    // Compact views
    private var compactContainer: LinearLayout? = null
    private var compactIcon: ImageView? = null
    private var compactTitle: TextView? = null
    private var compactCountBadge: TextView? = null

    // Expanded views
    private var expandedContainer: LinearLayout? = null
    private var switcherChipsRow: LinearLayout? = null
    private var expandedHeader: LinearLayout? = null
    private var expandedIcon: ImageView? = null
    private var expandedTitle: TextView? = null
    private var expandedSubtitle: TextView? = null
    private var expandedChronometer: Chronometer? = null

    // Interactive control sections
    private var musicControlsGroup: LinearLayout? = null
    private var btnPrev: ImageButton? = null
    private var btnPlayPause: ImageButton? = null
    private var btnNext: ImageButton? = null

    private var callControlsGroup: LinearLayout? = null
    private var callActionButtonsRow: LinearLayout? = null
    private var btnSpeakerphone: Button? = null

    private var torchControlsGroup: LinearLayout? = null
    private var btnTurnOffTorch: Button? = null

    private var hotspotControlsGroup: LinearLayout? = null
    private var btnHotspotSettings: Button? = null

    private var ongoingControlsGroup: LinearLayout? = null
    private var btnOngoingAction: Button? = null

    private var testControlsGroup: LinearLayout? = null
    private var btnDismissTest: Button? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentSnapshot: IslandSnapshot = IslandStateManager.getSnapshot()
    private var lastRenderedExpanded = false

    private val shrinkWindowRunnable = Runnable {
        val params = windowParams ?: return@Runnable
        val root = rootOverlay ?: return@Runnable
        if (!currentSnapshot.isExpanded && root.isAttachedToWindow) {
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            try {
                windowManager.updateViewLayout(root, params)
            } catch (_: Exception) {
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefsManager = PrefsManager(this)
        deviceMonitor = DeviceMonitor(this)

        setupOverlayWindow()
        deviceMonitor.start()
        IslandStateManager.addListener(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed; we only use AccessibilityService for TYPE_ACCESSIBILITY_OVERLAY + lockscreen support.
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        instance = null
        mainHandler.removeCallbacks(shrinkWindowRunnable)
        IslandStateManager.removeListener(this)
        if (::deviceMonitor.isInitialized) {
            deviceMonitor.stop()
        }
        rootOverlay?.let { view ->
            if (view.isAttachedToWindow) {
                try {
                    windowManager.removeViewImmediate(view)
                } catch (_: Exception) {
                }
            }
        }
        rootOverlay = null
        super.onDestroy()
    }

    private fun setupOverlayWindow() {
        val config = prefsManager.getConfig()

        val root = object : FrameLayout(this) {
            override fun onTouchEvent(event: MotionEvent?): Boolean {
                if (event?.actionMasked == MotionEvent.ACTION_OUTSIDE && currentSnapshot.isExpanded) {
                    IslandStateManager.setExpanded(false)
                    return true
                }
                return super.onTouchEvent(event)
            }
        }
        root.visibility = View.GONE
        root.clipChildren = false
        root.clipToPadding = false

        val inflated = LayoutInflater.from(this).inflate(R.layout.layout_dynamic_island, root, false)
        root.addView(inflated)

        val card = inflated.findViewById<com.poco.dynamicisland.ui.IslandTouchContainer>(R.id.islandCard)
        val bg = GradientDrawable().apply {
            setColor(Color.BLACK)
            cornerRadius = dpToPx(config.heightDp) / 2f
        }
        card.background = bg
        card.clipToOutline = true
        card.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val radius = if (card.isExpandedMode) dpToPx(28).toFloat() else view.height / 2f
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }

        card.gestureCallback = object : com.poco.dynamicisland.ui.IslandTouchContainer.GestureCallback {
            override fun onCompactTap() {
                IslandStateManager.setExpanded(true)
            }

            override fun onCompactSwipeLeft() {
                IslandStateManager.cycleNext()
            }

            override fun onCompactSwipeRight() {
                IslandStateManager.cyclePrevious()
            }

            override fun onExpandedSwipeUp() {
                IslandStateManager.setExpanded(false)
            }
        }

        val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = config.offsetX
            y = config.offsetY
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        bindViews(inflated)

        rootOverlay = root
        islandCard = card
        windowParams = params
        cardBgDrawable = bg

        try {
            windowManager.addView(root, params)
        } catch (_: Exception) {
        }
    }

    private fun bindViews(view: View) {
        compactContainer = view.findViewById(R.id.compactContainer)
        compactIcon = view.findViewById(R.id.compactIcon)
        compactIcon?.apply {
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    outline.setOval(0, 0, v.width, v.height)
                }
            }
        }
        compactTitle = view.findViewById(R.id.compactTitle)
        compactCountBadge = view.findViewById(R.id.compactCountBadge)

        expandedContainer = view.findViewById(R.id.expandedContainer)
        switcherChipsRow = view.findViewById(R.id.switcherChipsRow)
        expandedHeader = view.findViewById(R.id.expandedHeader)
        expandedIcon = view.findViewById(R.id.expandedIcon)
        expandedIcon?.apply {
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, dpToPx(12).toFloat())
                }
            }
        }
        expandedTitle = view.findViewById(R.id.expandedTitle)
        expandedSubtitle = view.findViewById(R.id.expandedSubtitle)
        expandedChronometer = view.findViewById(R.id.expandedChronometer)

        musicControlsGroup = view.findViewById(R.id.musicControlsGroup)
        btnPrev = view.findViewById(R.id.btnMusicPrev)
        btnPlayPause = view.findViewById(R.id.btnMusicPlayPause)
        btnNext = view.findViewById(R.id.btnMusicNext)

        callControlsGroup = view.findViewById(R.id.callControlsGroup)
        callActionButtonsRow = view.findViewById(R.id.callActionButtonsRow)
        btnSpeakerphone = view.findViewById(R.id.btnSpeakerphone)

        torchControlsGroup = view.findViewById(R.id.torchControlsGroup)
        btnTurnOffTorch = view.findViewById(R.id.btnTurnOffTorch)

        hotspotControlsGroup = view.findViewById(R.id.hotspotControlsGroup)
        btnHotspotSettings = view.findViewById(R.id.btnHotspotSettings)

        ongoingControlsGroup = view.findViewById(R.id.ongoingControlsGroup)
        btnOngoingAction = view.findViewById(R.id.btnOngoingAction)

        testControlsGroup = view.findViewById(R.id.testControlsGroup)
        btnDismissTest = view.findViewById(R.id.btnDismissTest)

        // Step 2: Tap Expanded Box Header/Icon -> Open Full App & Collapse
        expandedHeader?.setOnClickListener {
            currentSnapshot.selectedItem?.let { openAssociatedApp(it) }
            IslandStateManager.setExpanded(false)
        }
    }

    override fun onStateChanged(snapshot: IslandSnapshot) {
        currentSnapshot = snapshot
        renderSnapshot(snapshot)
    }

    override fun onLayoutConfigChanged() {
        applyWindowOffsetAndCompactSize(currentSnapshot.isExpanded)
    }

    private fun renderSnapshot(snapshot: IslandSnapshot) {
        val root = rootOverlay ?: return
        val card = islandCard ?: return
        val params = windowParams ?: return

        val activeItem = snapshot.selectedItem
        if (activeItem == null || snapshot.items.isEmpty()) {
            mainHandler.removeCallbacks(shrinkWindowRunnable)
            lastRenderedExpanded = false
            card.isExpandedMode = false
            expandedChronometer?.stop()
            root.visibility = View.GONE
            return
        }

        val wasGone = root.visibility != View.VISIBLE
        if (wasGone) {
            root.visibility = View.VISIBLE
        }

        val config = prefsManager.getConfig()
        val expandedChanged = lastRenderedExpanded != snapshot.isExpanded
        lastRenderedExpanded = snapshot.isExpanded
        card.isExpandedMode = snapshot.isExpanded

        if (snapshot.isExpanded) {
            mainHandler.removeCallbacks(shrinkWindowRunnable)
            val expandedWidth = (resources.displayMetrics.widthPixels * 0.92f).toInt()
            if (params.width != expandedWidth) {
                params.width = expandedWidth
                params.x = config.offsetX
                params.y = config.offsetY
                try {
                    windowManager.updateViewLayout(root, params)
                } catch (_: Exception) {
                }
            }
        }

        if (!wasGone && expandedChanged) {
            val transition = TransitionSet().apply {
                addTransition(ChangeBounds())
                addTransition(Fade())
                duration = 250L
                interpolator = AccelerateDecelerateInterpolator()
            }
            TransitionManager.beginDelayedTransition(root, transition)
        }

        if (snapshot.isExpanded) {
            cardBgDrawable?.cornerRadius = dpToPx(28).toFloat()
            val cardLp = card.layoutParams
            cardLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            cardLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            card.layoutParams = cardLp
            val pad16 = dpToPx(16)
            card.setPadding(pad16, pad16, pad16, pad16)
            card.invalidateOutline()

            compactContainer?.visibility = View.GONE
            expandedContainer?.visibility = View.VISIBLE

            bindExpandedContent(snapshot, activeItem)
        } else {
            val compactW = dpToPx(config.widthDp)
            val compactH = dpToPx(config.heightDp)
            cardBgDrawable?.cornerRadius = compactH / 2f
            val cardLp = card.layoutParams
            cardLp.width = compactW
            cardLp.height = compactH
            card.layoutParams = cardLp
            card.setPadding(dpToPx(10), dpToPx(4), dpToPx(10), dpToPx(4))
            card.invalidateOutline()

            expandedContainer?.visibility = View.GONE
            compactContainer?.visibility = View.VISIBLE
            expandedChronometer?.stop()

            bindCompactContent(snapshot, activeItem)

            if (expandedChanged) {
                mainHandler.postDelayed(shrinkWindowRunnable, 270L)
            } else if (params.width != WindowManager.LayoutParams.WRAP_CONTENT) {
                params.width = WindowManager.LayoutParams.WRAP_CONTENT
                try {
                    windowManager.updateViewLayout(root, params)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun applyWindowOffsetAndCompactSize(isExpanded: Boolean) {
        val root = rootOverlay ?: return
        val card = islandCard ?: return
        val params = windowParams ?: return
        val config = prefsManager.getConfig()

        params.x = config.offsetX
        params.y = config.offsetY
        if (isExpanded) {
            params.width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
        } else {
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            val compactW = dpToPx(config.widthDp)
            val compactH = dpToPx(config.heightDp)
            val lp = card.layoutParams
            lp.width = compactW
            lp.height = compactH
            card.layoutParams = lp
            cardBgDrawable?.cornerRadius = compactH / 2f
            card.invalidateOutline()
        }

        if (root.isAttachedToWindow) {
            try {
                windowManager.updateViewLayout(root, params)
            } catch (_: Exception) {
            }
        }
    }

    private fun bindCompactContent(snapshot: IslandSnapshot, item: LiveActivity) {
        applyActivityIcon(compactIcon, item, tintFallback = true)
        compactTitle?.text = item.title
        if (snapshot.items.size > 1) {
            compactCountBadge?.visibility = View.VISIBLE
            compactCountBadge?.text = "${snapshot.selectedIndex + 1}/${snapshot.items.size}"
        } else {
            compactCountBadge?.visibility = View.GONE
        }
    }

    private fun bindExpandedContent(snapshot: IslandSnapshot, item: LiveActivity) {
        renderSwitcherChips(snapshot)

        applyActivityIcon(expandedIcon, item, tintFallback = true)
        expandedTitle?.text = item.title
        if (item.subtitle.isNotBlank()) {
            expandedSubtitle?.visibility = View.VISIBLE
            expandedSubtitle?.text = item.subtitle
        } else {
            expandedSubtitle?.visibility = View.GONE
        }

        if (item.chronometerBase > 0L) {
            expandedChronometer?.visibility = View.VISIBLE
            expandedChronometer?.base = item.chronometerBase
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                expandedChronometer?.isCountDown = item.isCountDown
            }
            expandedChronometer?.start()
        } else {
            expandedChronometer?.stop()
            expandedChronometer?.visibility = View.GONE
        }

        musicControlsGroup?.visibility = View.GONE
        callControlsGroup?.visibility = View.GONE
        torchControlsGroup?.visibility = View.GONE
        hotspotControlsGroup?.visibility = View.GONE
        ongoingControlsGroup?.visibility = View.GONE
        testControlsGroup?.visibility = View.GONE

        when (item.type) {
            ActivityType.MUSIC -> bindMusicControls(item)
            ActivityType.CALL -> bindCallControls(item)
            ActivityType.TORCH -> bindTorchControls(item)
            ActivityType.HOTSPOT -> bindHotspotControls()
            ActivityType.ONGOING -> bindOngoingControls(item)
            ActivityType.TEST -> bindTestControls()
        }
    }

    private fun renderSwitcherChips(snapshot: IslandSnapshot) {
        val row = switcherChipsRow ?: return
        row.removeAllViews()

        for ((index, activity) in snapshot.items.withIndex()) {
            val isSelected = activity.id == snapshot.selectedItem?.id
            val chip = TextView(this).apply {
                text = activity.badgeLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(if (isSelected) Color.BLACK else Color.parseColor("#D4D4D8"))
                setPadding(dpToPx(12), dpToPx(5), dpToPx(12), dpToPx(5))
                background = GradientDrawable().apply {
                    setColor(
                        if (isSelected) Color.WHITE else Color.parseColor("#27272A")
                    )
                    cornerRadius = dpToPx(14).toFloat()
                }
                setOnClickListener {
                    IslandStateManager.selectActivity(activity.id)
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (index < snapshot.items.size - 1) {
                    marginEnd = dpToPx(8)
                }
            }
            row.addView(chip, lp)
        }
    }

    private fun bindMusicControls(item: LiveActivity) {
        musicControlsGroup?.visibility = View.VISIBLE
        val controller = item.mediaController

        btnPlayPause?.setImageResource(
            if (item.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )

        btnPrev?.setOnClickListener {
            try {
                controller?.transportControls?.skipToPrevious()
            } catch (_: Exception) {
            }
        }
        btnPlayPause?.setOnClickListener {
            try {
                if (item.isPlaying) {
                    controller?.transportControls?.pause()
                } else {
                    controller?.transportControls?.play()
                }
            } catch (_: Exception) {
            }
        }
        btnNext?.setOnClickListener {
            try {
                controller?.transportControls?.skipToNext()
            } catch (_: Exception) {
            }
        }
    }

    private fun bindCallControls(item: LiveActivity) {
        callControlsGroup?.visibility = View.VISIBLE
        val actionsRow = callActionButtonsRow ?: return
        actionsRow.removeAllViews()

        for ((index, action) in item.callActions.withIndex()) {
            val btnColor = when {
                action.isAnswer -> Color.parseColor("#22C55E")
                action.isDecline -> Color.parseColor("#EF4444")
                else -> Color.parseColor("#27272A")
            }
            val button = Button(this).apply {
                text = action.label
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(Color.WHITE)
                setPadding(dpToPx(14), dpToPx(6), dpToPx(14), dpToPx(6))
                minHeight = 0
                minimumHeight = 0
                background = GradientDrawable().apply {
                    setColor(btnColor)
                    cornerRadius = dpToPx(18).toFloat()
                }
                setOnClickListener {
                    try {
                        action.pendingIntent.send()
                    } catch (_: Exception) {
                    }
                    IslandStateManager.setExpanded(false)
                }
            }
            val lp = LinearLayout.LayoutParams(
                0,
                dpToPx(38),
                1f
            ).apply {
                if (index < item.callActions.size - 1) {
                    marginEnd = dpToPx(8)
                }
            }
            actionsRow.addView(button, lp)
        }

        updateSpeakerButtonVisual()
        btnSpeakerphone?.setOnClickListener {
            DeviceMonitor.toggleSpeakerphone(this)
            updateSpeakerButtonVisual()
        }
    }

    private fun updateSpeakerButtonVisual() {
        val isOn = DeviceMonitor.isSpeakerphoneOn(this)
        btnSpeakerphone?.apply {
            text = if (isOn) "Speaker: ON" else "Speaker"
            setTextColor(if (isOn) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply {
                setColor(if (isOn) Color.WHITE else Color.parseColor("#27272A"))
                cornerRadius = dpToPx(18).toFloat()
            }
        }
    }

    private fun bindTorchControls(item: LiveActivity) {
        torchControlsGroup?.visibility = View.VISIBLE
        btnTurnOffTorch?.setOnClickListener {
            deviceMonitor.turnOffTorch(item.torchCameraId)
        }
    }

    private fun bindHotspotControls() {
        hotspotControlsGroup?.visibility = View.VISIBLE
        btnHotspotSettings?.setOnClickListener {
            DeviceMonitor.openHotspotSettings(this)
            IslandStateManager.setExpanded(false)
        }
    }

    private fun bindOngoingControls(item: LiveActivity) {
        ongoingControlsGroup?.visibility = View.VISIBLE
        val actionIntent = item.ongoingActionIntent
        if (actionIntent != null) {
            btnOngoingAction?.visibility = View.VISIBLE
            btnOngoingAction?.text = item.ongoingActionLabel?.ifBlank { "Open" } ?: "Open"
            btnOngoingAction?.setOnClickListener {
                try {
                    actionIntent.send()
                } catch (_: Exception) {
                }
                IslandStateManager.setExpanded(false)
            }
        } else {
            btnOngoingAction?.visibility = View.GONE
        }
    }

    private fun bindTestControls() {
        testControlsGroup?.visibility = View.VISIBLE
        btnDismissTest?.setOnClickListener {
            IslandStateManager.removeActivity("test_popup")
        }
    }

    private fun applyActivityIcon(imageView: ImageView?, item: LiveActivity, tintFallback: Boolean) {
        if (imageView == null) return
        if (item.iconBitmap != null) {
            imageView.clearColorFilter()
            imageView.setImageBitmap(item.iconBitmap)
        } else if (item.iconResId != null) {
            imageView.setImageResource(item.iconResId)
            if (tintFallback) {
                val tint = when (item.type) {
                    ActivityType.CALL -> Color.parseColor("#4ADE80")
                    ActivityType.TORCH -> Color.parseColor("#FACC15")
                    ActivityType.HOTSPOT -> Color.parseColor("#38BDF8")
                    ActivityType.MUSIC -> Color.parseColor("#A78BFA")
                    ActivityType.ONGOING -> Color.parseColor("#FB923C")
                    ActivityType.TEST -> Color.parseColor("#60A5FA")
                }
                imageView.setColorFilter(tint)
            }
        } else {
            imageView.setImageResource(R.drawable.ic_island_sparkle)
            imageView.setColorFilter(Color.WHITE)
        }
    }

    private fun openAssociatedApp(item: LiveActivity) {
        val pendingIntent = item.contentIntent
        if (pendingIntent != null) {
            try {
                pendingIntent.send()
                return
            } catch (_: Exception) {
            }
        }

        when (item.type) {
            ActivityType.HOTSPOT -> {
                DeviceMonitor.openHotspotSettings(this)
                return
            }
            ActivityType.TORCH -> {
                DeviceMonitor.openTorchQuickPanelOrCamera(this)
                return
            }
            ActivityType.TEST -> {
                val launch = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                try {
                    startActivity(launch)
                } catch (_: Exception) {
                }
                return
            }
            else -> Unit
        }

        val pkg = item.packageName ?: return
        try {
            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null) {
                startActivity(launchIntent)
            }
        } catch (_: Exception) {
        }
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        @Volatile
        var instance: IslandAccessibilityService? = null
            private set
    }
}
