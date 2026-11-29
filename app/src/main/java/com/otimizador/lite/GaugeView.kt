package com.otimizador.lite

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Medidor circular (arco de 270°) desenhado direto no Canvas: sem imagens, sem bibliotecas. */
class GaugeView(context: Context) : View(context) {

    var trackColor = 0
    var arcColor = 0
    var textColor = 0
    var subColor = 0
    var caption = ""

    private var shown = 0f
    private val rect = RectF()
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val num = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        track.style = Paint.Style.STROKE
        track.strokeCap = Paint.Cap.ROUND
        arc.style = Paint.Style.STROKE
        arc.strokeCap = Paint.Cap.ROUND
        num.textAlign = Paint.Align.CENTER
        num.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        sub.textAlign = Paint.Align.CENTER
    }

    fun setScore(target: Float, animate: Boolean) {
        if (!animate) {
            shown = target
            invalidate()
            return
        }
        val a = ValueAnimator.ofFloat(0f, target)
        a.duration = 800
        a.addUpdateListener {
            shown = it.animatedValue as Float
            invalidate()
        }
        a.start()
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val size = minOf(width, height).toFloat()
        val stroke = size * 0.095f
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        track.color = trackColor
        arc.color = arcColor

        val pad = stroke / 2f + 2f * d
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        rect.set(left + pad, top + pad, left + size - pad, top + size - pad)

        canvas.drawArc(rect, 135f, 270f, false, track)
        if (shown > 0f) canvas.drawArc(rect, 135f, 270f * shown / 100f, false, arc)

        num.textSize = size * 0.30f
        num.color = textColor
        sub.textSize = size * 0.095f
        sub.color = subColor
        val cy = height / 2f
        canvas.drawText(shown.toInt().toString(), width / 2f, cy + size * 0.07f, num)
        canvas.drawText(caption, width / 2f, cy + size * 0.23f, sub)
    }
}
