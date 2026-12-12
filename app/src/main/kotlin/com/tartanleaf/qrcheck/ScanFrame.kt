package com.tartanleaf.qrcheck

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.min

class ScanFrame(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = resources.displayMetrics.density * 3
        strokeCap = Paint.Cap.ROUND
    }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height) * 0.57f
        val left = (width - size) / 2
        val top = (height - size) / 2
        val right = left + size
        val bottom = top + size
        val corner = size * 0.13f
        canvas.drawLine(left, top, left + corner, top, paint)
        canvas.drawLine(left, top, left, top + corner, paint)
        canvas.drawLine(right, top, right - corner, top, paint)
        canvas.drawLine(right, top, right, top + corner, paint)
        canvas.drawLine(left, bottom, left + corner, bottom, paint)
        canvas.drawLine(left, bottom, left, bottom - corner, paint)
        canvas.drawLine(right, bottom, right - corner, bottom, paint)
        canvas.drawLine(right, bottom, right, bottom - corner, paint)
    }
}
