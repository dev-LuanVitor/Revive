package com.otimizador.lite

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.view.View

/** Anel de vitalidade (arco de 270°, pontas redondas e brilho), inspirado na logo do Revive. */
class GaugeView(context: Context) : View(context) {

    var trackColor = 0
    var arcColor = 0
    var arcColor2 = 0
    var textColor = 0
    var subColor = 0
    var caption = ""

    private var shown = 0f
    private val rect = RectF()
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val num = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG)

    private var shader: SweepGradient? = null
    private var shaderW = 0
    private var shaderH = 0
    private var shaderA = 0
    private var shaderB = 0

    init {
        for (p in listOf(track, arc, halo)) {
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
        }
        num.textAlign = Paint.Align.CENTER
        num.typeface = Typeface.create("serif", Typeface.BOLD)
        sub.textAlign = Paint.Align.CENTER
    }

    fun setScore(target: Float, animate: Boolean) {
        if (!animate) {
            shown = target
            invalidate()
            return
        }
        val a = ValueAnimator.ofFloat(0f, target)
        a.duration = 900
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
        val cx = width / 2f
        val cy = height / 2f

        if (shader == null || shaderW != width || shaderH != height || shaderA != arcColor || shaderB != arcColor2) {
            val s = SweepGradient(cx, cy, intArrayOf(arcColor, arcColor2, arcColor2), floatArrayOf(0f, 0.75f, 1f))
            val m = Matrix()
            m.postRotate(135f, cx, cy)
            s.setLocalMatrix(m)
            shader = s
            shaderW = width
            shaderH = height
            shaderA = arcColor
            shaderB = arcColor2
        }

        track.strokeWidth = stroke
        track.color = trackColor
        arc.strokeWidth = stroke
        arc.shader = shader

        val pad = stroke * 0.95f + 2f * d
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        rect.set(left + pad, top + pad, left + size - pad, top + size - pad)

        canvas.drawArc(rect, 135f, 270f, false, track)
        if (shown > 0f) {
            val sweep = 270f * shown / 100f
            halo.strokeWidth = stroke * 1.9f
            halo.color = arcColor
            halo.alpha = 38
            canvas.drawArc(rect, 135f, sweep, false, halo)
            canvas.drawArc(rect, 135f, sweep, false, arc)
        }

        num.textSize = size * 0.31f
        num.color = textColor
        sub.textSize = size * 0.095f
        sub.color = subColor
        canvas.drawText(shown.toInt().toString(), cx, cy + size * 0.07f, num)
        canvas.drawText(caption, cx, cy + size * 0.23f, sub)
    }
}
