package com.otimizador.lite

import android.graphics.Color

/** Paleta do Revive: verde-musgo escuro, menta e dourado quente. */
internal class Pal {
    val bg = Color.parseColor("#111713")
    val card = Color.parseColor("#242C27")
    val brand = Color.parseColor("#8BE4A5")
    val gold = Color.parseColor("#E8C779")
    val coral = Color.parseColor("#E39A8C") // só para "protegido" e erros
    val onBrand = Color.parseColor("#111713")
    val text = Color.parseColor("#E9F1EB")
    val sub = Color.parseColor("#A3B2A8")
    val ripple = Color.parseColor("#338BE4A5")

    val tonal = mix(card, brand, 0.12f)
    val track = mix(card, Color.BLACK, 0.30f)
    val stroke = mix(card, brand, 0.16f)

    fun mix(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) * (1f - t) + Color.red(b) * t).toInt()
        val g = (Color.green(a) * (1f - t) + Color.green(b) * t).toInt()
        val bl = (Color.blue(a) * (1f - t) + Color.blue(b) * t).toInt()
        return Color.rgb(r, g, bl)
    }
}
