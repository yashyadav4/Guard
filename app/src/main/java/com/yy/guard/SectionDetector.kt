package com.yy.guard

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

object SectionDetector {

    const val INSTAGRAM = "com.instagram.android"
    const val YOUTUBE = "com.google.android.youtube"
    const val REDDIT = "com.reddit.frontpage"
    const val TWITTER = "com.twitter.android"

    val TRACKED_APPS = setOf(INSTAGRAM, YOUTUBE, REDDIT, TWITTER)

    val IGNORED_OVERLAY_PREFIXES = listOf(
        "com.android.systemui",
        "com.samsung.android.honeyboard",
        "com.google.android.inputmethod",
        "com.samsung.android.app.smartcapture"
    )

    fun isInShortFormSection(
        pkg: String,
        root: AccessibilityNodeInfo,
        windowBounds: Rect
    ): Boolean {
        if (windowBounds.width() < 150 || windowBounds.height() < 150) return false

        val targetViewIds = when (pkg) {
            INSTAGRAM -> listOf(
                "$INSTAGRAM:id/clips_viewer_view_pager",
                "$INSTAGRAM:id/clips_media_component"
            )
            YOUTUBE -> listOf(
                "$YOUTUBE:id/reel_player_page_container",
                "$YOUTUBE:id/reel_recycler"
            )
            // Reddit & X (Twitter) track full-app usage cleanly
            else -> return false
        }

        for (fullId in targetViewIds) {
            val matches = root.findAccessibilityNodeInfosByViewId(fullId)
            for (node in matches) {
                if (isVisibleInsideWindow(node, windowBounds)) {
                    return true
                }
            }
        }
        return false
    }

    private fun isVisibleInsideWindow(
        node: AccessibilityNodeInfo,
        windowBounds: Rect
    ): Boolean {
        if (!node.isVisibleToUser) return false
        val rect = Rect()
        node.getBoundsInScreen(rect)

        return rect.width() > windowBounds.width() / 3 &&
                rect.height() > windowBounds.height() / 3 &&
                rect.centerX() in windowBounds.left..windowBounds.right &&
                rect.centerY() in windowBounds.top..windowBounds.bottom
    }
}