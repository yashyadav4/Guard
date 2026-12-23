package com.yy.guard

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yy.guard.ui.theme.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

object GuardHaptics {
    fun dialTick(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(code)
    }

    fun tap(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun confirm(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }

    fun reject(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        GuardStore.refreshSystemHealth(this)
    }
}

@Composable
fun GuardAppRoot() {
    val state by GuardStore.uiState.collectAsState()
    val view = LocalView.current

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = STATUS, 1 = TIMER, 2 = LOCK
    var activeEditPkg by remember { mutableStateOf(SectionDetector.INSTAGRAM) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        // Minimal Top Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "guard",
                color = WarmCream,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                fontFamily = GuardFont.displayFamily,
                letterSpacing = 1.sp
            )

            val healthy = state.serviceRunning && state.overlayGranted
            Surface(
                color = SurfaceCard,
                shape = CircleShape,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.clickable {
                    GuardHaptics.tap(view)
                    selectedTab = 2
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                            !healthy -> "SETUP"
                            state.isPinLocked -> "PIN LOCKED"
                            else -> "ACTIVE"
                        },
                        color = WarmCream,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.displayFamily
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                0 -> StatusTab(
                    state = state,
                    onEditApp = { pkg ->
                        GuardHaptics.tap(view)
                        activeEditPkg = pkg
                        selectedTab = 1
                    },
                    onOpenLockTab = {
                        GuardHaptics.tap(view)
                        selectedTab = 2
                    }
                )
                1 -> TimerTab(
                    state = state,
                    selectedPkg = activeEditPkg,
                    onSelectPkg = { activeEditPkg = it },
                    onOpenLockTab = {
                        GuardHaptics.tap(view)
                        selectedTab = 2
                    }
                )
                else -> LockSettingsTab(state = state)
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
 * TAB 0: Clean Status Dashboard
 */
@Composable
fun StatusTab(
    state: GuardUiState,
    onEditApp: (String) -> Unit,
    onOpenLockTab: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Compact alert strip ONLY if Engine or Shield is OFF
        if (!state.serviceRunning || !state.overlayGranted) {
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, CoralActive.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenLockTab() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (!state.serviceRunning) "Engine is OFF — tap to fix" else "Lock Shield OFF — tap to fix",
                        color = CoralActive,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.displayFamily
                    )
                    Text(
                        text = "FIX →",
                        color = WarmCream,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.displayFamily
                    )
                }
            }
        }

        // Clean Hero Summary Card
        val totalUsedAll = state.apps.values.filter { it.isEnabled }.sumOf { it.totalUsedMs }
        val poolRemaining = (state.combinedTotalLimitMs - state.combinedTotalUsedMs).coerceAtLeast(0L)

        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (state.mode == TimerMode.COMBINED) "SHARED POOL REMAINING" else "TODAY'S USAGE",
                    color = MutedSand,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GuardFont.displayFamily
                )
                Text(
                    text = formatMs(if (state.mode == TimerMode.COMBINED) poolRemaining else totalUsedAll),
                    color = PeachAccent,
                    fontSize = 46.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = GuardFont.displayFamily
                )
                if (state.mode == TimerMode.COMBINED) {
                    Spacer(modifier = Modifier.height(2.dp))
                    UsageMeterRow("Reels & Shorts Pool", state.combinedSectionUsedMs, state.combinedSectionLimitMs)
                    UsageMeterRow("All Apps Pool", state.combinedTotalUsedMs, state.combinedTotalLimitMs)
                }
            }
        }

        // App Cards
        val orderedPkgs = listOf(SectionDetector.INSTAGRAM, SectionDetector.YOUTUBE, SectionDetector.REDDIT)
        orderedPkgs.mapNotNull { state.apps[it] }.forEach { app ->
            AppStatusCard(
                app = app,
                isPinLocked = state.isPinLocked,
                onCardClick = { onEditApp(app.packageName) },
                onToggleEnabled = { enabled ->
                    if (state.isPinLocked) {
                        GuardHaptics.reject(view)
                        Toast.makeText(context, "Unlock Friend PIN in Lock tab", Toast.LENGTH_SHORT).show()
                    } else {
                        GuardHaptics.tap(view)
                        GuardStore.setAppEnabled(context, app.packageName, enabled)
                    }
                }
            )
        }
    }
}

/**
 * TAB 1: Decluttered Set Timer Screen
 */
@Composable
fun TimerTab(
    state: GuardUiState,
    selectedPkg: String,
    onSelectPkg: (String) -> Unit,
    onOpenLockTab: () -> Unit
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

    var dialedMinutes by remember(state.mode, selectedPkg, editingSection, savedLimitMs) {
        mutableIntStateOf((savedLimitMs / 60_000L).toInt().coerceIn(1, 180))
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Mode Switcher
        SegmentToggle(
            leftLabel = "SEPARATE",
            rightLabel = "COMBINED",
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

        // App Picker (only in Separate mode)
        if (state.mode == TimerMode.SEPARATE) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppChip("Instagram", selectedPkg == SectionDetector.INSTAGRAM, Modifier.weight(1f)) {
                    GuardHaptics.tap(view)
                    onSelectPkg(SectionDetector.INSTAGRAM)
                }
                AppChip("YouTube", selectedPkg == SectionDetector.YOUTUBE, Modifier.weight(1f)) {
                    GuardHaptics.tap(view)
                    onSelectPkg(SectionDetector.YOUTUBE)
                }
                AppChip("Reddit", selectedPkg == SectionDetector.REDDIT, Modifier.weight(1f)) {
                    GuardHaptics.tap(view)
                    onSelectPkg(SectionDetector.REDDIT)
                }
            }
        }

        // Unified Clock Card (Integrates Reels vs Full App toggle inside)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (canEditSection) {
                    SegmentToggle(
                        leftLabel = if (state.mode == TimerMode.COMBINED) "REELS / SHORTS" else (selectedApp?.sectionName?.uppercase() ?: "REELS"),
                        rightLabel = "FULL APP",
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
                        text = "REDDIT • FULL APP",
                        color = MutedSand,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.displayFamily
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    StepCircleButton("-") {
                        if (!state.isPinLocked && dialedMinutes > 1) {
                            GuardHaptics.dialTick(view)
                            dialedMinutes -= 1
                        } else if (state.isPinLocked) {
                            GuardHaptics.reject(view)
                        }
                    }
                    Text(
                        text = formatMinutesAsClock(dialedMinutes),
                        color = PeachAccent,
                        fontSize = 52.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = GuardFont.displayFamily,
                        letterSpacing = 2.sp
                    )
                    StepCircleButton("+") {
                        if (!state.isPinLocked && dialedMinutes < 180) {
                            GuardHaptics.dialTick(view)
                            dialedMinutes += 1
                        } else if (state.isPinLocked) {
                            GuardHaptics.reject(view)
                        }
                    }
                }

                // Minimal quick jumps (just 3 clean options)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(15 to "15m", 45 to "45m", 60 to "1h").forEach { (mins, label) ->
                        val active = dialedMinutes == mins
                        Surface(
                            color = if (active) SurfaceElevated else WarmBlack,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, if (active) PeachAccent else SubtleBorder),
                            modifier = Modifier.clickable {
                                if (!state.isPinLocked) {
                                    GuardHaptics.tap(view)
                                    dialedMinutes = mins
                                } else {
                                    GuardHaptics.reject(view)
                                }
                            }
                        ) {
                            Text(
                                text = label,
                                color = if (active) PeachAccent else MutedSand,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = GuardFont.displayFamily,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }

        // Tactile Horizontal Tick Bar
        HorizontalTickFader(
            valueMinutes = dialedMinutes,
            minMinutes = 1,
            maxMinutes = 180,
            enabled = !state.isPinLocked,
            onValueChange = { dialedMinutes = it },
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
        )

        Spacer(modifier = Modifier.weight(1f))

        // Bottom Bar: Slide to Apply (or Unlock prompt if Friend PIN is active)
        if (state.isPinLocked) {
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, CoralActive.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .clickable { onOpenLockTab() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "LOCKED BY FRIEND PIN • TAP TO UNLOCK",
                        color = CoralActive,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.displayFamily
                    )
                }
            }
        } else {
            SlideToApplyBar(
                label = "SLIDE TO APPLY",
                onApply = {
                    val ms = dialedMinutes * 60_000L
                    if (state.mode == TimerMode.COMBINED) {
                        GuardStore.updateCombinedLimit(context, editingSection, ms)
                    } else {
                        GuardStore.updateAppLimit(context, selectedPkg, editingSection, ms)
                    }
                    Toast.makeText(context, "Saved: ${formatMinutesAsClock(dialedMinutes)}", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

/**
 * TAB 2: Friend PIN Lock + System Health + Dev Tools
 */
@SuppressLint("BatteryLife")
@Composable
fun LockSettingsTab(state: GuardUiState) {
    val context = LocalContext.current
    val view = LocalView.current

    var showPinDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Friend PIN Lock Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(22.dp),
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
                        text = "FRIEND PIN LOCK",
                        color = WarmCream,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.displayFamily
                    )
                    Text(
                        text = if (state.isPinLocked) "LOCKED" else "OFF",
                        color = if (state.isPinLocked) PeachAccent else MutedSand,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.displayFamily
                    )
                }

                Text(
                    text = if (state.isPinLocked) {
                        "Timers, toggles, and Guard's Android Settings pages are locked until your friend enters the PIN."
                    } else {
                        "Have a friend set a 4-digit PIN so you can't raise limits, reset usage, or disable Guard in Settings."
                    },
                    color = MutedSand,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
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
                        text = if (state.isPinLocked) "UNLOCK WITH PIN" else "SET FRIEND PIN",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.displayFamily
                    )
                }
            }
        }

        // 2. System Health (Fixes Samsung auto-disabling Accessibility!)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "SYSTEM HEALTH",
                    color = MutedSand,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GuardFont.displayFamily
                )

                HealthRow(
                    title = "Accessibility Engine",
                    ok = state.serviceRunning,
                    okLabel = "ON",
                    badLabel = "TURN ON"
                ) {
                    GuardHaptics.tap(view)
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }

                HealthRow(
                    title = "Lock Shield Overlay",
                    ok = state.overlayGranted,
                    okLabel = "ON",
                    badLabel = "TURN ON"
                ) {
                    GuardHaptics.tap(view)
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }

                HealthRow(
                    title = "Battery Unrestricted",
                    ok = state.batteryUnrestricted,
                    okLabel = "SAFE",
                    badLabel = "FIX KILL"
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

                HealthRow(
                    title = "Retro Font File",
                    ok = GuardFont.isCustomLoaded,
                    okLabel = "LOADED",
                    badLabel = "MISSING"
                ) {
                    val msg = if (GuardFont.isCustomLoaded) {
                        "silkscreen_bold.ttf active"
                    } else {
                        "Place silkscreen_bold.ttf in app/res/font/"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            }
        }

        // 3. Tools (Disabled while Friend PIN is active)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    if (state.isPinLocked) {
                        GuardHaptics.reject(view)
                        Toast.makeText(context, "Locked by Friend PIN", Toast.LENGTH_SHORT).show()
                    } else {
                        GuardHaptics.confirm(view)
                        GuardStore.resetTodayUsage(context)
                        Toast.makeText(context, "Today's usage cleared", Toast.LENGTH_SHORT).show()
                    }
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(
                    text = "RESET TODAY",
                    color = if (state.isPinLocked) MutedSand else WarmCream,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GuardFont.displayFamily
                )
            }

            OutlinedButton(
                onClick = {
                    if (state.isPinLocked) {
                        GuardHaptics.reject(view)
                        Toast.makeText(context, "Locked by Friend PIN", Toast.LENGTH_SHORT).show()
                    } else {
                        GuardHaptics.confirm(view)
                        GuardStore.applyQuickTestLimits(context)
                        Toast.makeText(context, "Test limits: 15s / 45s", Toast.LENGTH_SHORT).show()
                    }
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (state.isPinLocked) SubtleBorder else PeachAccent.copy(alpha = 0.6f)),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(
                    text = "TEST 15s/45s",
                    color = if (state.isPinLocked) MutedSand else PeachAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GuardFont.displayFamily
                )
            }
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
}

@Composable
fun HealthRow(
    title: String,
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
        Text(title, color = WarmCream, fontSize = 14.sp)
        Surface(
            color = if (ok) SurfaceElevated else CoralActive,
            shape = CircleShape
        ) {
            Text(
                text = if (ok) okLabel else badLabel,
                color = if (ok) PeachAccent else WarmBlack,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.displayFamily,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}

/**
 * Tactile 4-digit PIN Keypad Dialog (Set with 2-step confirmation OR Unlock)
 */
@Composable
fun FriendPinDialog(
    isUnlocking: Boolean,
    onDismiss: () -> Unit,
    onPinSet: (String) -> Unit,
    onAttemptUnlock: (String) -> Boolean
) {
    val view = LocalView.current
    var entered by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val headline = when {
        isUnlocking -> "ENTER FRIEND PIN"
        firstPin == null -> "SET 4-DIGIT PIN"
        else -> "CONFIRM PIN"
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = headline,
                    color = WarmCream,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GuardFont.displayFamily
                )

                // 4 PIN Dots
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    for (i in 0 until 4) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(if (i < entered.length) PeachAccent else SurfaceElevated)
                                .border(1.dp, if (i < entered.length) PeachAccent else SubtleBorder, CircleShape)
                        )
                    }
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        color = CoralActive,
                        fontSize = 11.sp,
                        fontFamily = GuardFont.displayFamily
                    )
                }

                // Keypad Grid
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("CLR", "0", "⌫")
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { key ->
                                Surface(
                                    color = SurfaceElevated,
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(54.dp)
                                        .clickable {
                                            GuardHaptics.tap(view)
                                            errorMsg = null
                                            when (key) {
                                                "CLR" -> entered = ""
                                                "⌫" -> if (entered.isNotEmpty()) entered = entered.dropLast(1)
                                                else -> {
                                                    if (entered.length < 4) {
                                                        entered += key
                                                        if (entered.length == 4) {
                                                            if (isUnlocking) {
                                                                if (!onAttemptUnlock(entered)) {
                                                                    errorMsg = "WRONG PIN"
                                                                    entered = ""
                                                                }
                                                            } else if (firstPin == null) {
                                                                firstPin = entered
                                                                entered = ""
                                                            } else if (firstPin == entered) {
                                                                onPinSet(entered)
                                                            } else {
                                                                GuardHaptics.reject(view)
                                                                errorMsg = "PINS DIDN'T MATCH"
                                                                firstPin = null
                                                                entered = ""
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = key,
                                            color = if (key == "CLR" || key == "⌫") MutedSand else WarmCream,
                                            fontSize = if (key == "CLR") 11.sp else 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = GuardFont.displayFamily
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                TextButton(onClick = onDismiss) {
                    Text(
                        text = "CANCEL",
                        color = MutedSand,
                        fontSize = 11.sp,
                        fontFamily = GuardFont.displayFamily
                    )
                }
            }
        }
    }
}

@Composable
fun HorizontalTickFader(
    valueMinutes: Int,
    minMinutes: Int,
    maxMinutes: Int,
    enabled: Boolean,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    var widthPx by remember { mutableFloatStateOf(1f) }
    var lastEmitted by remember { mutableIntStateOf(valueMinutes) }
    val currentOnChange by rememberUpdatedState(onValueChange)
    val isEnabled by rememberUpdatedState(enabled)

    LaunchedEffect(valueMinutes) { lastEmitted = valueMinutes }

    val fraction = ((valueMinutes - minMinutes).toFloat() / (maxMinutes - minMinutes)).coerceIn(0f, 1f)

    fun updateFromX(x: Float) {
        if (!isEnabled) return
        val frac = (x / widthPx).coerceIn(0f, 1f)
        val newVal = (minMinutes + frac * (maxMinutes - minMinutes)).roundToInt().coerceIn(minMinutes, maxMinutes)
        if (newVal != lastEmitted) {
            lastEmitted = newVal
            GuardHaptics.dialTick(view)
            currentOnChange(newVal)
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(SurfaceCard)
            .border(1.dp, SubtleBorder, RoundedCornerShape(22.dp))
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) { detectTapGestures { offset -> updateFromX(offset.x) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    updateFromX(change.position.x)
                }
            }
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val tickCount = 31
            val activeIndex = (fraction * (tickCount - 1)).roundToInt()
            val spacing = size.width / (tickCount - 1)

            for (i in 0 until tickCount) {
                val x = i * spacing
                val isActive = i == activeIndex
                val isMajor = i % 5 == 0
                val strokeWidth = if (isActive) 6.dp.toPx() else 2.dp.toPx()
                val verticalInset = when {
                    isActive -> 0f
                    isMajor -> 6.dp.toPx()
                    else -> 12.dp.toPx()
                }
                val color = when {
                    isActive -> if (enabled) CoralActive else MutedSand
                    i < activeIndex -> PeachAccent.copy(alpha = if (enabled) 0.55f else 0.25f)
                    else -> SubtleBorder
                }

                drawRoundRect(
                    color = color,
                    topLeft = Offset(x - strokeWidth / 2f, verticalInset),
                    size = Size(strokeWidth, size.height - verticalInset * 2f),
                    cornerRadius = CornerRadius(strokeWidth / 2f, strokeWidth / 2f)
                )
            }
        }
    }
}

@Composable
fun SlideToApplyBar(label: String, onApply: () -> Unit) {
    val view = LocalView.current
    val density = LocalDensity.current
    val currentOnApply by rememberUpdatedState(onApply)

    val thumbWidthDp = 62.dp
    val padDp = 8.dp
    val thumbWidthPx = with(density) { thumbWidthDp.toPx() }
    val padPx = with(density) { padDp.toPx() }

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    val maxDragPx = (trackWidthPx - thumbWidthPx - padPx * 2f).coerceAtLeast(1f)

    var rawOffsetPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var tickedHalfway by remember { mutableStateOf(false) }
    var justSaved by remember { mutableStateOf(false) }

    val animatedOffsetPx by animateFloatAsState(targetValue = rawOffsetPx, label = "slideOffset")
    val displayOffsetPx = if (isDragging) rawOffsetPx else animatedOffsetPx
    val progress = (displayOffsetPx / maxDragPx).coerceIn(0f, 1f)

    LaunchedEffect(justSaved) {
        if (justSaved) {
            delay(900L)
            justSaved = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(SurfaceCard)
            .border(
                width = 1.dp,
                color = if (justSaved || progress > 0.8f) PeachAccent else SubtleBorder,
                shape = RoundedCornerShape(22.dp)
            )
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction = if (justSaved) 1f else progress)
                .background(PeachAccent.copy(alpha = if (justSaved) 0.25f else 0.16f))
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = if (justSaved) "APPLIED ✓" else "$label  >>>",
                color = if (justSaved) PeachAccent else WarmCream.copy(alpha = (1f - progress * 0.8f).coerceAtLeast(0.2f)),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.displayFamily,
                letterSpacing = 1.5.sp
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = padDp)
                .offset { IntOffset(displayOffsetPx.roundToInt(), 0) }
                .size(width = thumbWidthDp, height = 46.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (justSaved) PeachAccent else WarmCream)
                .pointerInput(maxDragPx) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            tickedHalfway = false
                            GuardHaptics.tap(view)
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val next = (rawOffsetPx + dragAmount).coerceIn(0f, maxDragPx)
                            rawOffsetPx = next
                            if (!tickedHalfway && next >= maxDragPx * 0.5f) {
                                tickedHalfway = true
                                GuardHaptics.dialTick(view)
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            if (rawOffsetPx >= maxDragPx * 0.78f) {
                                GuardHaptics.confirm(view)
                                justSaved = true
                                currentOnApply()
                            }
                            rawOffsetPx = 0f
                        },
                        onDragCancel = {
                            isDragging = false
                            rawOffsetPx = 0f
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(15.dp)) {
                val path = Path().apply {
                    moveTo(2f, 0f)
                    lineTo(size.width, size.height / 2f)
                    lineTo(2f, size.height)
                    close()
                }
                drawPath(path, color = WarmBlack)
            }
        }
    }
}

@Composable
fun StepCircleButton(symbol: String, onClick: () -> Unit) {
    Surface(
        color = SurfaceElevated,
        shape = CircleShape,
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier
            .size(38.dp)
            .clickable { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = symbol,
                color = WarmCream,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.displayFamily
            )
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
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCardClick() }
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = app.displayName,
                        color = WarmCream,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = GuardFont.displayFamily
                    )
                    if (app.isAppBlocked || app.isSectionBlocked) {
                        Text(
                            text = if (app.isAppBlocked) "LOCKED" else "${app.sectionName.uppercase()} OUT",
                            color = CoralActive,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = GuardFont.displayFamily
                        )
                    }
                }

                Switch(
                    checked = app.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = WarmBlack,
                        checkedTrackColor = if (isPinLocked) PeachAccent.copy(alpha = 0.5f) else PeachAccent,
                        uncheckedThumbColor = MutedSand,
                        uncheckedTrackColor = SurfaceElevated
                    )
                )
            }

            if (app.hasSection) {
                UsageMeterRow(app.sectionName, app.sectionUsedMs, app.sectionLimitMs)
            }
            UsageMeterRow("Total", app.totalUsedMs, app.totalLimitMs)
        }
    }
}

@Composable
fun UsageMeterRow(label: String, usedMs: Long, limitMs: Long) {
    val progress = (usedMs.toFloat() / limitMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = MutedSand, fontSize = 12.sp)
            Text(
                text = "${formatMs(usedMs)} / ${formatMs(limitMs)}",
                color = PeachAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.displayFamily
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            color = if (progress >= 1f) CoralActive else PeachAccent,
            trackColor = SurfaceElevated
        )
    }
}

@Composable
fun SegmentToggle(
    leftLabel: String,
    rightLabel: String,
    isLeftSelected: Boolean,
    onSelectLeft: () -> Unit,
    onSelectRight: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(WarmBlack)
            .border(1.dp, SubtleBorder, RoundedCornerShape(14.dp))
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(11.dp))
                .background(if (isLeftSelected) PeachAccent else Color.Transparent)
                .clickable { onSelectLeft() }
                .padding(vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = leftLabel,
                color = if (isLeftSelected) WarmBlack else MutedSand,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.displayFamily
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(11.dp))
                .background(if (!isLeftSelected) PeachAccent else Color.Transparent)
                .clickable { onSelectRight() }
                .padding(vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = rightLabel,
                color = if (!isLeftSelected) WarmBlack else MutedSand,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.displayFamily
            )
        }
    }
}

@Composable
fun AppChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        color = if (selected) SurfaceElevated else SurfaceCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (selected) PeachAccent else SubtleBorder),
        modifier = modifier.clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) PeachAccent else MutedSand,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.displayFamily
            )
        }
    }
}

@Composable
fun BottomPillNav(selectedTab: Int, onSelectTab: (Int) -> Unit) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            color = SurfaceCard,
            shape = CircleShape,
            border = BorderStroke(1.dp, SubtleBorder)
        ) {
            Row(
                modifier = Modifier.padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NavPillItem("STATUS", selectedTab == 0) { onSelectTab(0) }
                NavPillItem("TIMER", selectedTab == 1) { onSelectTab(1) }
                NavPillItem("LOCK", selectedTab == 2) { onSelectTab(2) }
            }
        }
    }
}

@Composable
fun NavPillItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) PeachAccent else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) WarmBlack else PeachAccent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = GuardFont.displayFamily,
            letterSpacing = 1.sp
        )
    }
}

private fun formatMinutesAsClock(totalMinutes: Int): String {
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return "%02d:%02d".format(hours, mins)
}

private fun formatMs(ms: Long): String {
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%02d:%02d".format(min, sec)
}