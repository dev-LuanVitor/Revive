package com.otimizador.lite

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Mini gráfico de linha para o monitor ao vivo. Valores de 0 a 1. */
class SparkView(context: Context) : View(context) {
    var lineColor = 0
    var fillColor = 0
    private var values: List<Float> = emptyList()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        line.style = Paint.Style.STROKE
        line.strokeCap = Paint.Cap.ROUND
        line.strokeJoin = Paint.Join.ROUND
        fill.style = Paint.Style.FILL
    }

    fun setValues(v: List<Float>) {
        values = v
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (values.size < 2) return
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat() - 4f * d
        line.strokeWidth = 2f * d
        line.color = lineColor
        fill.color = fillColor
        val step = w / (values.size - 1)
        path.reset()
        for (i in values.indices) {
            val x = i * step
            val y = 2f * d + h * (1f - values[i].coerceIn(0f, 1f))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val fillPath = Path(path)
        fillPath.lineTo(w, height.toFloat())
        fillPath.lineTo(0f, height.toFloat())
        fillPath.close()
        canvas.drawPath(fillPath, fill)
        canvas.drawPath(path, line)
    }
}
