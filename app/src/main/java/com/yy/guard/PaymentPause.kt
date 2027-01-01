package com.yy.guard

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Payment and banking apps may refuse to run while an accessibility service is enabled.
 * This genuinely disables Guard's accessibility service (and clears ACCESSIBILITY_ENABLED
 * when no other service is active) for a few minutes, then turns it back on.
 *
 * Turning it back on without a trip to Settings needs WRITE_SECURE_SETTINGS, granted once over adb:
 *   adb shell pm grant com.yy.guard android.permission.WRITE_SECURE_SETTINGS
 */
object PaymentPause {
    const val DURATION_MS = 5 * 60_000L
    private const val JUST_PAUSED_GUARD_MS = 8_000L

    /** Default apps that trigger auto-pause. Users can customize this list in Shield > Payment apps. */
    val PAYMENT_APPS = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay (India)
        "com.google.android.apps.walletnfcrel",   // Google Wallet
        "com.phonepe.app",                        // PhonePe
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp"                      // BHIM
    )

    data class PaymentAppCandidate(
        val packageName: String,
        val label: String,
        val isUpiHandler: Boolean,
        val isSelected: Boolean
    )

    private const val PREFS_NAME = "guard_usage_prefs"
    private const val KEY_UNTIL = "payment_pause_until"
    private const val KEY_PAUSED_AT = "payment_pause_started_at"
    private const val KEY_PAYMENT_APPS = "payment_apps_list"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun adbGrantCommand(context: Context): String =
        "adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"

    fun canAutoResume(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED

    /** Optional Usage Access permission: lets AppBlocker resume shortly after the payment app leaves the screen. */
    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun pausedUntil(context: Context): Long = prefs(context).getLong(KEY_UNTIL, 0L)

    fun remainingPauseMs(context: Context): Long {
        val until = pausedUntil(context)
        if (until == 0L) return 0L
        return (until - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    /** True only right after start(), to avoid a re-bind race during teardown without blocking manual re-enable. */
    fun isJustPaused(context: Context): Boolean {
        val p = prefs(context)
        val until = p.getLong(KEY_UNTIL, 0L)
        val pausedAt = p.getLong(KEY_PAUSED_AT, 0L)
        if (until == 0L || pausedAt == 0L) return false
        val now = System.currentTimeMillis()
        return now < until && (now - pausedAt) in 0L..JUST_PAUSED_GUARD_MS
    }

    /** Returns the user-selected payment apps (defaults to [PAYMENT_APPS]), never allowing tracked apps or Guard itself. */
    fun getPaymentApps(context: Context): Set<String> {
        val saved = prefs(context).getStringSet(KEY_PAYMENT_APPS, null) ?: PAYMENT_APPS
        return saved.filterNot { it in SectionDetector.TRACKED_APPS || it == context.packageName }.toSet()
    }

    fun setPaymentAppEnabled(context: Context, pkg: String, enabled: Boolean): Boolean {
        if (GuardStore.isPinLocked(context)) return false
        if (pkg in SectionDetector.TRACKED_APPS || pkg == context.packageName) return false
        val updated = getPaymentApps(context).toMutableSet()
        if (enabled) updated.add(pkg) else updated.remove(pkg)
        prefs(context).edit().putStringSet(KEY_PAYMENT_APPS, updated).apply()
        GuardStore.refreshSystemHealth(context)
        return true
    }

    fun resetPaymentApps(context: Context): Boolean {
        if (GuardStore.isPinLocked(context)) return false
        prefs(context).edit().remove(KEY_PAYMENT_APPS).apply()
        GuardStore.refreshSystemHealth(context)
        return true
    }

    /** Lists launchable installed apps for the picker, surfacing selected and UPI-capable apps first. */
    fun getSelectableApps(context: Context): List<PaymentAppCandidate> {
        val pm = context.packageManager
        val selected = getPaymentApps(context)

        val upiPackages = runCatching {
            val upiIntent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(upiIntent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        }.getOrDefault(emptySet())

        val launcherApps = runCatching {
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }.getOrDefault(emptyList())

        val byPkg = linkedMapOf<String, PaymentAppCandidate>()
        for (info in launcherApps) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg in byPkg || pkg in SectionDetector.TRACKED_APPS || pkg == context.packageName) continue
            val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg).ifBlank { pkg }
            byPkg[pkg] = PaymentAppCandidate(
                packageName = pkg,
                label = label,
                isUpiHandler = pkg in upiPackages,
                isSelected = pkg in selected
            )
        }

        // Keep any selected default/custom package visible even if it lacks a launcher icon
        for (pkg in selected) {
            if (pkg in byPkg || pkg in SectionDetector.TRACKED_APPS || pkg == context.packageName) continue
            val label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg).ifBlank { pkg }
            byPkg[pkg] = PaymentAppCandidate(
                packageName = pkg,
                label = label,
                isUpiHandler = pkg in upiPackages,
                isSelected = true
            )
        }

        return byPkg.values.sortedWith(
            compareByDescending<PaymentAppCandidate> { it.isSelected }
                .thenByDescending { it.isUpiHandler }
                .thenBy { it.label.lowercase() }
        )
    }

    /** True if Guard's accessibility service appears in ENABLED_ACCESSIBILITY_SERVICES (even if ACCESSIBILITY_ENABLED == 0). */
    fun isServiceListedInSettings(context: Context): Boolean {
        val self = ComponentName(context, GuardAccessibilityService::class.java)
        val raw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return raw.split(':')
            .filter { it.isNotBlank() }
            .any { ComponentName.unflattenFromString(it) == self }
    }

    /** True when Android considers Guard's accessibility service actively enabled (what payment apps check). */
    fun isServiceEnabledInSettings(context: Context): Boolean {
        val globallyEnabled = Settings.Secure.getInt(
            context.contentResolver,
            Settings.Secure.ACCESSIBILITY_ENABLED,
            0
        ) == 1
        return globallyEnabled && isServiceListedInSettings(context)
    }

    /** Starts a pause if allowed. Returns the message to show the user. */
    fun start(context: Context): String {
        val service = GuardAccessibilityService.instance
        val listedInSettings = isServiceListedInSettings(context)

        // Check true system state instead of relying only on the in-memory singleton.
        if (service == null && !listedInSettings) {
            GuardStore.setServiceRunning(false)
            GuardStore.refreshSystemHealth(context)
            return "AppBlocker's engine is already off"
        }

        val autoResume = canAutoResume(context)
        val pinned = GuardStore.isPinLocked(context)

        // Without auto-resume a pause would never end, which would defeat the Friend PIN.
        if (pinned && !autoResume) {
            return "Needs one-time auto-resume setup, or your friend's PIN"
        }

        if (autoResume) {
            val p = prefs(context)
            val now = System.currentTimeMillis()
            val until = now + DURATION_MS

            // Persist pause window and schedule auto-resume BEFORE disabling the service.
            p.edit()
                .putLong(KEY_UNTIL, until)
                .putLong(KEY_PAUSED_AT, now)
                .commit()
            scheduleResume(context, until)

            enforceDisabled(context, service)
            if (hasUsageAccess(context)) {
                startExitMonitor(context)
                return "AppBlocker paused — resumes after you leave the payment app (max ${DURATION_MS / 60_000L} min)."
            }
            return "AppBlocker paused for ${DURATION_MS / 60_000L} min. Close & reopen payment app if it still warns."
        }

        // Manual pause without WRITE_SECURE_SETTINGS (only reachable when Friend PIN is off).
        if (service == null) {
            return "Open Accessibility settings to turn AppBlocker off (auto-resume not set up)."
        }
        service.prepareForPaymentPause()
        GuardOverlayManager.hideAll(context)
        service.disableSelf()
        GuardStore.refreshSystemHealth(context)
        GuardStore.setServiceRunning(false)
        requestTileUpdate(context)
        return "AppBlocker is off. Turn it back on in Accessibility after paying."
    }

    /**
     * Called when a payment app opens. Returns a message to show, or null if nothing needs to be shown.
     * Refuses to auto-disable without WRITE_SECURE_SETTINGS so Guard is never silently left off forever.
     */
    fun startAutomatically(context: Context): String? {
        if (pausedUntil(context) != 0L) return null
        if (!canAutoResume(context)) {
            return "Auto-pause needs one-time setup — use Shield > Pause for payment"
        }
        return start(context)
    }

    /**
     * Synchronously strips Guard from ENABLED_ACCESSIBILITY_SERVICES (preserving TalkBack and other
     * services), sets ACCESSIBILITY_ENABLED=0 if nothing else remains, hides overlays, and calls disableSelf().
     */
    fun enforceDisabled(
        context: Context,
        service: GuardAccessibilityService? = GuardAccessibilityService.instance
    ) {
        service?.prepareForPaymentPause()
        GuardOverlayManager.hideAll(context)

        if (canAutoResume(context)) {
            runCatching {
                val resolver = context.contentResolver
                val self = ComponentName(context, GuardAccessibilityService::class.java)
                val remaining = Settings.Secure
                    .getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                    .orEmpty()
                    .split(':')
                    .filter { it.isNotBlank() && ComponentName.unflattenFromString(it) != self }

                Settings.Secure.putString(
                    resolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    remaining.joinToString(":")
                )
                if (remaining.isEmpty()) {
                    Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
                }
            }.onFailure {
                Log.e("GuardEngine", "Could not strip accessibility service during payment pause", it)
            }
        }

        service?.disableSelf()
        if (service == null) {
            GuardStore.setServiceRunning(false)
        }
        GuardStore.refreshSystemHealth(context)
        requestTileUpdate(context)
    }

    /** Ends the pause and switches the accessibility service back on. Returns true on success. */
    fun resume(context: Context): Boolean {
        if (!canAutoResume(context)) {
            clear(context)
            return false
        }
        val ok = runCatching {
            val resolver = context.contentResolver
            val self = ComponentName(context, GuardAccessibilityService::class.java)
            // Keep every other enabled service (TalkBack, etc.) untouched.
            val enabled = Settings.Secure
                .getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
                .split(':')
                .filter { it.isNotBlank() }
            if (enabled.none { ComponentName.unflattenFromString(it) == self }) {
                Settings.Secure.putString(
                    resolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    (enabled + self.flattenToString()).joinToString(":")
                )
            }
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            isServiceEnabledInSettings(context)
        }.onFailure {
            Log.e("GuardEngine", "Could not resume after payment pause", it)
        }.getOrDefault(false)

        if (ok) {
            clear(context)
        } else {
            GuardStore.refreshSystemHealth(context)
            requestTileUpdate(context)
        }
        return ok
    }

    /** Safety net for a missed alarm, or a clock that was moved back/forward during a pause. */
    fun resumeIfDue(context: Context) {
        val p = prefs(context)
        val until = p.getLong(KEY_UNTIL, 0L)
        if (until == 0L) return
        val pausedAt = p.getLong(KEY_PAUSED_AT, 0L)
        val now = System.currentTimeMillis()
        if (now >= until || until - now > DURATION_MS || (pausedAt > 0L && now < pausedAt)) {
            resume(context)
        }
    }

    /** Forgets the pause; also called when the service comes back by any route. */
    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY_UNTIL)
            .remove(KEY_PAUSED_AT)
            .apply()
        runCatching {
            context.getSystemService(AlarmManager::class.java).cancel(resumeIntent(context))
        }
        stopExitMonitor(context)
        GuardStore.refreshSystemHealth(context)
        requestTileUpdate(context)
    }

    private fun startExitMonitor(context: Context) {
        runCatching {
            val intent = Intent(context, PaymentPauseMonitorService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }.onFailure {
            Log.w("GuardEngine", "Could not start payment exit monitor; falling back to timer", it)
        }
    }

    private fun stopExitMonitor(context: Context) {
        runCatching {
            context.stopService(Intent(context, PaymentPauseMonitorService::class.java))
        }
    }

    fun requestTileUpdate(context: Context) {
        runCatching {
            TileService.requestListeningState(
                context,
                ComponentName(context, PaymentPauseTileService::class.java)
            )
        }
    }

    @SuppressLint("ScheduleExactAlarm", "MissingPermission")
    private fun scheduleResume(context: Context, atMs: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = resumeIntent(context)
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (canExact) {
            val scheduledExact = runCatching {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
            }.isSuccess
            if (scheduledExact) return
        }
        runCatching {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
        }.onFailure {
            Log.e("GuardEngine", "Could not schedule payment pause resume alarm", it)
        }
    }

    private fun resumeIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, PaymentResumeReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/** Fires when the pause ends, on clock changes, and after a reboot or app update. */
class PaymentResumeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (PaymentPause.pausedUntil(context) == 0L) return
        when (intent?.action) {
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> PaymentPause.resumeIfDue(context)
            else -> PaymentPause.resume(context)
        }
    }
}

/** Quick Settings tile: tap before paying, tap again to resume early. */
class PaymentPauseTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        PaymentPause.resumeIfDue(this)
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    private fun toggle() {
        val message = if (PaymentPause.pausedUntil(this) != 0L) {
            if (PaymentPause.resume(this)) {
                "AppBlocker is back on"
            } else {
                "Could not resume — enable AppBlocker in Accessibility settings"
            }
        } else {
            PaymentPause.start(this)
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val paused = PaymentPause.pausedUntil(this) != 0L
        tile.state = if (paused) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (paused) "Paused (pay)" else "Pause for payment"
        tile.updateTile()
    }
}

/**
 * Runs only during a payment pause (when Usage Access is granted) and resumes AppBlocker
 * promptly after the payment app leaves the screen, without relying on AccessibilityService.
 */
class PaymentPauseMonitorService : Service() {

    private companion object {
        const val CHANNEL_ID = "payment_pause_monitor"
        const val NOTIFICATION_ID = 4102
        const val POLL_INTERVAL_MS = 1_500L
        const val OFFSCREEN_RESUME_DELAY_MS = 10_000L
        const val SCREEN_OFF_RESUME_DELAY_MS = 3_000L
        const val INITIAL_LOOKBACK_MS = 15_000L

        // Transient system / auth windows that may appear briefly over a payment app mid-transaction
        val TRANSIENT_PREFIXES = listOf(
            "com.android.systemui",
            "com.samsung.android.biometrics",
            "com.android.credentialmanager",
            "com.google.android.gms",
            "com.samsung.android.honeyboard",
            "com.google.android.inputmethod",
            "com.android.inputmethod"
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastEventQueryMs: Long = 0L
    private var lastForegroundPkg: String? = null
    private var sawPaymentApp: Boolean = false
    private var leftPaymentAtMs: Long = 0L
    private var screenOffAtMs: Long = 0L

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!checkAndMaybeResume()) {
                handler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startForegroundSafe()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (PaymentPause.pausedUntil(this) == 0L ||
            !PaymentPause.canAutoResume(this) ||
            !PaymentPause.hasUsageAccess(this)
        ) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (lastEventQueryMs == 0L) {
            lastEventQueryMs = System.currentTimeMillis() - INITIAL_LOOKBACK_MS
        }
        handler.removeCallbacks(pollRunnable)
        handler.post(pollRunnable)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollRunnable)
        super.onDestroy()
    }

    private fun checkAndMaybeResume(): Boolean {
        if (PaymentPause.pausedUntil(this) == 0L ||
            !PaymentPause.canAutoResume(this) ||
            !PaymentPause.hasUsageAccess(this)
        ) {
            stopSelf()
            return true
        }

        PaymentPause.resumeIfDue(this)
        if (PaymentPause.pausedUntil(this) == 0L) {
            stopSelf()
            return true
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) {
            if (screenOffAtMs == 0L) {
                screenOffAtMs = nowElapsed
            } else if (nowElapsed - screenOffAtMs >= SCREEN_OFF_RESUME_DELAY_MS) {
                resumeAndStop()
                return true
            }
            return false
        }
        screenOffAtMs = 0L

        updateLatestForegroundPkg()
        val currentPkg = lastForegroundPkg ?: return false

        // Resume immediately if the user opens any tracked social media app during a pause.
        if (currentPkg in SectionDetector.TRACKED_APPS) {
            resumeAndStop()
            return true
        }

        val paymentApps = PaymentPause.getPaymentApps(this)
        if (currentPkg in paymentApps) {
            sawPaymentApp = true
            leftPaymentAtMs = 0L
            return false
        }

        // Wait until a payment app is actually seen (in case the user tapped Pause before opening it).
        if (!sawPaymentApp) return false

        // Hold off during biometric prompts, keyboards, or transient system overlays mid-payment.
        if (TRANSIENT_PREFIXES.any { currentPkg.startsWith(it) }) {
            return false
        }

        if (leftPaymentAtMs == 0L) {
            leftPaymentAtMs = nowElapsed
        } else if (nowElapsed - leftPaymentAtMs >= OFFSCREEN_RESUME_DELAY_MS) {
            resumeAndStop()
            return true
        }
        return false
    }

    private fun updateLatestForegroundPkg() {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return
        val nowWall = System.currentTimeMillis()
        val start = lastEventQueryMs.coerceAtMost(nowWall)
        val events = runCatching { usm.queryEvents(start, nowWall) }.getOrNull() ?: return

        val event = UsageEvents.Event()
        val resumedType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            UsageEvents.Event.ACTIVITY_RESUMED
        } else {
            @Suppress("DEPRECATION")
            UsageEvents.Event.MOVE_TO_FOREGROUND
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == resumedType && !event.packageName.isNullOrBlank()) {
                lastForegroundPkg = event.packageName
            }
        }
        lastEventQueryMs = nowWall
    }

    private fun resumeAndStop() {
        PaymentPause.resume(this)
        Toast.makeText(this, "AppBlocker resumed", Toast.LENGTH_SHORT).show()
        stopSelf()
    }

    private fun startForegroundSafe(): Boolean = runCatching {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Payment pause",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Resumes AppBlocker after you leave a payment app."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_payment_pause)
            .setContentTitle("AppBlocker paused for payment")
            .setContentText("Resumes automatically when you leave the payment app.")
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }.isSuccess
}
