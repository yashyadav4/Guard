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

    private data class ActiveSession(
        val pkg: String,
        val appSessionStartMs: Long,
        var inSection: Boolean = false,
        var sectionSessionStartMs: Long = 0L,
        var appDeadline: Runnable? = null,
        var sectionDeadline: Runnable? = null
    )

    private data class VisibleWindowData(
        val root: AccessibilityNodeInfo,
        val bounds: Rect,
        val isPiP: Boolean
    )

    private val settingsPackages = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller"
    )

    private val handler = Handler(Looper.getMainLooper())
    private val activeSessions = mutableMapOf<String, ActiveSession>()

    private var lastContentCheckMs: Long = 0L
    private val lastSectionKickMs = mutableMapOf<String, Long>()
    private val lastAppKickMs = mutableMapOf<String, Long>()
    private var lastSettingsKickMs: Long = 0L
    private var suppressOverlayUntilMs: Long = 0L
    private var isLowPowerMode: Boolean? = null

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                runCatching {
                    GuardOverlayManager.hide(this@GuardAccessibilityService)
                    exitAllApps()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        runCatching {
            GuardFont.init(this)
            GuardStore.init(this)
            GuardStore.setServiceRunning(true)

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
        // Crash armor: a single bad Samsung window event must NEVER crash and disable the service
        runCatching { handleEvent(event) }
            .onFailure { Log.e("GuardEngine", "Safe-caught event error", it) }
    }

    private fun handleEvent(event: AccessibilityEvent) {
        val type = event.eventType
        val eventPkg = event.packageName?.toString()

        if (GuardOverlayManager.isShowing && eventPkg == packageName) return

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
            val isWatched = eventPkg != null && (
                    eventPkg in SectionDetector.TRACKED_APPS ||
                            (GuardStore.isPinLocked(this) && eventPkg in settingsPackages)
                    )
            if (!isWatched) return

            val now = SystemClock.elapsedRealtime()
            if (now - lastContentCheckMs < 400L) return
            lastContentCheckMs = now

            syncVisibleWindows()
        }
    }

    private fun syncVisibleWindows() {
        val allWindows = windows ?: return
        val visibleTracked = mutableMapOf<String, VisibleWindowData>()
        var hasSafeAppVisible = false
        var settingsRoot: AccessibilityNodeInfo? = null

        for (window in allWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = window.root ?: continue
            val pkg = root.packageName?.toString() ?: continue

            if (pkg in SectionDetector.TRACKED_APPS) {
                val bounds = Rect()
                window.getBoundsInScreen(bounds)
                val isPiP = window.isInPictureInPictureMode
                if (!isPiP && (bounds.width() < 150 || bounds.height() < 150)) continue
                visibleTracked[pkg] = VisibleWindowData(root, bounds, isPiP)
            } else {
                if (pkg in settingsPackages) {
                    settingsRoot = root
                }
                if (!SectionDetector.IGNORED_OVERLAY_PREFIXES.any { pkg.startsWith(it) }) {
                    hasSafeAppVisible = true
                }
            }
        }

        // Anti-tampering Settings Watchdog (ONLY runs when Friend PIN Lock is active)
        val pinLocked = GuardStore.isPinLocked(this)
        if (pinLocked && settingsRoot != null) {
            checkSettingsTampering(settingsRoot)
        }

        if (!GuardOverlayManager.isShowing || hasSafeAppVisible) {
            for (pkg in activeSessions.keys.toList()) {
                if (pkg !in visibleTracked) {
                    exitTrackedApp(pkg)
                }
            }
        }

        var blockedNonPiP: EffectiveLimits? = null

        for ((pkg, winData) in visibleTracked) {
            val limits = GuardStore.getEffectiveLimits(this, pkg)

            if (!limits.isEnabled) {
                if (pkg in activeSessions) exitTrackedApp(pkg)
                continue
            }

            if (limits.isAppBlocked) {
                if (pkg in activeSessions) exitTrackedApp(pkg)
                if (winData.isPiP) {
                    pauseMediaPlayback()
                } else {
                    blockedNonPiP = limits
                }
                continue
            }

            val session = activeSessions[pkg] ?: enterTrackedApp(pkg, limits)

            val currentlyInSection = limits.hasSection &&
                    !winData.isPiP &&
                    SectionDetector.isInShortFormSection(pkg, winData.root, winData.bounds)

            if (currentlyInSection) {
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
                enforceFullAppBlock(blockedNonPiP)
            }
        } else if (GuardOverlayManager.isShowing && hasSafeAppVisible) {
            GuardOverlayManager.hide(this)
        }

        val watchingSettings = pinLocked && settingsRoot != null
        setLowPowerMode(idle = visibleTracked.isEmpty() && !GuardOverlayManager.isShowing && !watchingSettings)
    }

    /**
     * Blocks disabling Accessibility, Appear on top, Force Stop, or Uninstalling Guard
     * inside Android Settings while Friend PIN Lock is active. Leaves Wi-Fi/Sound/etc. alone.
     */
    private fun checkSettingsTampering(settingsRoot: AccessibilityNodeInfo) {
        val guardNodes = settingsRoot.findAccessibilityNodeInfosByText("Guard")
        if (guardNodes.isNullOrEmpty()) return

        val dangerKeywords = listOf(
            "Focus Engine",
            "Force stop",
            "Uninstall",
            "Appear on top",
            "Accessibility",
            "Installed apps"
        )
        val isTamperPage = dangerKeywords.any { word ->
            !settingsRoot.findAccessibilityNodeInfosByText(word).isNullOrEmpty()
        }
        if (!isTamperPage) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastSettingsKickMs < 1200L) return
        lastSettingsKickMs = now

        performGlobalAction(GLOBAL_ACTION_BACK)
        Toast.makeText(this, "Guard: Settings locked by Friend PIN", Toast.LENGTH_SHORT).show()
    }

    private fun enterTrackedApp(pkg: String, limits: EffectiveLimits): ActiveSession {
        val session = ActiveSession(
            pkg = pkg,
            appSessionStartMs = SystemClock.elapsedRealtime()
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
        if (pkg !in activeSessions) return
        exitTrackedApp(pkg)

        var limits = GuardStore.getEffectiveLimits(this, pkg)
        if (!limits.isAppBlocked && limits.totalRemainingMs in 1..250L) {
            GuardStore.addUsage(this, pkg, addTotalMs = limits.totalRemainingMs)
            limits = GuardStore.getEffectiveLimits(this, pkg)
        }
        if (!limits.isAppBlocked) return

        enforceFullAppBlock(limits)
    }

    private fun enforceFullAppBlock(limits: EffectiveLimits) {
        if (GuardOverlayManager.isShowing && GuardOverlayManager.currentPkg == limits.packageName) return

        pauseMediaPlayback()

        val title = if (limits.isCombined) "DAILY POOL LOCKED" else "${limits.displayName} LOCKED"
        val subtitle = if (limits.isCombined) {
            "Combined social media timer reached. Come back tomorrow."
        } else {
            "${limits.displayName} daily timer finished. Come back tomorrow."
        }

        if (Settings.canDrawOverlays(this)) {
            GuardOverlayManager.show(
                context = this,
                pkg = limits.packageName,
                title = title,
                subtitle = subtitle,
                onLeaveClicked = {
                    suppressOverlayUntilMs = SystemClock.elapsedRealtime() + 1500L
                    pauseMediaPlayback()
                    GuardOverlayManager.hide(this)
                    handler.postDelayed({
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    }, 150L)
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

    override fun onInterrupt() {
        runCatching {
            GuardOverlayManager.hide(this)
            exitAllApps()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching {
            GuardOverlayManager.hide(this)
            exitAllApps()
            GuardStore.setServiceRunning(false)
            unregisterReceiver(screenOffReceiver)
        }
    }
}