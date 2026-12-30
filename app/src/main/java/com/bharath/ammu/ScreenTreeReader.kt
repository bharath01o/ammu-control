package com.bharath.ammu

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale

data class ScreenNodeItem(
    val text: String,
    val bounds: Rect,
    val clickable: Boolean,
    val editable: Boolean,
    val node: AccessibilityNodeInfo
)

class ScreenTreeReader(private val service: AccessibilityService) {

    companion object {
        private const val MAX_NODES = 2500
    }

    fun readVisibleItems(): List<ScreenNodeItem> {
        val out = mutableListOf<ScreenNodeItem>()
        val covering = mutableListOf<Rect>()

        val sortedWindows = service.windows.sortedByDescending { it.layer }
        if (sortedWindows.isEmpty()) {
            service.rootInActiveWindow?.let { root ->
                val bounds = Rect().also(root::getBoundsInScreen)
                collect(root, bounds, emptyList(), out, intArrayOf(MAX_NODES))
            }
            return out
        }

        for (window in sortedWindows) {
            when (window.type) {
                AccessibilityWindowInfo.TYPE_INPUT_METHOD -> {
                    covering += Rect().also(window::getBoundsInScreen)
                    continue
                }
                AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> continue
            }
            val winBounds = Rect().also(window::getBoundsInScreen)
            val root = window.root ?: continue
            collect(root, winBounds, covering.toList(), out, intArrayOf(MAX_NODES))
            covering += winBounds
        }
        return out
    }

    fun buildReadableSummary(maxChars: Int = 360): String {
        val seen = linkedSetOf<String>()
        for (item in readVisibleItems()) {
            val cleaned = item.text.replace("\n", " ").trim()
            if (cleaned.length >= 2 && cleaned != "[password]") {
                seen.add(cleaned)
            }
            if (seen.size >= 18) break
        }
        if (seen.isEmpty()) return "No readable text found on screen."
        val joined = seen.joinToString(". ")
        return if (joined.length > maxChars) joined.take(maxChars) + "..." else joined
    }

    fun findBestClickable(query: String): ScreenNodeItem? {
        val needle = query.lowercase(Locale.getDefault()).trim()
        if (needle.isEmpty()) return null
        val items = readVisibleItems()

        val exact = items.firstOrNull {
            it.text.lowercase(Locale.getDefault()).trim() == needle
        }
        if (exact != null) return exact

        val starts = items.firstOrNull {
            it.clickable && it.text.lowercase(Locale.getDefault()).startsWith(needle)
        }
        if (starts != null) return starts

        return items.firstOrNull {
            it.text.lowercase(Locale.getDefault()).contains(needle)
        }
    }

    fun clickNode(item: ScreenNodeItem): Boolean {
        var current: AccessibilityNodeInfo? = item.node
        var depth = 0
        while (current != null && depth < 5) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
            depth++
        }
        return false
    }

    private fun collect(
        node: AccessibilityNodeInfo,
        windowBounds: Rect,
        above: List<Rect>,
        out: MutableList<ScreenNodeItem>,
        budget: IntArray
    ) {
        if (budget[0]-- <= 0) return
        if (node.isVisibleToUser && !node.isPassword) {
            val text = extractLabel(node)
            if (text.isNotBlank()) {
                val box = Rect().also(node::getBoundsInScreen)
                if (box.intersect(windowBounds) && above.none { it.contains(box.centerX(), box.centerY()) }) {
                    out += ScreenNodeItem(
                        text = text,
                        bounds = box,
                        clickable = node.isClickable || node.parent?.isClickable == true,
                        editable = node.isEditable,
                        node = node
                    )
                }
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collect(child, windowBounds, above, out, budget)
        }
    }

    private fun extractLabel(node: AccessibilityNodeInfo): String {
        val own = node.text?.toString()?.takeIf { !node.isShowingHintText }.orEmpty()
        if (own.isNotBlank()) return own
        val desc = node.contentDescription?.toString().orEmpty()
        if (desc.isNotBlank()) return desc
        if (node.isEditable) {
            val hint = node.hintText?.toString().orEmpty()
            if (hint.isNotBlank()) return hint
        }
        return ""
    }
}
