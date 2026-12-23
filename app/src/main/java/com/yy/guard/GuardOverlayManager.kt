package com.yy.guard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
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

    val isShowing: Boolean get() = overlayView != null

    @SuppressLint("ClickableViewAccessibility")
    fun show(
        context: Context,
        pkg: String,
        title: String,
        subtitle: String,
        onLeaveClicked: () -> Unit
    ) {
        if (!Settings.canDrawOverlays(context)) return
        if (overlayView != null && currentPkg == pkg) return
        hide(context)

        GuardFont.init(context)
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        fun dp(value: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#FF151210"))
            setPadding(dp(28), dp(28), dp(28), dp(28))
            isClickable = true
            isFocusable = true
            setOnTouchListener { _, _ -> true }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(36), dp(28), dp(32))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#241F1C"))
                cornerRadius = dp(26).toFloat()
                setStroke(dp(1), Color.parseColor("#3E3530"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val clockText = TextView(context).apply {
            text = "00:00"
            setTextColor(Color.parseColor("#F59B6E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 58f)
            typeface = GuardFont.displayTypeface
            gravity = Gravity.CENTER
        }

        val titleText = TextView(context).apply {
            text = title.uppercase()
            setTextColor(Color.parseColor("#F7EFEA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = GuardFont.displayTypeface
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(6))
        }

        val subtitleText = TextView(context).apply {
            text = subtitle
            setTextColor(Color.parseColor("#9E928A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(28))
        }

        val leaveBtn = Button(context).apply {
            text = "LEAVE APP"
            setTextColor(Color.parseColor("#151210"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = GuardFont.displayTypeface
            isAllCaps = true
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F59B6E"))
                cornerRadius = dp(18).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(56)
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
}