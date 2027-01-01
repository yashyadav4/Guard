package com.yy.guard

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.time.LocalDate

enum class TimerMode { SEPARATE, COMBINED }

data class AppUsageState(
    val packageName: String,
    val displayName: String,
    val shortName: String,
    val sectionName: String,
    val hasSection: Boolean,
    val sectionUsedMs: Long,
    val sectionLimitMs: Long,
    val totalUsedMs: Long,
    val totalLimitMs: Long,
    val isEnabled: Boolean = true
) {
    val sectionRemainingMs: Long get() = (sectionLimitMs - sectionUsedMs).coerceAtLeast(0L)
    val totalRemainingMs: Long get() = (totalLimitMs - totalUsedMs).coerceAtLeast(0L)
    val isSectionBlocked: Boolean get() = isEnabled && hasSection && sectionUsedMs >= sectionLimitMs
    val isAppBlocked: Boolean get() = isEnabled && totalUsedMs >= totalLimitMs
}

data class EffectiveLimits(
    val packageName: String,
    val displayName: String,
    val sectionName: String,
    val hasSection: Boolean,
    val isEnabled: Boolean,
    val isCombined: Boolean,
    val sectionRemainingMs: Long,
    val totalRemainingMs: Long,
    val isSectionBlocked: Boolean,
    val isAppBlocked: Boolean
)

data class DailyHistoryEntry(
    val date: LocalDate,
    val totalMs: Long,
    val shortFormMs: Long,
    val perAppTotalMs: Map<String, Long>,
    val perAppSectionMs: Map<String, Long>
)

data class GuardUiState(
    val mode: TimerMode = TimerMode.SEPARATE,
    val apps: Map<String, AppUsageState> = emptyMap(),
    val combinedSectionUsedMs: Long = 0L,
    val combinedSectionLimitMs: Long = 15 * 60_000L,
    val combinedTotalUsedMs: Long = 0L,
    val combinedTotalLimitMs: Long = 45 * 60_000L,
    val history: Map<String, DailyHistoryEntry> = emptyMap(),
    val serviceRunning: Boolean = false,
    val serviceEnabledInSettings: Boolean = false,
    val overlayGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val isPinLocked: Boolean = false,
    val isPaymentPaused: Boolean = false,
    val paymentPauseUntilMs: Long = 0L,
    val paymentAppCount: Int = PaymentPause.PAYMENT_APPS.size,
    val canAutoResume: Boolean = false,
    val usageAccessGranted: Boolean = false
)

object GuardStore {
    private const val PREFS_NAME = "guard_usage_prefs"
    private const val KEY_DATE = "last_reset_date"
    private const val KEY_MODE = "timer_mode"
    private const val KEY_COMBINED_SECTION_LIMIT = "combined_section_limit"
    private const val KEY_COMBINED_TOTAL_LIMIT = "combined_total_limit"
    private const val KEY_PIN_HASH = "friend_pin_hash"

    const val MAX_HISTORY_DAYS = 60

    private const val MIN_REAL_LIMIT_MS = 60_000L
    private const val DEFAULT_SECTION_LIMIT_MS = 15 * 60_000L
    private const val DEFAULT_TOTAL_LIMIT_MS = 45 * 60_000L

    private val _uiState = MutableStateFlow(GuardUiState())
    val uiState: StateFlow<GuardUiState> = _uiState.asStateFlow()

    fun init(context: Context) {
        migrateLegacyTestLimits(context)
        checkMidnightReset(context)
        syncTodayIntoHistory(context)
        refreshSystemHealth(context)
        refreshState(context)
    }

    private fun migrateLegacyTestLimits(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        var changed = false

        for (pkg in SectionDetector.TRACKED_APPS) {
            val secKey = "${pkg}_section_limit"
            val totKey = "${pkg}_total_limit"
            if (prefs.contains(secKey) && prefs.getLong(secKey, DEFAULT_SECTION_LIMIT_MS) < MIN_REAL_LIMIT_MS) {
                editor.putLong(secKey, DEFAULT_SECTION_LIMIT_MS)
                editor.putLong("${pkg}_section_used", 0L)
                changed = true
            }
            if (prefs.contains(totKey) && prefs.getLong(totKey, DEFAULT_TOTAL_LIMIT_MS) < MIN_REAL_LIMIT_MS) {
                editor.putLong(totKey, DEFAULT_TOTAL_LIMIT_MS)
                editor.putLong("${pkg}_total_used", 0L)
                changed = true
            }
        }
        if (prefs.contains(KEY_COMBINED_SECTION_LIMIT) &&
            prefs.getLong(KEY_COMBINED_SECTION_LIMIT, DEFAULT_SECTION_LIMIT_MS) < MIN_REAL_LIMIT_MS
        ) {
            editor.putLong(KEY_COMBINED_SECTION_LIMIT, DEFAULT_SECTION_LIMIT_MS)
            changed = true
        }
        if (prefs.contains(KEY_COMBINED_TOTAL_LIMIT) &&
            prefs.getLong(KEY_COMBINED_TOTAL_LIMIT, DEFAULT_TOTAL_LIMIT_MS) < MIN_REAL_LIMIT_MS
        ) {
            editor.putLong(KEY_COMBINED_TOTAL_LIMIT, DEFAULT_TOTAL_LIMIT_MS)
            changed = true
        }

        if (changed) editor.apply()
    }

    fun refreshSystemHealth(context: Context) {
        val overlay = Settings.canDrawOverlays(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val unrestricted = pm.isIgnoringBatteryOptimizations(context.packageName)
        val serviceEnabled = PaymentPause.isServiceEnabledInSettings(context)
        val pauseUntil = PaymentPause.pausedUntil(context)
        val running = if (serviceEnabled) _uiState.value.serviceRunning || GuardAccessibilityService.instance != null else false
        _uiState.value = _uiState.value.copy(
            serviceRunning = running,
            serviceEnabledInSettings = serviceEnabled,
            overlayGranted = overlay,
            batteryUnrestricted = unrestricted,
            isPaymentPaused = pauseUntil != 0L,
            paymentPauseUntilMs = pauseUntil,
            paymentAppCount = PaymentPause.getPaymentApps(context).size,
            canAutoResume = PaymentPause.canAutoResume(context),
            usageAccessGranted = PaymentPause.hasUsageAccess(context)
        )
    }

    fun setServiceRunning(running: Boolean) {
        _uiState.value = _uiState.value.copy(serviceRunning = running)
    }

    // --- FRIEND PIN LOCK ---

    fun isPinLocked(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return !prefs.getString(KEY_PIN_HASH, null).isNullOrEmpty()
    }

    fun setFriendPin(context: Context, pin: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_PIN_HASH, hashPin(pin)).apply()
        refreshState(context)
    }

    fun unlockWithPin(context: Context, pin: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedHash = prefs.getString(KEY_PIN_HASH, null) ?: return true
        if (hashPin(pin) == savedHash) {
            prefs.edit().remove(KEY_PIN_HASH).apply()
            refreshState(context)
            return true
        }
        return false
    }

    private fun hashPin(pin: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest("guard_pin_$pin".toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    // --- PROTECTED SETTINGS MUTATIONS ---

    fun setTimerMode(context: Context, mode: TimerMode) {
        if (isPinLocked(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        refreshState(context)
    }

    fun setAppEnabled(context: Context, pkg: String, enabled: Boolean) {
        if (isPinLocked(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean("${pkg}_enabled", enabled).apply()
        refreshState(context)
    }

    fun updateAppLimit(context: Context, pkg: String, isSection: Boolean, limitMs: Long) {
        if (isPinLocked(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = if (isSection) "${pkg}_section_limit" else "${pkg}_total_limit"
        prefs.edit().putLong(key, limitMs.coerceAtLeast(MIN_REAL_LIMIT_MS)).apply()
        refreshState(context)
    }

    fun updateCombinedLimit(context: Context, isSection: Boolean, limitMs: Long) {
        if (isPinLocked(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = if (isSection) KEY_COMBINED_SECTION_LIMIT else KEY_COMBINED_TOTAL_LIMIT
        prefs.edit().putLong(key, limitMs.coerceAtLeast(MIN_REAL_LIMIT_MS)).apply()
        refreshState(context)
    }

    fun resetTodayUsage(context: Context, forceMidnight: Boolean = false) {
        if (!forceMidnight && isPinLocked(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val editor = prefs.edit()

        for (pkg in SectionDetector.TRACKED_APPS) {
            editor.putLong("${pkg}_section_used", 0L)
            editor.putLong("${pkg}_total_used", 0L)
            // Only wipe today's history snapshot on manual reset; past days stay preserved
            if (!forceMidnight) {
                editor.remove(histKey(today, pkg, isSection = false))
                editor.remove(histKey(today, pkg, isSection = true))
            }
        }
        editor.putString(KEY_DATE, today)
        editor.apply()
        refreshState(context)
    }

    // --- READS & USAGE RECORDING ---

    fun getAppState(context: Context, pkg: String): AppUsageState {
        checkMidnightReset(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val display: String
        val short: String
        val section: String
        val hasSection: Boolean
        when (pkg) {
            SectionDetector.INSTAGRAM -> {
                display = "Instagram"; short = "IG"; section = "Reels"; hasSection = true
            }
            SectionDetector.YOUTUBE -> {
                display = "YouTube"; short = "YT"; section = "Shorts"; hasSection = true
            }
            SectionDetector.REDDIT -> {
                display = "Reddit"; short = "Reddit"; section = ""; hasSection = false
            }
            SectionDetector.TWITTER -> {
                display = "X (Twitter)"; short = "X"; section = ""; hasSection = false
            }
            else -> {
                display = pkg; short = pkg; section = ""; hasSection = false
            }
        }

        return AppUsageState(
            packageName = pkg,
            displayName = display,
            shortName = short,
            sectionName = section,
            hasSection = hasSection,
            sectionUsedMs = prefs.getLong("${pkg}_section_used", 0L),
            sectionLimitMs = prefs.getLong("${pkg}_section_limit", DEFAULT_SECTION_LIMIT_MS),
            totalUsedMs = prefs.getLong("${pkg}_total_used", 0L),
            totalLimitMs = prefs.getLong("${pkg}_total_limit", DEFAULT_TOTAL_LIMIT_MS),
            isEnabled = prefs.getBoolean("${pkg}_enabled", true)
        )
    }

    fun getEffectiveLimits(context: Context, pkg: String): EffectiveLimits {
        checkMidnightReset(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val mode = runCatching {
            TimerMode.valueOf(prefs.getString(KEY_MODE, TimerMode.SEPARATE.name)!!)
        }.getOrDefault(TimerMode.SEPARATE)

        val app = getAppState(context, pkg)

        if (mode == TimerMode.SEPARATE) {
            return EffectiveLimits(
                packageName = pkg,
                displayName = app.displayName,
                sectionName = app.sectionName,
                hasSection = app.hasSection,
                isEnabled = app.isEnabled,
                isCombined = false,
                sectionRemainingMs = app.sectionRemainingMs,
                totalRemainingMs = app.totalRemainingMs,
                isSectionBlocked = app.isSectionBlocked,
                isAppBlocked = app.isAppBlocked
            )
        }

        val enabledApps = SectionDetector.TRACKED_APPS
            .map { getAppState(context, it) }
            .filter { it.isEnabled }

        val combinedSectionUsed = enabledApps.filter { it.hasSection }.sumOf { it.sectionUsedMs }
        val combinedTotalUsed = enabledApps.sumOf { it.totalUsedMs }
        val combinedSectionLimit = prefs.getLong(KEY_COMBINED_SECTION_LIMIT, DEFAULT_SECTION_LIMIT_MS)
        val combinedTotalLimit = prefs.getLong(KEY_COMBINED_TOTAL_LIMIT, DEFAULT_TOTAL_LIMIT_MS)

        return EffectiveLimits(
            packageName = pkg,
            displayName = app.displayName,
            sectionName = app.sectionName,
            hasSection = app.hasSection,
            isEnabled = app.isEnabled,
            isCombined = true,
            sectionRemainingMs = (combinedSectionLimit - combinedSectionUsed).coerceAtLeast(0L),
            totalRemainingMs = (combinedTotalLimit - combinedTotalUsed).coerceAtLeast(0L),
            isSectionBlocked = app.isEnabled && app.hasSection && combinedSectionUsed >= combinedSectionLimit,
            isAppBlocked = app.isEnabled && combinedTotalUsed >= combinedTotalLimit
        )
    }

    fun addUsage(context: Context, pkg: String, addSectionMs: Long = 0L, addTotalMs: Long = 0L) {
        if (addSectionMs <= 0L && addTotalMs <= 0L) return
        checkMidnightReset(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val newSection = prefs.getLong("${pkg}_section_used", 0L) + addSectionMs
        val newTotal = prefs.getLong("${pkg}_total_used", 0L) + addTotalMs

        prefs.edit()
            .putLong("${pkg}_section_used", newSection)
            .putLong("${pkg}_total_used", newTotal)
            .putLong(histKey(today, pkg, isSection = true), newSection)
            .putLong(histKey(today, pkg, isSection = false), newTotal)
            .apply()

        refreshState(context)
    }

    // --- DAILY HISTORY ARCHIVING ---

    private fun histKey(dateIso: String, pkg: String, isSection: Boolean): String {
        val kind = if (isSection) "sec" else "tot"
        return "hist_${dateIso}_${pkg}_$kind"
    }

    private fun syncTodayIntoHistory(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val editor = prefs.edit()
        var wrote = false
        for (pkg in SectionDetector.TRACKED_APPS) {
            val tot = prefs.getLong("${pkg}_total_used", 0L)
            val sec = prefs.getLong("${pkg}_section_used", 0L)
            if (tot > 0L) {
                editor.putLong(histKey(today, pkg, isSection = false), tot)
                wrote = true
            }
            if (sec > 0L) {
                editor.putLong(histKey(today, pkg, isSection = true), sec)
                wrote = true
            }
        }
        if (wrote) editor.apply()
    }

    private fun checkMidnightReset(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val savedDate = prefs.getString(KEY_DATE, null)
        if (savedDate != today) {
            // Archive previous day's active counters before resetting to 0
            if (!savedDate.isNullOrEmpty()) {
                val editor = prefs.edit()
                for (pkg in SectionDetector.TRACKED_APPS) {
                    val tot = prefs.getLong("${pkg}_total_used", 0L)
                    val sec = prefs.getLong("${pkg}_section_used", 0L)
                    if (tot > 0L) editor.putLong(histKey(savedDate, pkg, isSection = false), tot)
                    if (sec > 0L) editor.putLong(histKey(savedDate, pkg, isSection = true), sec)
                }
                editor.apply()
            }
            resetTodayUsage(context, forceMidnight = true)
            pruneOldHistory(context)
        }
    }

    private fun pruneOldHistory(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cutoff = LocalDate.now().minusDays(MAX_HISTORY_DAYS.toLong() + 5L)
        val editor = prefs.edit()
        var pruned = false
        for (key in prefs.all.keys) {
            if (!key.startsWith("hist_")) continue
            val datePart = key.removePrefix("hist_").take(10)
            val parsed = runCatching { LocalDate.parse(datePart) }.getOrNull() ?: continue
            if (parsed.isBefore(cutoff)) {
                editor.remove(key)
                pruned = true
            }
        }
        if (pruned) editor.apply()
    }

    private fun loadHistoryMap(context: Context): Map<String, DailyHistoryEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = LocalDate.now()
        val result = HashMap<String, DailyHistoryEntry>()

        for (daysAgo in 0..MAX_HISTORY_DAYS) {
            val date = today.minusDays(daysAgo.toLong())
            val iso = date.toString()
            val perAppTotal = mutableMapOf<String, Long>()
            val perAppSection = mutableMapOf<String, Long>()
            var sumTotal = 0L
            var sumSection = 0L

            for (pkg in SectionDetector.TRACKED_APPS) {
                val tot = prefs.getLong(histKey(iso, pkg, isSection = false), 0L)
                val sec = prefs.getLong(histKey(iso, pkg, isSection = true), 0L)
                if (tot > 0L) {
                    perAppTotal[pkg] = tot
                    sumTotal += tot
                }
                if (sec > 0L) {
                    perAppSection[pkg] = sec
                    sumSection += sec
                }
            }

            if (sumTotal > 0L || sumSection > 0L) {
                result[iso] = DailyHistoryEntry(
                    date = date,
                    totalMs = sumTotal,
                    shortFormMs = sumSection,
                    perAppTotalMs = perAppTotal,
                    perAppSectionMs = perAppSection
                )
            }
        }
        return result
    }

    private fun refreshState(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val mode = runCatching {
            TimerMode.valueOf(prefs.getString(KEY_MODE, TimerMode.SEPARATE.name)!!)
        }.getOrDefault(TimerMode.SEPARATE)

        val appsMap = SectionDetector.TRACKED_APPS.associateWith { getAppState(context, it) }
        val enabledApps = appsMap.values.filter { it.isEnabled }

        _uiState.value = _uiState.value.copy(
            mode = mode,
            apps = appsMap,
            combinedSectionUsedMs = enabledApps.filter { it.hasSection }.sumOf { it.sectionUsedMs },
            combinedSectionLimitMs = prefs.getLong(KEY_COMBINED_SECTION_LIMIT, DEFAULT_SECTION_LIMIT_MS),
            combinedTotalUsedMs = enabledApps.sumOf { it.totalUsedMs },
            combinedTotalLimitMs = prefs.getLong(KEY_COMBINED_TOTAL_LIMIT, DEFAULT_TOTAL_LIMIT_MS),
            history = loadHistoryMap(context),
            isPinLocked = isPinLocked(context)
        )
    }
}