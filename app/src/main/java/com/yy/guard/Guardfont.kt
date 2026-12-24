package com.yy.guard

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.res.ResourcesCompat

/**
 * Typography split:
 * - uiFamily / uiTypeface: Clean Sans-Serif for labels, tabs, buttons, and body text.
 *   (Optional: drop res/font/ui_regular.ttf to override the system Sans-Serif automatically.)
 * - numberFamily / numberTypeface: Retro Silkscreen strictly for big focal clock/timer numbers.
 */
object GuardFont {

    var uiFamily: FontFamily = FontFamily.SansSerif
        private set

    var uiTypeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        private set

    var uiBoldTypeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        private set

    var numberFamily: FontFamily = FontFamily.Monospace
        private set

    var numberTypeface: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        private set

    var isCustomNumberFontLoaded: Boolean = false
        private set

    fun init(context: Context) {
        // Optional custom UI font (falls back cleanly to crisp system Sans-Serif)
        val uiResId = context.resources.getIdentifier(
            "ui_regular",
            "font",
            context.packageName
        )
        if (uiResId != 0) {
            runCatching {
                uiFamily = FontFamily(Font(uiResId))
                val loaded = ResourcesCompat.getFont(context, uiResId)
                if (loaded != null) {
                    uiTypeface = loaded
                    uiBoldTypeface = Typeface.create(loaded, Typeface.BOLD)
                }
            }
        }

        // Retro Silkscreen font reserved strictly for important clock/timer numbers
        val numResId = context.resources.getIdentifier(
            "silkscreen_bold",
            "font",
            context.packageName
        )
        if (numResId != 0) {
            runCatching {
                numberFamily = FontFamily(Font(numResId))
                numberTypeface = ResourcesCompat.getFont(context, numResId)
                    ?: Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                isCustomNumberFontLoaded = true
            }
        }
    }
}