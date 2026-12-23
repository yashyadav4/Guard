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

data class GuardUiState(
    val mode: TimerMode = TimerMode.SEPARATE,
    val apps: Map<String, AppUsageState> = emptyMap(),
    val combinedSectionUsedMs: Long = 0L,
    val combinedSectionLimitMs: Long = 15 * 60_000L,
    val combinedTotalUsedMs: Long = 0L,
    val combinedTotalLimitMs: Long = 45 * 60_000L,
    val serviceRunning: Boolean = false,
    val overlayGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val isPinLocked: Boolean = false
)

object GuardStore {
    private const val PREFS_NAME = "guard_usage_prefs"
    private const val KEY_DATE = "last_reset_date"
    private const val KEY_MODE = "timer_mode"
    private const val KEY_COMBINED_SECTION_LIMIT = "combined_section_limit"
    private const val KEY_COMBINED_TOTAL_LIMIT = "combined_total_limit"
    private const val KEY_PIN_HASH = "friend_pin_hash"

    private const val DEFAULT_SECTION_LIMIT_MS = 15 * 60_000L
    private const val DEFAULT_TOTAL_LIMIT_MS = 45 * 60_000L

    private val _uiState = MutableStateFlow(GuardUiState())
    val uiState: StateFlow<GuardUiState> = _uiState.asStateFlow()

    fun init(context: Context) {
        checkMidnightReset(context)
        refreshSystemHealth(context)
        refreshState(context)
    }

    fun refreshSystemHealth(context: Context) {
        val overlay = Settings.canDrawOverlays(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val unrestricted = pm.isIgnoringBatteryOptimizations(context.packageName)
        _uiState.value = _uiState.value.copy(
            overlayGranted = overlay,
            batteryUnrestricted = unrestricted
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
        prefs.edit().putLong(key, limitMs.coerceAtLeast(1000L)).apply()
        refreshState(context)
    }

    fun updateCombinedLimit(context: Context, isSection: Boolean, limitMs: Long) {
        if (isPinLocked(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = if (isSection) KEY_COMBINED_SECTION_LIMIT else KEY_COMBINED_TOTAL_LIMIT
        prefs.edit().putLong(key, limitMs.coerceAtLeast(1000L)).apply()
        refreshState(context)
    }

    fun applyQuickTestLimits(context: Context) {
        if (isPinLocked(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        for (pkg in SectionDetector.TRACKED_APPS) {
            editor.putLong("${pkg}_section_limit", 15_000L)
            editor.putLong("${pkg}_total_limit", 45_000L)
            editor.putLong("${pkg}_section_used", 0L)
            editor.putLong("${pkg}_total_used", 0L)
        }
        editor.putLong(KEY_COMBINED_SECTION_LIMIT, 15_000L)
        editor.putLong(KEY_COMBINED_TOTAL_LIMIT, 45_000L)
        editor.apply()
        refreshState(context)
    }

    fun resetTodayUsage(context: Context, forceMidnight: Boolean = false) {
        if (!forceMidnight && isPinLocked(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        for (pkg in SectionDetector.TRACKED_APPS) {
            editor.putLong("${pkg}_section_used", 0L)
            editor.putLong("${pkg}_total_used", 0L)
        }
        editor.putString(KEY_DATE, LocalDate.now().toString())
        editor.apply()
        refreshState(context)
    }

    // --- READS & USAGE RECORDING ---

    fun getAppState(context: Context, pkg: String): AppUsageState {
        checkMidnightReset(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val (display, section, hasSection) = when (pkg) {
            SectionDetector.INSTAGRAM -> Triple("Instagram", "Reels", true)
            SectionDetector.YOUTUBE -> Triple("YouTube", "Shorts", true)
            SectionDetector.REDDIT -> Triple("Reddit", "", false)
            else -> Triple(pkg, "", false)
        }
        return AppUsageState(
            packageName = pkg,
            displayName = display,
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
        val curSection = prefs.getLong("${pkg}_section_used", 0L)
        val curTotal = prefs.getLong("${pkg}_total_used", 0L)

        prefs.edit()
            .putLong("${pkg}_section_used", curSection + addSectionMs)
            .putLong("${pkg}_total_used", curTotal + addTotalMs)
            .apply()

        refreshState(context)
    }

    private fun checkMidnightReset(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        if (prefs.getString(KEY_DATE, null) != today) {
            resetTodayUsage(context, forceMidnight = true)
        }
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
            isPinLocked = isPinLocked(context)
        )
    }
}