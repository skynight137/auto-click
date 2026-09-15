package com.autoclick.app

import android.content.Context
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager

class RecordingWindowManager(private val context: Context) : WindowManager {
    var failOnAddCall: Int = -1
    var addCallCount: Int = 0
    val addedViews: MutableList<View> = mutableListOf()
    val updatedViews: MutableList<View> = mutableListOf()
    val removedViews: MutableList<View> = mutableListOf()

    private val neutralDisplay: Display? = context.display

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

    override fun getDefaultDisplay(): Display = neutralDisplay!!
}
