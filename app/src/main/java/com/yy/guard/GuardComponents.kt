package com.yy.guard

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.yy.guard.ui.theme.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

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

@Composable
fun AppEmblem(
    pkg: String,
    active: Boolean,
    size: Dp = 38.dp
) {
    val glyphColor = if (active) PeachAccent else MutedSand
    val bgColor = if (active) SurfaceElevated else WarmBlack

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(
                1.dp,
                if (active) SubtleBorder else SubtleBorder.copy(alpha = 0.5f),
                RoundedCornerShape(12.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.48f)) {
            val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
            when (pkg) {
                SectionDetector.INSTAGRAM -> {
                    drawRoundRect(
                        color = glyphColor,
                        cornerRadius = CornerRadius(this.size.width * 0.28f),
                        style = stroke
                    )
                    drawCircle(
                        color = glyphColor,
                        radius = this.size.width * 0.22f,
                        style = stroke
                    )
                    drawCircle(
                        color = glyphColor,
                        radius = this.size.width * 0.065f,
                        center = Offset(this.size.width * 0.76f, this.size.height * 0.24f)
                    )
                }

                SectionDetector.YOUTUBE -> {
                    val canvasSize = this.size
                    val h = canvasSize.height * 0.74f
                    val top = (canvasSize.height - h) / 2f
                    drawRoundRect(
                        color = glyphColor,
                        topLeft = Offset(0f, top),
                        size = Size(canvasSize.width, h),
                        cornerRadius = CornerRadius(canvasSize.width * 0.22f),
                        style = stroke
                    )
                    val play = Path().apply {
                        moveTo(canvasSize.width * 0.40f, canvasSize.height * 0.34f)
                        lineTo(canvasSize.width * 0.68f, canvasSize.height * 0.50f)
                        lineTo(canvasSize.width * 0.40f, canvasSize.height * 0.66f)
                        close()
                    }
                    drawPath(play, color = glyphColor)
                }

                SectionDetector.REDDIT -> {
                    val headTop = this.size.height * 0.34f
                    val headH = this.size.height * 0.56f
                    drawOval(
                        color = glyphColor,
                        topLeft = Offset(this.size.width * 0.06f, headTop),
                        size = Size(this.size.width * 0.88f, headH),
                        style = stroke
                    )
                    drawLine(
                        color = glyphColor,
                        start = Offset(this.size.width * 0.50f, headTop),
                        end = Offset(this.size.width * 0.62f, this.size.height * 0.14f),
                        strokeWidth = 1.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = glyphColor,
                        radius = this.size.width * 0.08f,
                        center = Offset(this.size.width * 0.74f, this.size.height * 0.14f)
                    )
                    drawCircle(
                        color = glyphColor,
                        radius = this.size.width * 0.075f,
                        center = Offset(this.size.width * 0.35f, headTop + headH * 0.48f)
                    )
                    drawCircle(
                        color = glyphColor,
                        radius = this.size.width * 0.075f,
                        center = Offset(this.size.width * 0.65f, headTop + headH * 0.48f)
                    )
                }

                SectionDetector.TWITTER -> {
                    val inset = this.size.width * 0.14f
                    drawLine(
                        color = glyphColor,
                        start = Offset(inset, inset),
                        end = Offset(this.size.width - inset, this.size.height - inset),
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = glyphColor,
                        start = Offset(this.size.width - inset, inset),
                        end = Offset(inset, this.size.height - inset),
                        strokeWidth = 2.0.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
fun NavTabIcon(tabIndex: Int, tint: Color, modifier: Modifier = Modifier.size(16.dp)) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (tabIndex) {
            0 -> {
                // Status bars
                val w = size.width * 0.22f
                drawRoundRect(tint, Offset(0f, size.height * 0.45f), Size(w, size.height * 0.55f), CornerRadius(3f))
                drawRoundRect(tint, Offset(size.width * 0.39f, size.height * 0.12f), Size(w, size.height * 0.88f), CornerRadius(3f))
                drawRoundRect(tint, Offset(size.width * 0.78f, size.height * 0.30f), Size(w, size.height * 0.70f), CornerRadius(3f))
            }
            1 -> {
                // History rewind arc + hands
                drawArc(
                    color = tint,
                    startAngle = -140f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(size.width * 0.10f, size.height * 0.10f),
                    size = Size(size.width * 0.80f, size.height * 0.80f),
                    style = stroke
                )
                // Rewind arrow tip at top-left
                val arrow = Path().apply {
                    moveTo(size.width * 0.08f, size.height * 0.16f)
                    lineTo(size.width * 0.16f, size.height * 0.36f)
                    lineTo(size.width * 0.34f, size.height * 0.26f)
                }
                drawPath(arrow, color = tint, style = stroke)
                // Center hands
                drawLine(tint, center, Offset(center.x, size.height * 0.32f), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, center, Offset(size.width * 0.66f, center.y), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
            }
            2 -> {
                // Timers dial
                drawCircle(tint, radius = size.minDimension * 0.43f, style = stroke)
                drawLine(tint, center, Offset(center.x, size.height * 0.26f), strokeWidth = 1.7.dp.toPx(), cap = StrokeCap.Round)
                drawLine(tint, center, Offset(size.width * 0.72f, center.y), strokeWidth = 1.7.dp.toPx(), cap = StrokeCap.Round)
            }
            else -> {
                // Shield padlock
                val bodyTop = size.height * 0.44f
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.14f, bodyTop),
                    size = Size(size.width * 0.72f, size.height * 0.50f),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(size.width * 0.28f, size.height * 0.10f),
                    size = Size(size.width * 0.44f, size.height * 0.56f),
                    style = stroke
                )
            }
        }
    }
}

@Composable
fun UsageMeterRow(label: String, usedMs: Long, limitMs: Long) {
    val rawProgress = (usedMs.toFloat() / limitMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(targetValue = rawProgress, label = "meter")
    val barColor by animateColorAsState(
        targetValue = if (rawProgress >= 1f) CoralActive else PeachAccent,
        label = "barColor"
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = MutedSand,
                fontSize = 12.sp,
                fontFamily = GuardFont.uiFamily
            )
            Text(
                text = "${formatReadableUsed(usedMs)} / ${formatReadableLimit(limitMs)}",
                color = if (rawProgress >= 1f) CoralActive else WarmCream,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = GuardFont.uiFamily,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(SurfaceElevated)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction = animatedProgress)
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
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
            .clip(RoundedCornerShape(16.dp))
            .background(WarmBlack)
            .border(1.dp, SubtleBorder, RoundedCornerShape(16.dp))
            .padding(4.dp)
    ) {
        val leftBg by animateColorAsState(if (isLeftSelected) PeachAccent else Color.Transparent, label = "lBg")
        val rightBg by animateColorAsState(if (!isLeftSelected) PeachAccent else Color.Transparent, label = "rBg")

        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(leftBg)
                .clickable { onSelectLeft() }
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = leftLabel,
                color = if (isLeftSelected) WarmBlack else MutedSand,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = GuardFont.uiFamily,
                maxLines = 1,
                softWrap = false
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(rightBg)
                .clickable { onSelectRight() }
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = rightLabel,
                color = if (!isLeftSelected) WarmBlack else MutedSand,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = GuardFont.uiFamily,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun StepCircleButton(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    val contentColor = if (enabled) WarmCream else MutedSand.copy(alpha = 0.45f)
    Surface(
        color = SurfaceElevated,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (enabled) SubtleBorder else SubtleBorder.copy(alpha = 0.35f)),
        modifier = Modifier
            .size(42.dp)
            .aspectRatio(1f)
            .clip(CircleShape)
            .clickable { onClick() }
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            if (symbol == "‹" || symbol == "›") {
                val pointsRight = symbol == "›"
                Canvas(modifier = Modifier.size(16.dp)) {
                    val midY = size.height / 2f
                    val halfY = size.height * 0.30f
                    val leftX = size.width * 0.36f
                    val rightX = size.width * 0.64f
                    val path = Path().apply {
                        if (pointsRight) {
                            moveTo(leftX, midY - halfY)
                            lineTo(rightX, midY)
                            lineTo(leftX, midY + halfY)
                        } else {
                            moveTo(rightX, midY - halfY)
                            lineTo(leftX, midY)
                            lineTo(rightX, midY + halfY)
                        }
                    }
                    drawPath(
                        path = path,
                        color = contentColor,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            } else {
                Text(
                    text = symbol,
                    color = contentColor,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = GuardFont.uiFamily
                )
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

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(SurfaceCard)
            .border(1.dp, SubtleBorder, RoundedCornerShape(22.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) { detectTapGestures { offset -> updateFromX(offset.x) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        updateFromX(change.position.x)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val tickCount = 37
                val activeIndex = (fraction * (tickCount - 1)).roundToInt()
                val spacing = size.width / (tickCount - 1)

                for (i in 0 until tickCount) {
                    val x = i * spacing
                    val isActive = i == activeIndex
                    val isMajor = i % 6 == 0
                    val strokeWidth = if (isActive) 6.dp.toPx() else 2.dp.toPx()
                    val verticalInset = when {
                        isActive -> 0f
                        isMajor -> 5.dp.toPx()
                        else -> 11.dp.toPx()
                    }
                    val color = when {
                        isActive -> if (enabled) CoralActive else MutedSand
                        i < activeIndex -> PeachAccent.copy(alpha = if (enabled) 0.55f else 0.22f)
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("1m", "1h", "2h", "3h").forEach { mark ->
                Text(
                    text = mark,
                    color = MutedSand.copy(alpha = 0.75f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = GuardFont.uiFamily
                )
            }
        }
    }
}

/**
 * Rebuilt Slide-to-Apply Bar:
 * - Drag tracked on the stationary outer track -> 100% jitter-free 1:1 finger tracking
 * - Progressive haptic clicks + distinct lock-in pulse at 82% threshold before release
 * - Clean spring snap-back + full-pill "Limit Applied" confirmation morph
 */
@Composable
fun SlideToApplyBar(
    label: String,
    highlight: Boolean,
    onApply: () -> Unit
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val currentOnApply by rememberUpdatedState(onApply)

    val barHeightDp = 62.dp
    val padDp = 6.dp
    val thumbSizeDp = 50.dp

    val thumbPx = with(density) { thumbSizeDp.toPx() }
    val padPx = with(density) { padDp.toPx() }

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    val maxDragPx = (trackWidthPx - thumbPx - padPx * 2f).coerceAtLeast(1f)

    var rawOffsetPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var justSaved by remember { mutableStateOf(false) }

    val targetOffsetPx = when {
        justSaved -> maxDragPx
        isDragging -> rawOffsetPx
        else -> 0f
    }

    val animatedOffsetPx by animateFloatAsState(
        targetValue = targetOffsetPx,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "slideSpring"
    )
    val displayOffsetPx = if (isDragging) rawOffsetPx else animatedOffsetPx
    val progress = (displayOffsetPx / maxDragPx).coerceIn(0f, 1f)
    val readyToCommit = progress >= 0.82f

    LaunchedEffect(justSaved) {
        if (justSaved) {
            delay(1000L)
            justSaved = false
            rawOffsetPx = 0f
        }
    }

    val trackBg by animateColorAsState(
        targetValue = if (justSaved) PeachAccent else SurfaceCard,
        label = "slideTrackBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            justSaved || readyToCommit -> PeachAccent
            highlight -> PeachAccent.copy(alpha = 0.55f)
            else -> SubtleBorder
        },
        label = "slideBorder"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeightDp)
            .clip(CircleShape)
            .background(trackBg)
            .border(1.dp, borderColor, CircleShape)
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
            .pointerInput(maxDragPx, justSaved) {
                if (justSaved) return@pointerInput
                var grabbed = false
                var passed35 = false
                var passed65 = false
                var passedCommit = false

                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        // Generous hit area around the handle (left ~35% of the bar)
                        if (startOffset.x <= thumbPx + padPx * 4f + 48f) {
                            grabbed = true
                            isDragging = true
                            passed35 = false
                            passed65 = false
                            passedCommit = false
                            GuardHaptics.tap(view)
                        } else {
                            grabbed = false
                        }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        if (!grabbed) return@detectHorizontalDragGestures
                        change.consume()
                        val next = (rawOffsetPx + dragAmount).coerceIn(0f, maxDragPx)
                        rawOffsetPx = next
                        val frac = next / maxDragPx

                        if (!passed35 && frac >= 0.35f) {
                            passed35 = true
                            GuardHaptics.dialTick(view)
                        }
                        if (!passed65 && frac >= 0.65f) {
                            passed65 = true
                            GuardHaptics.dialTick(view)
                        }
                        if (!passedCommit && frac >= 0.82f) {
                            passedCommit = true
                            GuardHaptics.confirm(view)
                        } else if (passedCommit && frac < 0.72f) {
                            passedCommit = false
                        }
                    },
                    onDragEnd = {
                        if (!grabbed) return@detectHorizontalDragGestures
                        val shouldCommit = rawOffsetPx >= maxDragPx * 0.82f
                        isDragging = false
                        grabbed = false
                        if (shouldCommit) {
                            justSaved = true
                            rawOffsetPx = maxDragPx
                            currentOnApply()
                        } else {
                            rawOffsetPx = 0f
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                        grabbed = false
                        rawOffsetPx = 0f
                    }
                )
            }
    ) {
        // Clean pill-shaped trail that ends flush with the moving handle
        if (!justSaved && displayOffsetPx > 1f) {
            val fillWidthDp = with(density) { (padPx + displayOffsetPx + thumbPx).toDp() }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(fillWidthDp)
                    .padding(padDp)
                    .clip(CircleShape)
                    .background(
                        if (readyToCommit) PeachAccent.copy(alpha = 0.32f)
                        else PeachAccent.copy(alpha = 0.16f)
                    )
            )
        }

        // Prompt label centered in the open track area (shifts cleanly past the resting handle)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = if (justSaved) 0.dp else thumbSizeDp + padDp, end = if (justSaved) 0.dp else 18.dp),
            contentAlignment = Alignment.Center
        ) {
            if (justSaved) {
                Text(
                    text = "Limit applied ✓",
                    color = WarmBlack,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GuardFont.uiFamily,
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (readyToCommit) "Release to save" else label,
                        color = if (readyToCommit) PeachAccent
                        else WarmCream.copy(alpha = (0.88f - progress * 0.65f).coerceAtLeast(0.18f)),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = GuardFont.uiFamily,
                        maxLines = 1,
                        softWrap = false
                    )
                    if (!readyToCommit) {
                        Text(
                            text = "››",
                            color = (if (highlight) PeachAccent else MutedSand)
                                .copy(alpha = (0.9f - progress * 0.9f).coerceAtLeast(0f)),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = GuardFont.uiFamily
                        )
                    }
                }
            }
        }

        // Circular tactile thumb handle
        if (!justSaved) {
            val thumbBg by animateColorAsState(
                targetValue = when {
                    readyToCommit -> CoralActive
                    highlight || isDragging -> PeachAccent
                    else -> WarmCream
                },
                label = "thumbBg"
            )

            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = padDp)
                    .offset { IntOffset(displayOffsetPx.roundToInt(), 0) }
                    .size(thumbSizeDp)
                    .clip(CircleShape)
                    .background(thumbBg),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(16.dp)) {
                    val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    if (readyToCommit) {
                        // Crisp checkmark when threshold is crossed
                        val check = Path().apply {
                            moveTo(size.width * 0.15f, size.height * 0.52f)
                            lineTo(size.width * 0.42f, size.height * 0.78f)
                            lineTo(size.width * 0.88f, size.height * 0.24f)
                        }
                        drawPath(check, color = WarmBlack, style = stroke)
                    } else {
                        // Crisp forward arrow
                        drawLine(
                            color = WarmBlack,
                            start = Offset(size.width * 0.16f, size.height * 0.5f),
                            end = Offset(size.width * 0.82f, size.height * 0.5f),
                            strokeWidth = 2.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        val head = Path().apply {
                            moveTo(size.width * 0.52f, size.height * 0.20f)
                            lineTo(size.width * 0.84f, size.height * 0.50f)
                            lineTo(size.width * 0.52f, size.height * 0.80f)
                        }
                        drawPath(head, color = WarmBlack, style = stroke)
                    }
                }
            }
        }
    }
}

/**
 * Tactile Rotary Time-Travel Dial for the History Page:
 * - Spin counter-clockwise to travel back in time, clockwise to return toward Today.
 * - Crisp hardware haptic detent on every day (18 degrees per day) + boundary stop bump.
 * - Silkscreen strictly reserved for the focal total social time readout in the center.
 */
@Composable
fun HistoryTimeDial(
    daysAgo: Int,
    maxDaysAgo: Int,
    selectedDate: LocalDate,
    totalMs: Long,
    shortFormMs: Long,
    history: Map<String, DailyHistoryEntry>,
    onDaysAgoChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val latestDaysAgo by rememberUpdatedState(daysAgo)
    val latestOnChange by rememberUpdatedState(onDaysAgoChange)

    // Continuous visual rotation angle driven by thumb rotation or +/- button taps
    var targetAngleDeg by remember { mutableFloatStateOf(0f) }
    var isSpinning by remember { mutableStateOf(false) }

    val animatedAngleDeg by animateFloatAsState(
        targetValue = targetAngleDeg,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "dialSpin"
    )
    val renderAngleDeg = if (isSpinning) targetAngleDeg else animatedAngleDeg

    // Keep visual angle synced when user jumps via "Back to Today" or arrow buttons
    LaunchedEffect(daysAgo) {
        if (!isSpinning) {
            targetAngleDeg = -daysAgo * 18f
        }
    }

    val dateTitle = when (daysAgo) {
        0 -> "Today"
        1 -> "Yesterday"
        else -> selectedDate.format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))
    }
    val daySubtitle = selectedDate.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(1f)
            .pointerInput(maxDaysAgo) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val dx0 = down.position.x - cx
                    val dy0 = down.position.y - cy
                    val dist0 = hypot(dx0, dy0)

                    // Only capture rotary drags on the outer bezel ring
                    if (dist0 < min(size.width, size.height) * 0.22f) return@awaitEachGesture

                    down.consume()
                    isSpinning = true
                    var lastAngle = atan2(dy0, dx0)
                    var accumDeg = 0f
                    var localDays = latestDaysAgo
                    var hitEdge = false
                    GuardHaptics.tap(view)

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()

                            val dx = change.position.x - cx
                            val dy = change.position.y - cy
                            if (hypot(dx, dy) < min(size.width, size.height) * 0.14f) continue

                            val newAngle = atan2(dy, dx)
                            var deltaDeg = Math.toDegrees((newAngle - lastAngle).toDouble()).toFloat()
                            if (deltaDeg > 180f) deltaDeg -= 360f
                            if (deltaDeg < -180f) deltaDeg += 360f
                            lastAngle = newAngle

                            // Resist spinning past physical bounds (Today / 60 days back)
                            val pushingPastToday = localDays == 0 && deltaDeg > 0f
                            val pushingPastOldest = localDays >= maxDaysAgo && deltaDeg < 0f
                            if (pushingPastToday || pushingPastOldest) {
                                if (!hitEdge) {
                                    hitEdge = true
                                    GuardHaptics.reject(view)
                                }
                                continue
                            }

                            hitEdge = false
                            targetAngleDeg += deltaDeg
                            accumDeg += deltaDeg

                            val stepDeg = 18f
                            while (accumDeg <= -stepDeg && localDays < maxDaysAgo) {
                                accumDeg += stepDeg
                                localDays += 1
                                GuardHaptics.dialTick(view)
                                latestOnChange(localDays)
                            }
                            while (accumDeg >= stepDeg && localDays > 0) {
                                accumDeg -= stepDeg
                                localDays -= 1
                                GuardHaptics.dialTick(view)
                                latestOnChange(localDays)
                            }
                        }
                    } finally {
                        isSpinning = false
                        targetAngleDeg = -localDays * 18f
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val dialDp = maxWidth
        val scale = (dialDp.value / 258f).coerceIn(0.65f, 1.15f)

        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension / 2f - (4f * scale).dp.toPx()
            val ringStroke = (outerR * 0.255f).coerceAtLeast(20.dp.toPx())
            val innerR = outerR - ringStroke

            // 1. Matte outer dial bezel
            drawCircle(color = SurfaceCard, radius = outerR, center = center)
            drawCircle(
                color = SubtleBorder,
                radius = outerR,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )

            // 2. Rotating hardware tick marks (36 notches = 10° apart)
            val tickCount = 36
            val tickOuterR = outerR - (6f * scale).dp.toPx()
            for (i in 0 until tickCount) {
                val angleDeg = i * (360f / tickCount) + renderAngleDeg - 90f
                val rad = angleDeg * (PI / 180.0)
                val isMajor = i % 3 == 0
                val tickLen = if (isMajor) (11f * scale).dp.toPx() else (6.5f * scale).dp.toPx()
                val startR = tickOuterR - tickLen

                val start = Offset(
                    center.x + (startR * cos(rad)).toFloat(),
                    center.y + (startR * sin(rad)).toFloat()
                )
                val end = Offset(
                    center.x + (tickOuterR * cos(rad)).toFloat(),
                    center.y + (tickOuterR * sin(rad)).toFloat()
                )

                drawLine(
                    color = if (isMajor) MutedSand.copy(alpha = 0.65f) else SubtleBorder,
                    start = start,
                    end = end,
                    strokeWidth = if (isMajor) (2.1f * scale).dp.toPx() else (1.3f * scale).dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 3. Activity dots along the ring for nearby days that have recorded usage (-6..+6 days)
            val today = LocalDate.now()
            val dotR = innerR + (5.5f * scale).dp.toPx()
            for (offset in -6..6) {
                val candidateDaysAgo = daysAgo + offset
                if (candidateDaysAgo !in 0..maxDaysAgo) continue
                val iso = today.minusDays(candidateDaysAgo.toLong()).toString()
                val hasData = (history[iso]?.totalMs ?: 0L) > 0L
                if (!hasData) continue

                val angleDeg = -90f - (offset * 18f)
                val rad = angleDeg * (PI / 180.0)
                val pos = Offset(
                    center.x + (dotR * cos(rad)).toFloat(),
                    center.y + (dotR * sin(rad)).toFloat()
                )
                drawCircle(
                    color = if (offset == 0) CoralActive else PeachAccent.copy(alpha = 0.65f),
                    radius = if (offset == 0) (3.4f * scale).dp.toPx() else (2.1f * scale).dp.toPx(),
                    center = pos
                )
            }

            // 4. Tactile rotating grip dimple on the bezel
            val knobRad = (renderAngleDeg - 90f) * (PI / 180.0)
            val knobR = outerR - ringStroke / 2f
            val knobPos = Offset(
                center.x + (knobR * cos(knobRad)).toFloat(),
                center.y + (knobR * sin(knobRad)).toFloat()
            )
            drawCircle(
                color = PeachAccent.copy(alpha = 0.25f),
                radius = (8.5f * scale).dp.toPx(),
                center = knobPos
            )
            drawCircle(
                color = PeachAccent,
                radius = (3.8f * scale).dp.toPx(),
                center = knobPos
            )

            // 5. Fixed 12-o'clock reference pointer marker
            val markerW = (4f * scale).dp.toPx()
            val markerH = (13f * scale).dp.toPx()
            drawRoundRect(
                color = CoralActive,
                topLeft = Offset(center.x - markerW / 2f, (1f * scale).dp.toPx()),
                size = Size(markerW, markerH),
                cornerRadius = CornerRadius(markerW / 2f, markerW / 2f)
            )

            // 6. Recessed inner display face
            drawCircle(color = WarmBlack, radius = innerR, center = center)
            drawCircle(
                color = if (isSpinning) PeachAccent.copy(alpha = 0.55f) else SubtleBorder,
                radius = innerR,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )
        }

        // Center readout inside the dial (scaled smoothly to stay well inside the inner ring)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = (dialDp * 0.16f))
        ) {
            Text(
                text = dateTitle,
                color = WarmCream,
                fontSize = (14.5f * scale).coerceIn(11f, 15f).sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.uiFamily,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = daySubtitle,
                color = MutedSand,
                fontSize = (11.5f * scale).coerceIn(9.5f, 12f).sp,
                fontFamily = GuardFont.uiFamily,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.height((3f * scale).dp))
            Text(
                text = formatMsAsClock(totalMs),
                color = if (totalMs > 0L) PeachAccent else MutedSand.copy(alpha = 0.6f),
                fontSize = (32f * scale).coerceIn(22f, 34f).sp,
                fontWeight = FontWeight.Bold,
                fontFamily = GuardFont.numberFamily,
                letterSpacing = 0.5.sp,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.height((2f * scale).dp))
            Text(
                text = if (totalMs > 0L) {
                    if (shortFormMs > 0L) "Short-form ${formatReadableUsed(shortFormMs)}"
                    else "${formatReadableUsed(totalMs)} total"
                } else {
                    "No usage logged"
                },
                color = MutedSand,
                fontSize = (11f * scale).coerceIn(9.5f, 11.5f).sp,
                fontFamily = GuardFont.uiFamily,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun BottomPillNav(selectedTab: Int, onSelectTab: (Int) -> Unit) {
    val tabs = listOf("Status", "History", "Timers", "Shield")

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(26.dp),
        border = BorderStroke(1.dp, SubtleBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, label ->
                val selected = selectedTab == index
                val pillBg by animateColorAsState(
                    targetValue = if (selected) PeachAccent else Color.Transparent,
                    label = "pillBg"
                )
                val contentColor = if (selected) WarmBlack else MutedSand

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(21.dp))
                        .background(pillBg)
                        .clickable { onSelectTab(index) }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    NavTabIcon(
                        tabIndex = index,
                        tint = contentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = label,
                        color = contentColor,
                        fontSize = 10.sp,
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
        isUnlocking -> "Enter Friend PIN"
        firstPin == null -> "Set 4-Digit PIN"
        else -> "Confirm PIN"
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
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GuardFont.uiFamily
                )

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    for (i in 0 until 4) {
                        Box(
                            modifier = Modifier
                                .size(15.dp)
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
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = GuardFont.uiFamily
                    )
                }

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
                                                                    errorMsg = "Wrong PIN"
                                                                    entered = ""
                                                                }
                                                            } else if (firstPin == null) {
                                                                firstPin = entered
                                                                entered = ""
                                                            } else if (firstPin == entered) {
                                                                onPinSet(entered)
                                                            } else {
                                                                GuardHaptics.reject(view)
                                                                errorMsg = "PINs didn't match"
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
                                            fontSize = if (key == "CLR") 12.sp else 20.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = GuardFont.uiFamily
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                TextButton(onClick = onDismiss) {
                    Text(
                        text = "Cancel",
                        color = MutedSand,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = GuardFont.uiFamily
                    )
                }
            }
        }
    }
}

@Composable
fun ConfirmResetDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Reset today's usage?",
                    color = WarmCream,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = GuardFont.uiFamily
                )
                Text(
                    text = "This clears today's tracked usage across Instagram, YouTube, Reddit, and X. Past history and limits stay saved.",
                    color = MutedSand,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    fontFamily = GuardFont.uiFamily
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clickable { onDismiss() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Cancel",
                                color = MutedSand,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = GuardFont.uiFamily
                            )
                        }
                    }
                    Surface(
                        color = CoralActive,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clickable { onConfirm() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Reset",
                                color = WarmBlack,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = GuardFont.uiFamily
                            )
                        }
                    }
                }
            }
        }
    }
}

// --- CLEAN REAL-LIFE TIME FORMATTERS ---

fun formatMinutesAsClock(totalMinutes: Int): String {
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return "%02d:%02d".format(hours, mins)
}

fun formatMsAsClock(ms: Long): String {
    val totalMinutes = (ms / 60_000L).toInt()
    return formatMinutesAsClock(totalMinutes)
}

fun formatReadableUsed(ms: Long): String {
    val totalSec = ms / 1000L
    if (totalSec <= 0L) return "0m"
    if (totalSec < 60L) return "${totalSec}s"
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    return when {
        hours > 0L && mins > 0L -> "${hours}h ${mins}m"
        hours > 0L -> "${hours}h"
        else -> "${mins}m"
    }
}

fun formatReadableLimit(ms: Long): String {
    val totalMins = (ms / 60_000L).toInt().coerceAtLeast(1)
    val hours = totalMins / 60
    val mins = totalMins % 60
    return when {
        hours > 0 && mins > 0 -> "${hours}h ${mins}m"
        hours > 0 -> "${hours}h"
        else -> "${mins}m"
    }
}