package com.yy.guard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object GuardOverlayManager {

    private var overlayView: View? = null
    var currentPkg: String? = null
        private set

    private var rowShieldView: View? = null
    private var rowShieldParams: WindowManager.LayoutParams? = null

    val isShowing: Boolean get() = overlayView != null
    val isRowShieldShowing: Boolean get() = rowShieldView != null
    val isAnyShowing: Boolean get() = overlayView != null || rowShieldView != null

    private fun dp(context: Context, value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).toInt()

    @SuppressLint("ClickableViewAccessibility")
    fun show(
        context: Context,
        pkg: String,
        title: String,
        subtitle: String,
        buttonLabel: String = "LEAVE APP",
        onLeaveClicked: () -> Unit
    ) {
        if (!Settings.canDrawOverlays(context)) return
        if (overlayView != null && currentPkg == pkg) return
        hide(context)

        GuardFont.init(context)
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#FF151210"))
            setPadding(dp(context, 28), dp(context, 28), dp(context, 28), dp(context, 28))
            isClickable = true
            isFocusable = true
            setOnTouchListener { _, _ -> true }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(context, 28), dp(context, 36), dp(context, 28), dp(context, 32))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#241F1C"))
                cornerRadius = dp(context, 26).toFloat()
                setStroke(dp(context, 1), Color.parseColor("#3E3530"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Silkscreen kept strictly for the focal 00:00 clock readout
        val clockText = TextView(context).apply {
            text = "00:00"
            setTextColor(Color.parseColor("#F59B6E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 58f)
            typeface = GuardFont.numberTypeface
            gravity = Gravity.CENTER
        }

        val titleText = TextView(context).apply {
            text = title.uppercase()
            setTextColor(Color.parseColor("#F7EFEA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = GuardFont.uiBoldTypeface
            letterSpacing = 0.04f
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 14), 0, dp(context, 6))
        }

        val subtitleText = TextView(context).apply {
            text = subtitle
            setTextColor(Color.parseColor("#9E928A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = GuardFont.uiTypeface
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(context, 28))
        }

        val leaveBtn = Button(context).apply {
            text = buttonLabel
            setTextColor(Color.parseColor("#151210"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = GuardFont.uiBoldTypeface
            letterSpacing = 0.05f
            isAllCaps = true
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F59B6E"))
                cornerRadius = dp(context, 18).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(context, 56)
            )
            setOnClickListener { onLeaveClicked() }
        }

        card.addView(clockText)
        card.addView(titleText)
        card.addView(subtitleText)
        card.addView(leaveBtn)
        root.addView(card)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )

        runCatching {
            wm.addView(root, params)
            overlayView = root
            currentPkg = pkg
        }
    }

    fun hide(context: Context) {
        val view = overlayView ?: return
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        runCatching { wm.removeView(view) }
        overlayView = null
        currentPkg = null
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showRowShield(context: Context, rowRect: Rect) {
        if (!Settings.canDrawOverlays(context)) return
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val screenW = context.resources.displayMetrics.widthPixels

        val padX = dp(context, 12)
        val targetW = (screenW - padX * 2).coerceAtLeast(dp(context, 120))
        val targetH = rowRect.height().coerceIn(dp(context, 52), dp(context, 120))

        val existingView = rowShieldView
        val existingParams = rowShieldParams
        if (existingView != null && existingParams != null) {
            if (existingParams.y != rowRect.top || existingParams.height != targetH) {
                existingParams.x = padX
                existingParams.y = rowRect.top
                existingParams.width = targetW
                existingParams.height = targetH
                runCatching { wm.updateViewLayout(existingView, existingParams) }
            }
            return
        }

        GuardFont.init(context)

        val shieldPill = TextView(context).apply {
            text = "Guard • Locked by Friend PIN"
            setTextColor(Color.parseColor("#E86F3A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = GuardFont.uiBoldTypeface
            letterSpacing = 0.03f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F5151210"))
                cornerRadius = dp(context, 16).toFloat()
                setStroke(dp(context, 1), Color.parseColor("#E86F3A"))
            }
            isClickable = true
            setOnTouchListener { _, _ -> true }
        }

        val params = WindowManager.LayoutParams(
            targetW,
            targetH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = padX
            y = rowRect.top
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        runCatching {
            wm.addView(shieldPill, params)
            rowShieldView = shieldPill
            rowShieldParams = params
        }
    }

    fun hideRowShield(context: Context) {
        val view = rowShieldView ?: return
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        runCatching { wm.removeView(view) }
        rowShieldView = null
        rowShieldParams = null
    }

    fun hideAll(context: Context) {
        hide(context)
        hideRowShield(context)
    }
}