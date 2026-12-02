package com.example.cool_ar.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/** Thin screen-space outline; the render thread supplies projected native bounds. */
internal class SelectionOutline(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    @Volatile private var bounds: RectF? = null

    fun show(next: RectF?) {
        if (bounds == next) return
        bounds = next
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val rect = bounds ?: return
        val radius = 6 * density
        paint.color = Color.BLACK
        paint.strokeWidth = 4 * density
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.color = Color.rgb(118, 255, 209)
        paint.strokeWidth = 2 * density
        canvas.drawRoundRect(rect, radius, radius, paint)
    }
}
