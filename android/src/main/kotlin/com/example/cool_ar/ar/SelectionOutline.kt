package com.example.cool_ar.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Draws the projected bounds and floor ring supplied by the render thread. */
internal class SelectionOutline(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val outerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.BLACK
        strokeWidth = 4 * density
    }
    private val innerStroke = Paint(outerStroke).apply {
        color = Color.rgb(118, 255, 209)
        strokeWidth = 2 * density
    }
    private val ringPath = Path()
    @Volatile private var selection: ProjectedSelection? = null

    fun show(next: ProjectedSelection?) {
        val previous = selection
        if (previous?.outline == next?.outline &&
            previous?.groundRing.contentEquals(next?.groundRing)) return
        selection = next
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val current = selection ?: return
        current.groundRing?.let { ring ->
            ringPath.rewind()
            ringPath.moveTo(ring[0], ring[1])
            for (index in 2 until ring.size step 2) ringPath.lineTo(ring[index], ring[index + 1])
            ringPath.close()
            canvas.drawPath(ringPath, outerStroke)
            canvas.drawPath(ringPath, innerStroke)
        }
        current.outline?.let { rect ->
            val radius = 6 * density
            canvas.drawRoundRect(rect, radius, radius, outerStroke)
            canvas.drawRoundRect(rect, radius, radius, innerStroke)
        }
    }
}
