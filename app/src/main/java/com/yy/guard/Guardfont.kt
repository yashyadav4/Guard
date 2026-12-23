package com.yy.guard

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.res.ResourcesCompat

/**
 * Auto-loads res/font/silkscreen_bold.ttf for both Jetpack Compose and the Lock Overlay.
 * Safely falls back to Monospace without crashing if the file hasn't been added yet.
 */
object GuardFont {

    var displayFamily: FontFamily = FontFamily.Monospace
        private set

    var displayTypeface: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        private set

    var isCustomLoaded: Boolean = false
        private set

    fun init(context: Context) {
        val resId = context.resources.getIdentifier(
            "silkscreen_bold",
            "font",
            context.packageName
        )
        if (resId != 0) {
            runCatching {
                displayFamily = FontFamily(Font(resId))
                displayTypeface = ResourcesCompat.getFont(context, resId)
                    ?: Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                isCustomLoaded = true
            }
        }
    }
}