package com.yy.guard

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import android.widget.Toast
import java.time.LocalDate

/**
 * Payment and banking apps may refuse to run while an accessibility service is enabled.
 * This genuinely turns Guard's service off for a few minutes, then turns it back on.
 *
 * Turning it back on without a trip to Settings needs WRITE_SECURE_SETTINGS, granted once over adb:
 *   adb shell pm grant com.yy.guard android.permission.WRITE_SECURE_SETTINGS
 */
object PaymentPause {
    const val DURATION_MS = 5 * 60_000L
    const val MAX_PINNED_PAUSES_PER_DAY = 5

    /** Opening any of these pauses Guard automatically. Add your bank's package name here. */
    val PAYMENT_APPS = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay (India)
        "com.google.android.apps.walletnfcrel",   // Google Wallet
        "com.phonepe.app",                        // PhonePe
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp"                      // BHIM
    )

    private const val PREFS_NAME = "guard_usage_prefs"
    private const val KEY_UNTIL = "payment_pause_until"
    private const val KEY_COUNT_DATE = "payment_pause_date"
    private const val KEY_COUNT = "payment_pause_count"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun canAutoResume(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED

    fun pausedUntil(context: Context): Long = prefs(context).getLong(KEY_UNTIL, 0L)

    /** Starts a pause if allowed. Returns the message to show the user. */
    fun start(context: Context): String {
        val service = GuardAccessibilityService.instance ?: return "Guard's engine is already off"
        val autoResume = canAutoResume(context)
        val pinned = GuardStore.isPinLocked(context)

        // Without auto-resume a pause would never end, which would defeat the Friend PIN.
        if (pinned && !autoResume) return "Needs one-time auto-resume setup, or your friend's PIN"

        if (autoResume) {
            val p = prefs(context)
            val today = LocalDate.now().toString()
            val used = if (p.getString(KEY_COUNT_DATE, null) == today) p.getInt(KEY_COUNT, 0) else 0
            if (pinned && used >= MAX_PINNED_PAUSES_PER_DAY) {
                return "No payment pauses left today"
            }
            val until = System.currentTimeMillis() + DURATION_MS
            p.edit()
                .putLong(KEY_UNTIL, until)
                .putString(KEY_COUNT_DATE, today)
                .putInt(KEY_COUNT, used + 1)
                .commit()
            scheduleResume(context, until)
        }

        service.disableSelf()
        GuardStore.refreshSystemHealth(context)
        return if (autoResume) {
            "Guard paused for ${DURATION_MS / 60_000L} min. Reopen your payment app."
        } else {
            "Guard is off. Turn it back on in Accessibility after paying."
        }
    }

    /**
     * Called when a payment app opens. Returns the message to show, or null if nothing was done.
     * Requires auto-resume: otherwise opening a payment app would leave Guard off for good.
     */
    fun startAutomatically(context: Context): String? {
        if (!canAutoResume(context) || pausedUntil(context) != 0L) return null
        return start(context)
    }

    /** Ends the pause and switches the accessibility service back on. */
    fun resume(context: Context) {
        if (!canAutoResume(context)) {
            clear(context)
            return
        }
        runCatching {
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
        }.onSuccess {
            clear(context)
        }.onFailure {
            Log.e("GuardEngine", "Could not resume after payment pause", it)
        }
    }

    /** Safety net for a missed alarm, or a clock that was moved back during a pause. */
    fun resumeIfDue(context: Context) {
        val until = pausedUntil(context)
        if (until == 0L) return
        val now = System.currentTimeMillis()
        if (now >= until || until - now > DURATION_MS) resume(context)
    }

    /** Forgets the pause; also called when the service comes back by any route. */
    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_UNTIL).apply()
        context.getSystemService(AlarmManager::class.java).cancel(resumeIntent(context))
        GuardStore.refreshSystemHealth(context)
    }

    @SuppressLint("ScheduleExactAlarm", "MissingPermission")
    private fun scheduleResume(context: Context, atMs: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = resumeIntent(context)
        // Exact alarms are allowed without a permission once battery is unrestricted.
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
        }
    }

    private fun resumeIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, PaymentResumeReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/** Fires when the pause ends, and after a reboot or app update (which can drop the alarm). */
class PaymentResumeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (PaymentPause.pausedUntil(context) != 0L) PaymentPause.resume(context)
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
            PaymentPause.resume(this)
            "Guard is back on"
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
        tile.label = if (paused) "Guard paused" else "Pause for payment"
        tile.updateTile()
    }
}
