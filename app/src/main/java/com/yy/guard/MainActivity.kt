package com.yy.guard

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yy.guard.ui.theme.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        GuardFont.init(this)
        GuardStore.init(this)
        setContent {
            GuardTheme {
                GuardAppRoot()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        PaymentPause.resumeIfDue(this)
        GuardStore.refreshSystemHealth(this)
    }
}

@Composable
fun GuardAppRoot() {
    val state by GuardStore.uiState.collectAsState()
    val view = LocalView.current

    // 0 = Status, 1 = History, 2 = Timers, 3 = Shield
    var selectedTab by remember { mutableIntStateOf(0) }
    var activeEditPkg by remember { mutableStateOf(SectionDetector.INSTAGRAM) }

    val todayLabel = remember {
        LocalDate.now()
            .format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH))
            .uppercase()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        // Minimal Editorial Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "AppBlocker",
                    color = WarmCream,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = GuardFont.uiFamily,
                    letterSpacing = (-0.5).sp
                )
                Text(
                    text = todayLabel,
                    color = MutedSand,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = GuardFont.uiFamily,
                    letterSpacing = 0.8.sp
                )
            }

            val healthy = state.serviceRunning && state.overlayGranted
            Surface(
                color = SurfaceCard,
                shape = CircleShape,
                border = BorderStroke(
                    1.dp,
                    if (healthy) SubtleBorder else CoralActive.copy(alpha = 0.7f)
                ),
                modifier = Modifier.clickable {
                    GuardHaptics.tap(view)
                    selectedTab = 3
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (healthy) PeachAccent else CoralActive)
                    )
                    Text(
                        text = when {
                            state.isPaymentPaused -> "Paused"
                            !healthy -> "Setup"
                            state.isPinLocked -> "Pinned"
                            else -> "Armed"
                        },
                        color = WarmCream,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = GuardFont.uiFamily
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                0 -> StatusTab(
                    state = state,
                    onEditApp = { pkg ->
                        GuardHaptics.tap(view)
                        activeEditPkg = pkg
                        selectedTab = 2
                    },
                    onOpenShieldTab = {
                        GuardHaptics.tap(view)
                        selectedTab = 3
                    }
                )
                1 -> HistoryTab(state = state)
                2 -> TimerTab(
                    state = state,
                    selectedPkg = activeEditPkg,
                    onSelectPkg = { activeEditPkg = it },
                    onOpenShieldTab = {
                        GuardHaptics.tap(view)
                        selectedTab = 3
                    }
                )
                else -> ShieldTab(state = state)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        BottomPillNav(
            selectedTab = selectedTab,
            onSelectTab = { newTab ->
                if (newTab != selectedTab) {
                    GuardHaptics.tap(view)
                    selectedTab = newTab
                }
            }
        )
    }
}

/**
 * TAB 0: Clean Daily Cockpit
 */
@Composable
fun StatusTab(
    state: GuardUiState,
    onEditApp: (String) -> Unit,
    onOpenShieldTab: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current

    val orderedPkgs = listOf(
        SectionDetector.INSTAGRAM,
        SectionDetector.YOUTUBE,
        SectionDetector.REDDIT,
        SectionDetector.TWITTER
    )
    val orderedApps = orderedPkgs.mapNotNull { state.apps[it] }
    val enabledCount = orderedApps.count { it.isEnabled }
    val totalUsedAll = orderedApps.filter { it.isEnabled }.sumOf { it.totalUsedMs }
    val totalShortsUsed = orderedApps.filter { it.isEnabled && it.hasSection }.sumOf { it.sectionUsedMs }
    val poolRemaining = (state.combinedTotalLimitMs - state.combinedTotalUsedMs).coerceAtLeast(0L)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!state.serviceRunning || !state.overlayGranted) {
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, CoralActive.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenShieldTab() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            state.isPaymentPaused -> "Paused for payment — tap to resume"
                            !state.serviceRunning -> "Engine is off — tap to enable"
                            else -> "Lock shield off — tap to enable"
                        },
                        color = CoralActive,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = GuardFont.uiFamily
                    )
                    Text(
                        text = "Fix →",
                        color = WarmCream,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.uiFamily
                    )
                }
            }
        }

        // Hero Summary Card
        Surface(
            color = Color.Transparent,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(SurfaceElevated, SurfaceCard)
                    )
                )
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (state.mode == TimerMode.COMBINED) "SHARED POOL LEFT" else "TODAY'S SOCIAL TIME",
                        color = MutedSand,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = GuardFont.uiFamily,
                        letterSpacing = 0.8.sp
                    )
                    Surface(
                        color = WarmBlack.copy(alpha = 0.7f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, SubtleBorder)
                    ) {
                        Text(
                            text = if (state.mode == TimerMode.COMBINED) "Combined" else "Per app",
                            color = PeachAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = GuardFont.uiFamily,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = formatMsAsClock(if (state.mode == TimerMode.COMBINED) poolRemaining else totalUsedAll),
                        color = PeachAccent,
                        fontSize = 50.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.numberFamily,
                        letterSpacing = 1.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = if (state.mode == TimerMode.COMBINED) {
                            "${formatReadableUsed(state.combinedTotalUsedMs)} used of ${formatReadableLimit(state.combinedTotalLimitMs)}"
                        } else {
                            "Short-form: ${formatReadableUsed(totalShortsUsed)}  •  $enabledCount/${orderedApps.size} apps active"
                        },
                        color = MutedSand,
                        fontSize = 12.sp,
                        fontFamily = GuardFont.uiFamily
                    )
                }

                if (state.mode == TimerMode.COMBINED) {
                    HorizontalDivider(color = SubtleBorder.copy(alpha = 0.7f))
                    UsageMeterRow("Reels & Shorts pool", state.combinedSectionUsedMs, state.combinedSectionLimitMs)
                    UsageMeterRow("All apps pool", state.combinedTotalUsedMs, state.combinedTotalLimitMs)
                }
            }
        }

        orderedApps.forEach { app ->
            AppStatusCard(
                app = app,
                isPinLocked = state.isPinLocked,
                onCardClick = { onEditApp(app.packageName) },
                onToggleEnabled = { enabled ->
                    if (state.isPinLocked) {
                        GuardHaptics.reject(view)
                        Toast.makeText(context, "Unlock Friend PIN in Shield tab", Toast.LENGTH_SHORT).show()
                    } else {
                        GuardHaptics.tap(view)
                        GuardStore.setAppEnabled(context, app.packageName, enabled)
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
    }
}

/**
 * TAB 1: Rotary Time-Travel History Page
 */
@Composable
fun HistoryTab(state: GuardUiState) {
    val view = LocalView.current
    var daysAgo by remember { mutableIntStateOf(0) }

    val today = remember { LocalDate.now() }
    val selectedDate = today.minusDays(daysAgo.toLong())
    val selectedIso = selectedDate.toString()

    // Live entry for today (falls back to archived snapshot for past days)
    val entry = state.history[selectedIso]
    val totalMs = if (daysAgo == 0) {
        state.apps.values.sumOf { it.totalUsedMs }.coerceAtLeast(entry?.totalMs ?: 0L)
    } else {
        entry?.totalMs ?: 0L
    }
    val shortFormMs = if (daysAgo == 0) {
        state.apps.values.filter { it.hasSection }.sumOf { it.sectionUsedMs }.coerceAtLeast(entry?.shortFormMs ?: 0L)
    } else {
        entry?.shortFormMs ?: 0L
    }

    val perAppTotals: Map<String, Long> = if (daysAgo == 0) {
        state.apps.mapValues { (pkg, app) ->
            app.totalUsedMs.coerceAtLeast(entry?.perAppTotalMs?.get(pkg) ?: 0L)
        }
    } else {
        entry?.perAppTotalMs ?: emptyMap()
    }

    val perAppSections: Map<String, Long> = if (daysAgo == 0) {
        state.apps.mapValues { (pkg, app) ->
            app.sectionUsedMs.coerceAtLeast(entry?.perAppSectionMs?.get(pkg) ?: 0L)
        }
    } else {
        entry?.perAppSectionMs ?: emptyMap()
    }

    val orderedApps = listOf(
        Triple(SectionDetector.INSTAGRAM, "Instagram", "Reels"),
        Triple(SectionDetector.YOUTUBE, "YouTube", "Shorts"),
        Triple(SectionDetector.REDDIT, "Reddit", ""),
        Triple(SectionDetector.TWITTER, "X (Twitter)", "")
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Compact History Header + "Today" Jump Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "DAILY HISTORY",
                    color = MutedSand,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = GuardFont.uiFamily,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = if (daysAgo == 0) {
                        "Spin dial counter-clockwise to go back"
                    } else {
                        selectedDate.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.ENGLISH))
                    },
                    color = MutedSand.copy(alpha = 0.8f),
                    fontSize = 12.sp,
                    fontFamily = GuardFont.uiFamily
                )
            }

            if (daysAgo > 0) {
                Surface(
                    color = SurfaceElevated,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, PeachAccent.copy(alpha = 0.6f)),
                    modifier = Modifier.clickable {
                        GuardHaptics.confirm(view)
                        daysAgo = 0
                    }
                ) {
                    Text(
                        text = "Today",
                        color = PeachAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = GuardFont.uiFamily,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Pinned Rotary Haptic Dial + Flanking Quick Day Steppers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepCircleButton("‹", enabled = daysAgo < GuardStore.MAX_HISTORY_DAYS) {
                if (daysAgo < GuardStore.MAX_HISTORY_DAYS) {
                    GuardHaptics.dialTick(view)
                    daysAgo += 1
                } else {
                    GuardHaptics.reject(view)
                }
            }

            HistoryTimeDial(
                daysAgo = daysAgo,
                maxDaysAgo = GuardStore.MAX_HISTORY_DAYS,
                selectedDate = selectedDate,
                totalMs = totalMs,
                shortFormMs = shortFormMs,
                history = state.history,
                onDaysAgoChange = { daysAgo = it }
            )

            StepCircleButton("›", enabled = daysAgo > 0) {
                if (daysAgo > 0) {
                    GuardHaptics.dialTick(view)
                    daysAgo -= 1
                } else {
                    GuardHaptics.reject(view)
                }
            }
        }

        // Scrollable Per-App Breakdown for the Selected Day
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "APP BREAKDOWN",
                        color = MutedSand,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = GuardFont.uiFamily,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = formatReadableUsed(totalMs),
                        color = if (totalMs > 0L) PeachAccent else MutedSand,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = GuardFont.uiFamily,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                orderedApps.forEachIndexed { idx, (pkg, name, sectionName) ->
                    val appTotal = perAppTotals[pkg] ?: 0L
                    val appSection = perAppSections[pkg] ?: 0L
                    val share = if (totalMs > 0L) (appTotal.toFloat() / totalMs).coerceIn(0f, 1f) else 0f

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppEmblem(pkg = pkg, active = appTotal > 0L, size = 34.dp)

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = name,
                                        color = if (appTotal > 0L) WarmCream else MutedSand,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = GuardFont.uiFamily
                                    )
                                    if (sectionName.isNotEmpty() && appSection > 0L) {
                                        Text(
                                            text = "• $sectionName ${formatReadableUsed(appSection)}",
                                            color = PeachAccent.copy(alpha = 0.85f),
                                            fontSize = 11.sp,
                                            fontFamily = GuardFont.uiFamily
                                        )
                                    }
                                }
                                Text(
                                    text = formatReadableUsed(appTotal),
                                    color = if (appTotal > 0L) WarmCream else MutedSand.copy(alpha = 0.6f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = GuardFont.uiFamily,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceElevated)
                            ) {
                                if (share > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(fraction = share)
                                            .clip(CircleShape)
                                            .background(PeachAccent)
                                    )
                                }
                            }
                        }
                    }

                    if (idx < orderedApps.lastIndex) {
                        HorizontalDivider(color = SubtleBorder.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}

@Composable
fun AppStatusCard(
    app: AppUsageState,
    isPinLocked: Boolean,
    onCardClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            1.dp,
            if (app.isAppBlocked) CoralActive.copy(alpha = 0.55f) else SubtleBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCardClick() }
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppEmblem(pkg = app.packageName, active = app.isEnabled)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = app.displayName,
                            color = if (app.isEnabled) WarmCream else MutedSand,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = GuardFont.uiFamily
                        )
                        Text(
                            text = when {
                                !app.isEnabled -> "Paused"
                                app.isAppBlocked -> "App locked"
                                app.isSectionBlocked -> "${app.sectionName} locked"
                                else -> "Tap to edit limit"
                            },
                            color = if (app.isAppBlocked || app.isSectionBlocked) CoralActive else MutedSand,
                            fontSize = 12.sp,
                            fontFamily = GuardFont.uiFamily
                        )
                    }
                }

                Switch(
                    checked = app.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = WarmBlack,
                        checkedTrackColor = if (isPinLocked) PeachAccent.copy(alpha = 0.45f) else PeachAccent,
                        uncheckedThumbColor = MutedSand,
                        uncheckedTrackColor = SurfaceElevated,
                        uncheckedBorderColor = SubtleBorder
                    )
                )
            }

            if (app.isEnabled) {
                if (app.hasSection) {
                    UsageMeterRow(app.sectionName, app.sectionUsedMs, app.sectionLimitMs)
                }
                UsageMeterRow("Total app", app.totalUsedMs, app.totalLimitMs)
            }
        }
    }
}

/**
 * TAB 2: Tactile Timer Dial Console
 */
/**
 * TAB 2: Tactile Timer Dial Console
 */
@Composable
fun TimerTab(
    state: GuardUiState,
    selectedPkg: String,
    onSelectPkg: (String) -> Unit,
    onOpenShieldTab: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current

    val selectedApp = state.apps[selectedPkg]
    val canEditSection = state.mode == TimerMode.COMBINED || (selectedApp?.hasSection == true)
    var editingSection by remember { mutableStateOf(true) }

    LaunchedEffect(canEditSection) {
        if (!canEditSection) editingSection = false
    }

    val savedLimitMs = if (state.mode == TimerMode.COMBINED) {
        if (editingSection) state.combinedSectionLimitMs else state.combinedTotalLimitMs
    } else {
        if (editingSection) (selectedApp?.sectionLimitMs ?: 15 * 60_000L)
        else (selectedApp?.totalLimitMs ?: 45 * 60_000L)
    }
    val savedMinutes = (savedLimitMs / 60_000L).toInt().coerceIn(1, 180)

    var dialedMinutes by remember(state.mode, selectedPkg, editingSection, savedMinutes) {
        mutableIntStateOf(savedMinutes)
    }
    val hasUnsavedChanges = dialedMinutes != savedMinutes

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Scrollable upper deck -> gives all remaining space without EVER crushing the bottom Apply bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SegmentToggle(
                leftLabel = "Per app",
                rightLabel = "Combined pool",
                isLeftSelected = state.mode == TimerMode.SEPARATE,
                onSelectLeft = {
                    if (state.isPinLocked) {
                        GuardHaptics.reject(view)
                        Toast.makeText(context, "Locked by Friend PIN", Toast.LENGTH_SHORT).show()
                    } else {
                        GuardHaptics.tap(view)
                        GuardStore.setTimerMode(context, TimerMode.SEPARATE)
                    }
                },
                onSelectRight = {
                    if (state.isPinLocked) {
                        GuardHaptics.reject(view)
                        Toast.makeText(context, "Locked by Friend PIN", Toast.LENGTH_SHORT).show()
                    } else {
                        GuardHaptics.tap(view)
                        GuardStore.setTimerMode(context, TimerMode.COMBINED)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (state.mode == TimerMode.SEPARATE) {
                val selectorApps = listOf(
                    SectionDetector.INSTAGRAM to "IG",
                    SectionDetector.YOUTUBE to "YT",
                    SectionDetector.REDDIT to "Reddit",
                    SectionDetector.TWITTER to "X"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    selectorApps.forEach { (pkg, label) ->
                        val isSelected = selectedPkg == pkg
                        Surface(
                            color = if (isSelected) SurfaceElevated else SurfaceCard,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, if (isSelected) PeachAccent else SubtleBorder),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    GuardHaptics.tap(view)
                                    onSelectPkg(pkg)
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                AppEmblem(pkg = pkg, active = isSelected, size = 28.dp)
                                Text(
                                    text = label,
                                    color = if (isSelected) PeachAccent else MutedSand,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = GuardFont.uiFamily,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            // Unified Clock Console Card
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (canEditSection) {
                        SegmentToggle(
                            leftLabel = if (state.mode == TimerMode.COMBINED) {
                                "Reels / Shorts"
                            } else {
                                selectedApp?.sectionName ?: "Reels"
                            },
                            rightLabel = "Full app",
                            isLeftSelected = editingSection,
                            onSelectLeft = {
                                GuardHaptics.tap(view)
                                editingSection = true
                            },
                            onSelectRight = {
                                GuardHaptics.tap(view)
                                editingSection = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = "${selectedApp?.displayName?.uppercase() ?: "APP"} • DAILY LIMIT",
                            color = MutedSand,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = GuardFont.uiFamily,
                            letterSpacing = 0.8.sp
                        )
                    }

                    Text(
                        text = formatMinutesAsClock(dialedMinutes),
                        color = PeachAccent,
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.numberFamily,
                        letterSpacing = 2.sp,
                        maxLines = 1,
                        softWrap = false
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StepCircleButton("−", enabled = !state.isPinLocked && dialedMinutes > 1) {
                            if (!state.isPinLocked && dialedMinutes > 1) {
                                GuardHaptics.dialTick(view)
                                dialedMinutes -= 1
                            } else if (state.isPinLocked) {
                                GuardHaptics.reject(view)
                            }
                        }

                        Text(
                            text = if (hasUnsavedChanges) {
                                "New: ${formatReadableLimit(dialedMinutes * 60_000L)} (was ${formatReadableLimit(savedLimitMs)})"
                            } else {
                                "HR : MIN • Saved (${formatReadableLimit(savedLimitMs)})"
                            },
                            color = if (hasUnsavedChanges) CoralActive else MutedSand,
                            fontSize = 12.sp,
                            fontWeight = if (hasUnsavedChanges) FontWeight.SemiBold else FontWeight.Normal,
                            fontFamily = GuardFont.uiFamily,
                            maxLines = 1,
                            softWrap = false
                        )

                        StepCircleButton("+", enabled = !state.isPinLocked && dialedMinutes < 180) {
                            if (!state.isPinLocked && dialedMinutes < 180) {
                                GuardHaptics.dialTick(view)
                                dialedMinutes += 1
                            } else if (state.isPinLocked) {
                                GuardHaptics.reject(view)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(15 to "15m", 30 to "30m", 45 to "45m", 60 to "1h").forEach { (mins, label) ->
                            val active = dialedMinutes == mins
                            Surface(
                                color = if (active) SurfaceElevated else WarmBlack,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, if (active) PeachAccent else SubtleBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        if (!state.isPinLocked) {
                                            GuardHaptics.tap(view)
                                            dialedMinutes = mins
                                        } else {
                                            GuardHaptics.reject(view)
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) PeachAccent else MutedSand,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = GuardFont.uiFamily,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalTickFader(
                valueMinutes = dialedMinutes,
                minMinutes = 1,
                maxMinutes = 180,
                enabled = !state.isPinLocked,
                onValueChange = { dialedMinutes = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
            )
        }

        // Pinned outside the scroll container -> guaranteed full 62.dp height, zero compression
        if (state.isPinLocked) {
            Surface(
                color = SurfaceElevated,
                shape = CircleShape,
                border = BorderStroke(1.dp, CoralActive.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .clickable { onOpenShieldTab() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "Locked by Friend PIN • Tap to unlock",
                        color = CoralActive,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = GuardFont.uiFamily
                    )
                }
            }
        } else {
            SlideToApplyBar(
                label = "Slide to apply",
                highlight = hasUnsavedChanges,
                onApply = {
                    val ms = dialedMinutes * 60_000L
                    if (state.mode == TimerMode.COMBINED) {
                        GuardStore.updateCombinedLimit(context, editingSection, ms)
                    } else {
                        GuardStore.updateAppLimit(context, selectedPkg, editingSection, ms)
                    }
                    Toast.makeText(
                        context,
                        "Limit saved: ${formatReadableLimit(ms)}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }
}
/**
 * TAB 3: Protection Shield & Friend PIN
 */
@SuppressLint("BatteryLife")
@Composable
fun ShieldTab(state: GuardUiState) {
    val context = LocalContext.current
    val view = LocalView.current

    var showPinDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    val detectedBrowsers = remember { BrowserDetector.getInstalledBrowsers(context, forceRefresh = true) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, if (state.isPinLocked) PeachAccent else SubtleBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Friend PIN Lock",
                        color = WarmCream,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.uiFamily
                    )
                    Surface(
                        color = if (state.isPinLocked) PeachAccent else SurfaceElevated,
                        shape = CircleShape
                    ) {
                        Text(
                            text = if (state.isPinLocked) "Locked" else "Off",
                            color = if (state.isPinLocked) WarmBlack else MutedSand,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = GuardFont.uiFamily,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = if (state.isPinLocked) {
                        "Limits, toggles, resets, and Guard's Android permission pages are locked until your friend enters the PIN."
                    } else {
                        "Let a friend set a 4-digit PIN so you can't edit limits, toggle apps off, or disable Guard in Settings."
                    },
                    color = MutedSand,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    fontFamily = GuardFont.uiFamily
                )

                Button(
                    onClick = {
                        GuardHaptics.tap(view)
                        showPinDialog = true
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isPinLocked) SurfaceElevated else PeachAccent,
                        contentColor = if (state.isPinLocked) WarmCream else WarmBlack
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text(
                        text = if (state.isPinLocked) "Unlock with PIN" else "Set Friend PIN",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.uiFamily
                    )
                }
            }
        }

        PaymentPauseCard(state = state)

        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "PROTECTION HEALTH",
                    color = MutedSand,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = GuardFont.uiFamily,
                    letterSpacing = 0.8.sp
                )

                HealthRow(
                    title = "Accessibility Engine",
                    subtitle = "Detects Reels, Shorts & browser URLs",
                    ok = state.serviceRunning,
                    okLabel = "On",
                    badLabel = "Enable"
                ) {
                    GuardHaptics.tap(view)
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }

                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.5f))

                HealthRow(
                    title = "Lock Shield Overlay",
                    subtitle = "Covers blocked apps & sites cleanly",
                    ok = state.overlayGranted,
                    okLabel = "On",
                    badLabel = "Enable"
                ) {
                    GuardHaptics.tap(view)
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }

                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.5f))

                HealthRow(
                    title = "Background Battery",
                    subtitle = "Prevents Samsung from killing Guard",
                    ok = state.batteryUnrestricted,
                    okLabel = "Safe",
                    badLabel = "Fix"
                ) {
                    GuardHaptics.tap(view)
                    runCatching {
                        val intent = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}")
                        )
                        context.startActivity(intent)
                    }.onFailure {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }

                HorizontalDivider(color = SubtleBorder.copy(alpha = 0.5f))

                HealthRow(
                    title = "Browsers Watched",
                    subtitle = "Blocks IG, YT, Reddit & X on web",
                    ok = detectedBrowsers.isNotEmpty(),
                    okLabel = "${detectedBrowsers.size} active",
                    badLabel = "None"
                ) {
                    GuardHaptics.tap(view)
                    Toast.makeText(
                        context,
                        "Watching: ${detectedBrowsers.joinToString(", ")}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        OutlinedButton(
            onClick = {
                if (state.isPinLocked) {
                    GuardHaptics.reject(view)
                    Toast.makeText(context, "Locked by Friend PIN", Toast.LENGTH_SHORT).show()
                } else {
                    GuardHaptics.tap(view)
                    showResetDialog = true
                }
            },
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                text = "Reset Today's Usage",
                color = if (state.isPinLocked) MutedSand else WarmCream,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = GuardFont.uiFamily
            )
        }
    }

    if (showPinDialog) {
        FriendPinDialog(
            isUnlocking = state.isPinLocked,
            onDismiss = { showPinDialog = false },
            onPinSet = { newPin ->
                GuardStore.setFriendPin(context, newPin)
                GuardHaptics.confirm(view)
                Toast.makeText(context, "Friend PIN Lock enabled", Toast.LENGTH_SHORT).show()
                showPinDialog = false
            },
            onAttemptUnlock = { attempt ->
                val ok = GuardStore.unlockWithPin(context, attempt)
                if (ok) {
                    GuardHaptics.confirm(view)
                    Toast.makeText(context, "Unlocked", Toast.LENGTH_SHORT).show()
                    showPinDialog = false
                } else {
                    GuardHaptics.reject(view)
                }
                ok
            }
        )
    }

    if (showResetDialog) {
        ConfirmResetDialog(
            onDismiss = { showResetDialog = false },
            onConfirm = {
                GuardHaptics.confirm(view)
                GuardStore.resetTodayUsage(context)
                showResetDialog = false
                Toast.makeText(context, "Today's usage cleared", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
fun PaymentPauseCard(state: GuardUiState) {
    val context = LocalContext.current
    val view = LocalView.current
    val pauseMinutes = PaymentPause.DURATION_MS / 60_000L

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, if (state.isPaymentPaused) PeachAccent else SubtleBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Pause for payment",
                color = WarmCream,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.uiFamily
            )
            Text(
                text = when {
                    state.isPaymentPaused ->
                        "Guard is off so payment apps can run. It turns back on by itself."
                    state.canAutoResume ->
                        "Guard pauses for $pauseMinutes minutes when you open Google Pay, PhonePe, Paytm or BHIM. For other payment apps, pause it here first."
                    state.isPinLocked ->
                        "Not available while the Friend PIN is on until auto-resume is set up over adb. See the README."
                    else ->
                        "Turns Guard off so payment apps can run. You'll need to turn it back on in Accessibility settings afterwards."
                },
                color = MutedSand,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                fontFamily = GuardFont.uiFamily
            )
            Button(
                onClick = {
                    GuardHaptics.tap(view)
                    if (state.isPaymentPaused) {
                        PaymentPause.resume(context)
                    } else {
                        Toast.makeText(context, PaymentPause.start(context), Toast.LENGTH_LONG).show()
                    }
                },
                enabled = state.isPaymentPaused || state.serviceRunning,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PeachAccent,
                    contentColor = WarmBlack
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    text = if (state.isPaymentPaused) "Resume now" else "Pause Guard",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GuardFont.uiFamily
                )
            }
        }
    }
}

@Composable
fun HealthRow(
    title: String,
    subtitle: String,
    ok: Boolean,
    okLabel: String,
    badLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = WarmCream,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = GuardFont.uiFamily
            )
            Text(
                text = subtitle,
                color = MutedSand,
                fontSize = 12.sp,
                fontFamily = GuardFont.uiFamily
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Surface(
            color = if (ok) SurfaceElevated else CoralActive,
            shape = CircleShape
        ) {
            Text(
                text = if (ok) okLabel else badLabel,
                color = if (ok) PeachAccent else WarmBlack,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = GuardFont.uiFamily,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}