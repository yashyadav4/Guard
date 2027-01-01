package com.yy.guard

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.core.content.ContextCompat

class GuardAccessibilityService : AccessibilityService() {

    companion object {
        /** The connected service, or null while it is off. Main thread only. */
        var instance: GuardAccessibilityService? = null
            private set
    }

    private data class ActiveSession(
        val pkg: String,
        val appSessionStartMs: Long,
        var sourceBrowserPkg: String? = null,
        var inSection: Boolean = false,
        var sectionSessionStartMs: Long = 0L,
        var appDeadline: Runnable? = null,
        var sectionDeadline: Runnable? = null
    )

    private data class VisibleTarget(
        val mappedPkg: String,
        val inSection: Boolean,
        val isPiP: Boolean,
        val sourceBrowserPkg: String? = null
    )

    private val settingsPackages = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller"
    )

    private val handler = Handler(Looper.getMainLooper())
    private val activeSessions = mutableMapOf<String, ActiveSession>()
    private val lastBrowserMatch = mutableMapOf<String, BrowserDetector.WebMatch>()

    private var lastContentCheckMs: Long = 0L
    private val lastSectionKickMs = mutableMapOf<String, Long>()
    private val lastAppKickMs = mutableMapOf<String, Long>()
    private var lastSettingsKickMs: Long = 0L
    private var lastPaymentHintMs: Long = 0L
    private var suppressOverlayUntilMs: Long = 0L
    private var isLowPowerMode: Boolean? = null

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                runCatching {
                    GuardOverlayManager.hideAll(this@GuardAccessibilityService)
                    lastBrowserMatch.clear()
                    exitAllApps()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        runCatching {
            GuardFont.init(this)
            GuardStore.init(this)

            // Guard against a brief re-bind race right after PaymentPause.start() disables us.
            if (PaymentPause.isJustPaused(this)) {
                PaymentPause.enforceDisabled(this, this)
                return
            }

            GuardStore.setServiceRunning(true)
            PaymentPause.clear(this)
            BrowserDetector.getInstalledBrowsers(this, forceRefresh = true)

            ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            setLowPowerMode(true)
            Log.d("GuardEngine", "=== GUARD ENGINE ONLINE ===")
        }.onFailure {
            Log.e("GuardEngine", "onServiceConnected error", it)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        runCatching { handleEvent(event) }
            .onFailure { Log.e("GuardEngine", "Safe-caught event error", it) }
    }

    private fun handleEvent(event: AccessibilityEvent) {
        val type = event.eventType
        val eventPkg = event.packageName?.toString()

        // Ignore events fired by our own full-screen overlay or row shield
        if (GuardOverlayManager.isAnyShowing && eventPkg == packageName) return

        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventPkg != null &&
            eventPkg in PaymentPause.getPaymentApps(this)
        ) {
            if (maybePauseForPaymentApp()) return
        }

        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            if (eventPkg != null &&
                type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                SectionDetector.IGNORED_OVERLAY_PREFIXES.any { eventPkg.startsWith(it) }
            ) {
                return
            }
            syncVisibleWindows()
            return
        }

        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val browsers = BrowserDetector.getInstalledBrowsers(this)
            val inSettings = GuardStore.isPinLocked(this) && eventPkg in settingsPackages
            val inBrowser = eventPkg in browsers
            val inTrackedApp = eventPkg in SectionDetector.TRACKED_APPS

            if (!inTrackedApp && !inBrowser && !inSettings) return

            // Adaptive battery throttle:
            // - Settings scrolling (for smooth row shield): 120ms
            // - Tracked apps or active blocked web tab: 400ms
            // - Safe website browsing (studying/reading): 750ms
            val throttleMs = when {
                inSettings -> 120L
                inBrowser && lastBrowserMatch[eventPkg] == null -> 750L
                else -> 400L
            }

            val now = SystemClock.elapsedRealtime()
            if (now - lastContentCheckMs < throttleMs) return
            lastContentCheckMs = now

            syncVisibleWindows()
        }
    }

    private fun syncVisibleWindows() {
        val allWindows = windows ?: return
        val browsers = BrowserDetector.getInstalledBrowsers(this)
        val paymentApps = PaymentPause.getPaymentApps(this)

        val visibleTargets = mutableMapOf<String, VisibleTarget>()
        val visibleBrowsers = mutableSetOf<String>()
        var hasSafeAppVisible = false
        var paymentAppVisible = false
        var settingsRoot: AccessibilityNodeInfo? = null

        for (window in allWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = window.root ?: continue
            val pkg = root.packageName?.toString() ?: continue

            if (pkg in paymentApps) {
                paymentAppVisible = true
            }

            when {
                pkg in SectionDetector.TRACKED_APPS -> {
                    val bounds = Rect()
                    window.getBoundsInScreen(bounds)
                    val isPiP = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        window.isInPictureInPictureMode
                    if (!isPiP && (bounds.width() < 150 || bounds.height() < 150)) continue

                    val limits = GuardStore.getEffectiveLimits(this, pkg)
                    val inSection = limits.hasSection &&
                            !isPiP &&
                            SectionDetector.isInShortFormSection(pkg, root, bounds)

                    visibleTargets[pkg] = VisibleTarget(
                        mappedPkg = pkg,
                        inSection = inSection,
                        isPiP = isPiP,
                        sourceBrowserPkg = null
                    )
                }

                pkg in browsers -> {
                    visibleBrowsers.add(pkg)
                    val match: BrowserDetector.WebMatch? = when (val res = BrowserDetector.inspectBrowserWindow(pkg, root)) {
                        is BrowserDetector.UrlInspectResult.BlockedMatch -> {
                            lastBrowserMatch[pkg] = res.match
                            res.match
                        }
                        is BrowserDetector.UrlInspectResult.SafeUrl -> {
                            lastBrowserMatch.remove(pkg)
                            null
                        }
                        is BrowserDetector.UrlInspectResult.NoUrlBarVisible -> {
                            lastBrowserMatch[pkg]
                        }
                    }

                    if (match != null) {
                        if (match.mappedPkg !in visibleTargets) {
                            visibleTargets[match.mappedPkg] = VisibleTarget(
                                mappedPkg = match.mappedPkg,
                                inSection = match.isSection,
                                isPiP = false,
                                sourceBrowserPkg = pkg
                            )
                        }
                    } else {
                        hasSafeAppVisible = true
                    }
                }

                else -> {
                    if (pkg in settingsPackages) {
                        settingsRoot = root
                    }
                    if (!SectionDetector.IGNORED_OVERLAY_PREFIXES.any { pkg.startsWith(it) }) {
                        hasSafeAppVisible = true
                    }
                }
            }
        }

        if (paymentAppVisible && maybePauseForPaymentApp()) {
            return
        }

        for (browserPkg in lastBrowserMatch.keys.toList()) {
            if (browserPkg !in visibleBrowsers) {
                lastBrowserMatch.remove(browserPkg)
            }
        }

        // Surgical Settings Watchdog (runs ONLY when Friend PIN Lock is ON)
        val pinLocked = GuardStore.isPinLocked(this)
        if (pinLocked && settingsRoot != null) {
            checkSettingsTampering(settingsRoot)
        } else if (GuardOverlayManager.isRowShieldShowing) {
            GuardOverlayManager.hideRowShield(this)
        }

        if (!GuardOverlayManager.isShowing || hasSafeAppVisible) {
            for (pkg in activeSessions.keys.toList()) {
                if (pkg !in visibleTargets) {
                    exitTrackedApp(pkg)
                }
            }
        }

        var blockedNonPiP: Pair<EffectiveLimits, String?>? = null

        for ((pkg, target) in visibleTargets) {
            val limits = GuardStore.getEffectiveLimits(this, pkg)

            if (!limits.isEnabled) {
                if (pkg in activeSessions) exitTrackedApp(pkg)
                continue
            }

            if (limits.isAppBlocked) {
                if (pkg in activeSessions) exitTrackedApp(pkg)
                if (target.isPiP) {
                    pauseMediaPlayback()
                } else {
                    blockedNonPiP = limits to target.sourceBrowserPkg
                }
                continue
            }

            val session = activeSessions[pkg] ?: enterTrackedApp(pkg, limits, target.sourceBrowserPkg)
            session.sourceBrowserPkg = target.sourceBrowserPkg

            if (target.inSection && limits.hasSection) {
                if (limits.isSectionBlocked) {
                    if (session.inSection) exitSection(session)
                    kickSectionOnly(pkg, limits.sectionName)
                } else if (!session.inSection) {
                    enterSection(session, limits.sectionRemainingMs)
                }
            } else if (session.inSection) {
                exitSection(session)
            }
        }

        val now = SystemClock.elapsedRealtime()
        if (blockedNonPiP != null) {
            if (now >= suppressOverlayUntilMs) {
                enforceFullAppBlock(blockedNonPiP.first, blockedNonPiP.second)
            }
        } else if (GuardOverlayManager.isShowing && hasSafeAppVisible) {
            GuardOverlayManager.hide(this)
        }

        val watchingSettings = pinLocked && settingsRoot != null
        val stayAwake = visibleTargets.isNotEmpty() ||
                visibleBrowsers.isNotEmpty() ||
                GuardOverlayManager.isAnyShowing ||
                watchingSettings
        setLowPowerMode(idle = !stayAwake)
    }

    /**
     * Surgical Settings Protection:
     * 1. Leaves "Installed apps" & "Apps" lists OPEN so you can grant permissions to ANY other app.
     * 2. Bounces back ONLY inside Guard's own Accessibility detail, App Info, or Uninstall prompt.
     * 3. On Samsung's "Appear on top" inline-toggle list, masks ONLY Guard's single row!
     */
    private fun checkSettingsTampering(root: AccessibilityNodeInfo) {
        val screenH = resources.displayMetrics.heightPixels

        // CASE 1: Guard's own Accessibility Service detail page (matched via unique description or shortcut toggle)
        val hasUniqueServiceDesc = !root.findAccessibilityNodeInfosByText("Detects Reels and Shorts").isNullOrEmpty()
        val hasGuardServiceInHeader = findExactVisibleNode(root, "Guard Focus Engine")?.let { node ->
            val r = Rect()
            node.getBoundsInScreen(r)
            r.top < screenH / 3
        } == true

        if (hasUniqueServiceDesc || hasGuardServiceInHeader) {
            GuardOverlayManager.hideRowShield(this)
            bounceOutOfSettings()
            return
        }

        // CASE 2: Guard's App Info page or Uninstall confirmation dialog
        // (Exact text "AppBlocker" prevents false positives on other apps!)
        val exactGuardNode = findExactVisibleNode(root, "AppBlocker")
        if (exactGuardNode != null) {
            val isAppInfoOrUninstall = listOf(
                "Force stop",
                "Uninstall",
                "Do you want to uninstall",
                "Clear data"
            ).any { keyword ->
                !root.findAccessibilityNodeInfosByText(keyword).isNullOrEmpty()
            }

            if (isAppInfoOrUninstall) {
                GuardOverlayManager.hideRowShield(this)
                bounceOutOfSettings()
                return
            }
        }

        // CASE 3: Inline-toggle lists like "Appear on top" / "Display over other apps"
        // Cover ONLY Guard's row so every other app's switch remains 100% usable!
        val isOverlayList = !root.findAccessibilityNodeInfosByText("Appear on top").isNullOrEmpty() ||
                !root.findAccessibilityNodeInfosByText("Display over other apps").isNullOrEmpty()

        if (isOverlayList && exactGuardNode != null) {
            val rowRect = findRowContainerBounds(exactGuardNode, screenH)
            if (rowRect != null && rowRect.bottom > 0 && rowRect.top < screenH) {
                GuardOverlayManager.showRowShield(this, rowRect)
                return
            }
        }

        // Not on a Guard-protected screen or Guard's row is scrolled off-screen -> hide mask
        GuardOverlayManager.hideRowShield(this)
    }

    /**
     * Finds a visible node whose text matches [exactText] strictly (case-insensitive, trimmed).
     */
    private fun findExactVisibleNode(root: AccessibilityNodeInfo, exactText: String): AccessibilityNodeInfo? {
        val candidates = root.findAccessibilityNodeInfosByText(exactText) ?: return null
        for (node in candidates) {
            if (!node.isVisibleToUser) continue
            val text = node.text?.toString()?.trim()
            if (text.equals(exactText, ignoreCase = true)) {
                return node
            }
        }
        return null
    }

    /**
     * Walks up from the "Guard" label to its full horizontal list row (stopping before the whole RecyclerView).
     */
    private fun findRowContainerBounds(labelNode: AccessibilityNodeInfo, screenH: Int): Rect? {
        val maxRowHeight = (screenH * 0.16f).toInt()
        val bestRect = Rect()
        labelNode.getBoundsInScreen(bestRect)

        var current: AccessibilityNodeInfo? = labelNode.parent
        var steps = 0
        while (current != null && steps < 4) {
            val r = Rect()
            current.getBoundsInScreen(r)
            if (r.height() in 1..maxRowHeight && r.width() >= bestRect.width()) {
                bestRect.set(r)
            } else if (r.height() > maxRowHeight) {
                break
            }
            current = current.parent
            steps++
        }
        return if (bestRect.height() > 0) bestRect else null
    }

    private fun bounceOutOfSettings() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastSettingsKickMs < 1200L) return
        lastSettingsKickMs = now

        performGlobalAction(GLOBAL_ACTION_BACK)
        Toast.makeText(this, "Guard: Protected by Friend PIN", Toast.LENGTH_SHORT).show()
    }

    private fun enterTrackedApp(
        pkg: String,
        limits: EffectiveLimits,
        sourceBrowserPkg: String?
    ): ActiveSession {
        val session = ActiveSession(
            pkg = pkg,
            appSessionStartMs = SystemClock.elapsedRealtime(),
            sourceBrowserPkg = sourceBrowserPkg
        )
        val deadline = Runnable { runCatching { onAppDeadlineReached(pkg) } }
        session.appDeadline = deadline
        activeSessions[pkg] = session

        handler.postDelayed(deadline, limits.totalRemainingMs)
        return session
    }

    private fun exitTrackedApp(pkg: String) {
        val session = activeSessions.remove(pkg) ?: return
        val now = SystemClock.elapsedRealtime()

        session.appDeadline?.let { handler.removeCallbacks(it) }
        session.sectionDeadline?.let { handler.removeCallbacks(it) }

        val appElapsed = (now - session.appSessionStartMs).coerceAtLeast(0L)
        val sectionElapsed = if (session.inSection) {
            (now - session.sectionSessionStartMs).coerceAtLeast(0L)
        } else 0L

        GuardStore.addUsage(this, pkg, addSectionMs = sectionElapsed, addTotalMs = appElapsed)
    }

    private fun exitAllApps() {
        for (pkg in activeSessions.keys.toList()) {
            exitTrackedApp(pkg)
        }
        setLowPowerMode(idle = true)
    }

    private fun enterSection(session: ActiveSession, remainingSectionMs: Long) {
        session.inSection = true
        session.sectionSessionStartMs = SystemClock.elapsedRealtime()

        session.sectionDeadline?.let { handler.removeCallbacks(it) }
        val deadline = Runnable { runCatching { onSectionDeadlineReached(session.pkg) } }
        session.sectionDeadline = deadline
        handler.postDelayed(deadline, remainingSectionMs)
    }

    private fun exitSection(session: ActiveSession) {
        if (!session.inSection) return

        val elapsed = (SystemClock.elapsedRealtime() - session.sectionSessionStartMs).coerceAtLeast(0L)
        session.sectionDeadline?.let { handler.removeCallbacks(it) }
        session.sectionDeadline = null
        session.inSection = false

        GuardStore.addUsage(this, session.pkg, addSectionMs = elapsed)
    }

    private fun onSectionDeadlineReached(pkg: String) {
        val session = activeSessions[pkg] ?: return
        if (!session.inSection) return

        val elapsed = (SystemClock.elapsedRealtime() - session.sectionSessionStartMs).coerceAtLeast(0L)
        session.inSection = false
        session.sectionDeadline = null
        GuardStore.addUsage(this, pkg, addSectionMs = elapsed)

        var limits = GuardStore.getEffectiveLimits(this, pkg)
        if (!limits.isSectionBlocked && limits.sectionRemainingMs in 1..250L) {
            GuardStore.addUsage(this, pkg, addSectionMs = limits.sectionRemainingMs)
            limits = GuardStore.getEffectiveLimits(this, pkg)
        }
        if (!limits.isSectionBlocked) return

        kickSectionOnly(pkg, limits.sectionName)
    }

    private fun onAppDeadlineReached(pkg: String) {
        val sourceBrowser = activeSessions[pkg]?.sourceBrowserPkg
        if (pkg !in activeSessions) return
        exitTrackedApp(pkg)

        var limits = GuardStore.getEffectiveLimits(this, pkg)
        if (!limits.isAppBlocked && limits.totalRemainingMs in 1..250L) {
            GuardStore.addUsage(this, pkg, addTotalMs = limits.totalRemainingMs)
            limits = GuardStore.getEffectiveLimits(this, pkg)
        }
        if (!limits.isAppBlocked) return

        enforceFullAppBlock(limits, sourceBrowser)
    }

    private fun enforceFullAppBlock(limits: EffectiveLimits, sourceBrowserPkg: String?) {
        val lockKey = if (sourceBrowserPkg != null) "${limits.packageName}_web_$sourceBrowserPkg" else limits.packageName
        if (GuardOverlayManager.isShowing && GuardOverlayManager.currentPkg == lockKey) return

        pauseMediaPlayback()

        val isWeb = sourceBrowserPkg != null
        val title = when {
            limits.isCombined -> "DAILY POOL LOCKED"
            isWeb -> "${limits.displayName} WEB LOCKED"
            else -> "${limits.displayName} LOCKED"
        }
        val subtitle = if (isWeb) {
            "Blocked across native app & browsers. Tap below to leave this site."
        } else if (limits.isCombined) {
            "Combined social media timer reached. Come back tomorrow."
        } else {
            "${limits.displayName} daily timer finished. Come back tomorrow."
        }

        if (Settings.canDrawOverlays(this)) {
            GuardOverlayManager.show(
                context = this,
                pkg = lockKey,
                title = title,
                subtitle = subtitle,
                buttonLabel = if (isWeb) "LEAVE SITE" else "LEAVE APP",
                onLeaveClicked = {
                    suppressOverlayUntilMs = SystemClock.elapsedRealtime() + 1500L
                    pauseMediaPlayback()
                    GuardOverlayManager.hide(this)
                    if (sourceBrowserPkg != null) {
                        lastBrowserMatch.remove(sourceBrowserPkg)
                        val redirected = runCatching {
                            val safeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).apply {
                                setPackage(sourceBrowserPkg)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            startActivity(safeIntent)
                        }.isSuccess
                        if (!redirected) {
                            handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 150L)
                        }
                    } else {
                        handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 150L)
                    }
                }
            )
        } else {
            val now = SystemClock.elapsedRealtime()
            val lastKick = lastAppKickMs[limits.packageName] ?: 0L
            if (now - lastKick < 1500L) return
            lastAppKickMs[limits.packageName] = now

            handler.postDelayed({
                performGlobalAction(GLOBAL_ACTION_HOME)
                Toast.makeText(this, "Guard: $title", Toast.LENGTH_SHORT).show()
            }, 150L)
        }
    }

    private fun kickSectionOnly(pkg: String, sectionName: String) {
        val now = SystemClock.elapsedRealtime()
        val lastKick = lastSectionKickMs[pkg] ?: 0L
        if (now - lastKick < 1500L) return
        lastSectionKickMs[pkg] = now

        performGlobalAction(GLOBAL_ACTION_BACK)
        Toast.makeText(this, "Guard: $sectionName time is up", Toast.LENGTH_SHORT).show()
    }

    private fun pauseMediaPlayback() {
        runCatching {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()

                val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener { }
                    .build()

                audioManager.requestAudioFocus(focusRequest)
                handler.postDelayed({
                    runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
                }, 600L)
            } else {
                @Suppress("DEPRECATION")
                val listener = AudioManager.OnAudioFocusChangeListener { }
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    listener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
                handler.postDelayed({
                    @Suppress("DEPRECATION")
                    runCatching { audioManager.abandonAudioFocus(listener) }
                }, 600L)
            }
        }
    }

    private fun setLowPowerMode(idle: Boolean) {
        if (isLowPowerMode == idle) return
        runCatching {
            val info = serviceInfo ?: return
            info.eventTypes = if (idle) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED
            } else {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                        AccessibilityEvent.TYPE_WINDOWS_CHANGED or
                        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            }
            info.flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            serviceInfo = info
            isLowPowerMode = idle
        }
    }

    /** Called by [PaymentPause] right before disabling the service to flush usage and clear overlays. */
    fun prepareForPaymentPause() {
        runCatching {
            GuardOverlayManager.hideAll(this)
            lastBrowserMatch.clear()
            exitAllApps()
        }
    }

    private fun maybePauseForPaymentApp(): Boolean {
        if (PaymentPause.pausedUntil(this) != 0L) return true
        val message = PaymentPause.startAutomatically(this) ?: return false
        val paused = PaymentPause.pausedUntil(this) != 0L
        val now = SystemClock.elapsedRealtime()
        if (paused || lastPaymentHintMs == 0L || now - lastPaymentHintMs > 30_000L) {
            lastPaymentHintMs = now
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
        return paused
    }

    override fun onInterrupt() {
        runCatching {
            GuardOverlayManager.hideAll(this)
            lastBrowserMatch.clear()
            exitAllApps()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        runCatching {
            GuardOverlayManager.hideAll(this)
            lastBrowserMatch.clear()
            exitAllApps()
            GuardStore.setServiceRunning(false)
            unregisterReceiver(screenOffReceiver)
        }
    }
}