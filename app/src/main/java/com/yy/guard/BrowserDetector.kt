package com.yy.guard

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

object BrowserDetector {

    data class WebMatch(
        val mappedPkg: String,
        val isSection: Boolean
    )

    sealed class UrlInspectResult {
        data object NoUrlBarVisible : UrlInspectResult()
        data object SafeUrl : UrlInspectResult()
        data class BlockedMatch(val match: WebMatch) : UrlInspectResult()
    }

    // Exact 1-to-1 URL bar IDs for major browsers (1 fast native call, ZERO tree walking!)
    private val exactBrowserUrlIds = mapOf(
        "com.android.chrome" to "url_bar",
        "com.chrome.beta" to "url_bar",
        "com.chrome.dev" to "url_bar",
        "com.chrome.canary" to "url_bar",
        "com.brave.browser" to "url_bar",
        "com.microsoft.emmx" to "url_bar",
        "com.vivaldi.browser" to "url_bar",
        "com.kiwibrowser.browser" to "url_bar",
        "com.opera.gx" to "url_bar",
        "com.sec.android.app.sbrowser" to "location_bar_edit_text",
        "com.sec.android.app.sbrowser.beta" to "location_bar_edit_text",
        "org.mozilla.firefox" to "mozac_browser_toolbar_url_view",
        "org.mozilla.firefox_beta" to "mozac_browser_toolbar_url_view",
        "org.mozilla.fenix" to "mozac_browser_toolbar_url_view",
        "org.mozilla.focus" to "mozac_browser_toolbar_url_view",
        "com.opera.browser" to "url_field",
        "com.opera.mini.native" to "url_field",
        "com.duckduckgo.mobile.android" to "omnibarTextInput",
        "mark.via.gp" to "url"
    )

    // Generic fallback suffixes only for unknown/niche browsers
    private val genericUrlIds = listOf("url_bar", "location_bar_edit_text", "url_field", "url", "address_bar")

    private var cachedBrowsers: Set<String> = emptySet()
    private var lastCacheRefreshMs: Long = 0L

    fun getInstalledBrowsers(context: Context, forceRefresh: Boolean = false): Set<String> {
        val now = SystemClock.elapsedRealtime()
        if (!forceRefresh && cachedBrowsers.isNotEmpty() && now - lastCacheRefreshMs < 60_000L) {
            return cachedBrowsers
        }

        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val pm = context.packageManager
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }

        val found = resolved
            .mapNotNull { it.activityInfo?.packageName }
            .filter { it != context.packageName && it !in SectionDetector.TRACKED_APPS }
            .toSet()

        cachedBrowsers = found
        lastCacheRefreshMs = now
        return found
    }

    fun inspectBrowserWindow(browserPkg: String, root: AccessibilityNodeInfo): UrlInspectResult {
        // Fast path for known browsers: 1 single native lookup, NEVER runs expensive BFS fallback!
        val knownId = exactBrowserUrlIds[browserPkg]
        if (knownId != null) {
            val text = findVisibleTextById(root, "$browserPkg:id/$knownId")
                ?: return UrlInspectResult.NoUrlBarVisible
            val match = parseTargetFromUrl(text)
            return if (match != null) UrlInspectResult.BlockedMatch(match) else UrlInspectResult.SafeUrl
        }

        // Unknown / newly installed niche browser: try common IDs, then bounded fallback walk
        for (suffix in genericUrlIds) {
            val text = findVisibleTextById(root, "$browserPkg:id/$suffix")
            if (text != null) {
                val match = parseTargetFromUrl(text)
                return if (match != null) UrlInspectResult.BlockedMatch(match) else UrlInspectResult.SafeUrl
            }
        }

        val fallbackText = findFallbackUrlText(root) ?: return UrlInspectResult.NoUrlBarVisible
        val match = parseTargetFromUrl(fallbackText)
        return if (match != null) UrlInspectResult.BlockedMatch(match) else UrlInspectResult.SafeUrl
    }

    private fun findVisibleTextById(root: AccessibilityNodeInfo, fullId: String): String? {
        val nodes = root.findAccessibilityNodeInfosByViewId(fullId) ?: return null
        for (node in nodes) {
            if (!node.isVisibleToUser) continue
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrEmpty()) return text
        }
        return null
    }

    private fun findFallbackUrlText(root: AccessibilityNodeInfo): String? {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0

        while (queue.isNotEmpty() && visited < 70) {
            val (node, depth) = queue.removeFirst()
            visited++
            if (depth > 10) continue

            val cls = node.className?.toString() ?: ""
            val resId = node.viewIdResourceName?.lowercase() ?: ""
            val text = node.text?.toString()?.trim()

            val looksLikeUrlBar = cls.endsWith("EditText") ||
                    resId.contains("url") ||
                    resId.contains("address") ||
                    resId.contains("omnibar")

            if (looksLikeUrlBar && node.isVisibleToUser && !text.isNullOrEmpty()) {
                return text
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it to depth + 1) }
            }
        }
        return null
    }

    fun parseTargetFromUrl(rawInput: String): WebMatch? {
        val cleaned = rawInput.trim().lowercase()
        if (cleaned.isEmpty() || cleaned.contains(" ") || !cleaned.contains(".")) return null

        val withoutScheme = cleaned
            .removePrefix("https://")
            .removePrefix("http://")

        val hostEndIdx = withoutScheme.indexOfAny(charArrayOf('/', '?', '#'))
        val rawHost = if (hostEndIdx == -1) withoutScheme else withoutScheme.substring(0, hostEndIdx)
        val path = if (hostEndIdx == -1) "" else withoutScheme.substring(hostEndIdx)

        val host = rawHost
            .substringBefore(":")
            .removePrefix("www.")
            .removePrefix("m.")
            .removePrefix("mobile.")
            .removePrefix("old.")
            .removePrefix("new.")
            .removePrefix("sh.")

        return when {
            host == "instagram.com" || host.endsWith(".instagram.com") -> {
                val isReels = path.startsWith("/reels") || path.startsWith("/reel/") || path == "/reel"
                WebMatch(mappedPkg = SectionDetector.INSTAGRAM, isSection = isReels)
            }
            host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" -> {
                val isShorts = path.startsWith("/shorts")
                WebMatch(mappedPkg = SectionDetector.YOUTUBE, isSection = isShorts)
            }
            host == "reddit.com" || host.endsWith(".reddit.com") || host == "redd.it" -> {
                WebMatch(mappedPkg = SectionDetector.REDDIT, isSection = false)
            }
            host == "x.com" || host.endsWith(".x.com") ||
                    host == "twitter.com" || host.endsWith(".twitter.com") -> {
                WebMatch(mappedPkg = SectionDetector.TWITTER, isSection = false)
            }
            else -> null
        }
    }
}