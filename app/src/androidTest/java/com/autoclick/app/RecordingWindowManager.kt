package com.autoclick.app

import android.content.Context
import android.graphics.Rect
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowMetrics

class RecordingWindowManager(private val context: Context) : WindowManager {
    var failOnAddCall: Int = -1
    var addCallCount: Int = 0
    val addedViews: MutableList<View> = mutableListOf()
    val updatedViews: MutableList<View> = mutableListOf()
    val removedViews: MutableList<View> = mutableListOf()

    private val neutralDisplay: Display =
        Display(context.resources.displayMetrics.densityDpi, 0, 0, 0, 0)

    override fun addView(view: View, params: ViewGroup.LayoutParams) {
        addCallCount++
        if (addCallCount == failOnAddCall) {
            throw IllegalStateException("synthetic add failure")
        }
        addedViews.add(view)
    }

    override fun updateViewLayout(view: View, params: ViewGroup.LayoutParams) {
        updatedViews.add(view)
    }

    override fun removeView(view: View) {
        removedViews.add(view)
        addedViews.remove(view)
    }

    override fun removeViewImmediate(view: View) {
        removedViews.add(view)
        addedViews.remove(view)
    }

    override val defaultDisplay: Display
        get() = neutralDisplay

    override fun getDefaultDisplay(): Display = neutralDisplay

    override fun requestAppKeyboardShortcuts(
        receiver: WindowManager.KeyboardShortcutsReceiver?,
        deviceId: Int,
    ) = Unit

    override fun getCurrentWindowMetrics() = WindowMetrics(Rect())

    override fun getMaximumWindowMetrics() = WindowMetrics(Rect())
}
