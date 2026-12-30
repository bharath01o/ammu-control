package com.bharath.ammu

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction

class TextEntry(private val service: AccessibilityService) {

    fun typeIntoFocused(text: String): Boolean {
        val node = findEditableTarget() ?: return false
        if (node.isPassword) return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun pressEnterOrSend(): Boolean {
        val node = findEditableTarget() ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            node.refresh()
            val enter = AccessibilityAction.ACTION_IME_ENTER
            if (node.actionList.any { it.id == enter.id }) {
                return node.performAction(enter.id)
            }
        }
        return false
    }

    private fun findEditableTarget(): AccessibilityNodeInfo? {
        val focused = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) return focused
        val root = service.rootInActiveWindow ?: return null
        return findFirstEditable(root, intArrayOf(400))
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo, budget: IntArray): AccessibilityNodeInfo? {
        if (budget[0]-- <= 0) return null
        if (node.isVisibleToUser && node.isEditable && !node.isPassword) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findFirstEditable(child, budget)?.let { return it }
        }
        return null
    }
}
