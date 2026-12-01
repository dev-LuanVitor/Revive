package com.otimizador.lite

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Base de todas as telas do Revive: paleta, componentes visuais e utilidades. */
open class BaseActivity : Activity() {

    protected val pal = Pal()
    protected lateinit var scroll: ScrollView
    protected lateinit var root: LinearLayout
    protected val matchParent = ViewGroup.LayoutParams.MATCH_PARENT
    protected val wrapContent = ViewGroup.LayoutParams.WRAP_CONTENT
    protected val log by lazy { ChangeLog(this) }
    protected val ops by lazy { Ops(this, log) }

    protected var animateNow = false
    protected var animIdx = 0
    protected var cardIdx = 0
    protected var tileFlip = false

    protected fun setupScreen() {
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(18), dp(20), dp(18), dp(36))
        scroll = ScrollView(this)
        scroll.setBackgroundColor(pal.bg)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(root)
        setContentView(scroll)
        styleBars()
    }

    @Suppress("DEPRECATION")
    protected fun styleBars() {
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bg
        if (Build.VERSION.SDK_INT >= 23) {
            var f = window.decorView.systemUiVisibility
            f = f and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            if (Build.VERSION.SDK_INT >= 26) f = f and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            window.decorView.systemUiVisibility = f
        }
    }

    protected fun topBar(title: String, subtitle: String) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val back = tv("‹", 32f, pal.brand, true)
        back.setPadding(dp(4), 0, dp(16), dp(4))
        back.isClickable = true
        back.setOnClickListener { finish() }
        row.addView(back)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(tv(title, 28f, pal.brand, bold = true, serif = true))
        col.addView(tv(subtitle, 13.5f, pal.sub))
        row.addView(col, LinearLayout.LayoutParams(0, wrapContent, 1f))
        root.addView(row)
    }

    protected fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    protected fun confirm(title: String, msg: String, okLabel: String, onOk: () -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton(okLabel) { _, _ -> onOk() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    protected fun fmt(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

    protected fun fmtDate(ms: Long): String = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(ms))

    protected fun loadUsage(): Map<String, Long>? {
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 7L * 24 * 3600 * 1000, now)
            val m = HashMap<String, Long>()
            if (stats != null) {
                for (s in stats) m[s.packageName] = (m[s.packageName] ?: 0L) + s.totalTimeInForeground
            }
            if (m.isEmpty()) null else m
        } catch (e: Exception) {
            null
        }
    }

    protected fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    protected fun openSettings(action: String, pkg: String? = null, fallback: String = Settings.ACTION_SETTINGS) {
        try {
            val i = Intent(action)
            if (pkg != null) i.data = Uri.parse("package:$pkg")
            startActivity(i)
        } catch (e: Exception) {
            try {
                startActivity(Intent(fallback))
            } catch (e2: Exception) {
            }
        }
    }

    // ============================== Componentes visuais ==============================

    protected fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    protected fun tv(text: String, sp: Float, color: Int, bold: Boolean = false, serif: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(color)
        if (serif) {
            t.typeface = Typeface.create("serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        } else {
            t.typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        }
        t.setLineSpacing(0f, 1.12f)
        t.setPadding(0, dp(2), 0, dp(2))
        return t
    }

    protected fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(radiusDp).toFloat()
        return g
    }

    /** Forma de "folha": cantos opostos grandes e os outros pequenos. */
    protected fun leaf(color: Int, big: Int, small: Int, flip: Boolean, border: Boolean): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        val b = dp(big).toFloat()
        val s = dp(small).toFloat()
        g.cornerRadii = if (flip) {
            floatArrayOf(s, s, b, b, s, s, b, b)
        } else {
            floatArrayOf(b, b, s, s, b, b, s, s)
        }
        if (border) g.setStroke(dp(1), pal.stroke)
        return g
    }

    protected fun ripple(content: Drawable?, mask: Drawable): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(pal.ripple), content, mask)

    protected fun animateIn(v: View) {
        if (!animateNow) return
        v.alpha = 0f
        v.translationY = dp(14).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(300).setStartDelay(animIdx * 70L).start()
        animIdx++
    }

    protected fun card(icon: String? = null, title: String? = null, badge: String? = null, parent: LinearLayout = root): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(18), dp(16), dp(18), dp(18))
        c.background = leaf(pal.card, 30, 12, cardIdx % 2 == 1, true)
        cardIdx++
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(14)
        parent.addView(c, lp)
        if (title != null) c.addView(header(icon ?: "", title, badge))
        animateIn(c)
        return c
    }

    protected fun header(icon: String, title: String, badge: String?): LinearLayout {
        val h = LinearLayout(this)
        h.orientation = LinearLayout.HORIZONTAL
        h.gravity = Gravity.CENTER_VERTICAL
        val ic = tv(icon, 16f, pal.text)
        ic.gravity = Gravity.CENTER
        ic.setPadding(0, 0, 0, 0)
        ic.background = leaf(pal.tonal, 14, 5, false, false)
        h.addView(ic, LinearLayout.LayoutParams(dp(36), dp(36)))
        val t = tv(title, 18f, pal.text, bold = true, serif = true)
        val tlp = LinearLayout.LayoutParams(0, wrapContent, 1f)
        tlp.leftMargin = dp(12)
        h.addView(t, tlp)
        if (badge != null) {
            val b = tv(badge, 11.5f, pal.brand, true)
            b.setPadding(dp(10), dp(4), dp(10), dp(4))
            b.background = rounded(pal.mix(pal.card, pal.brand, 0.18f), 12)
            h.addView(b)
        }
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.bottomMargin = dp(6)
        h.layoutParams = lp
        return h
    }

    protected fun chip(text: String): TextView {
        val t = tv(text, 12.5f, pal.sub)
        t.setPadding(dp(12), dp(7), dp(12), dp(7))
        t.background = rounded(pal.card, 20)
        return t
    }

    protected fun chipLp(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(wrapContent, wrapContent)
        lp.rightMargin = dp(8)
        return lp
    }

    protected fun dot(color: Int): View {
        val v = View(this)
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        v.background = g
        return v
    }

    protected fun counter(n: Int, label: String, color: Int): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        val num = tv("$n", 26f, color, bold = true, serif = true)
        num.gravity = Gravity.CENTER
        box.addView(num)
        val l = tv(label, 11.5f, pal.sub)
        l.gravity = Gravity.CENTER
        box.addView(l)
        return box
    }

    /** Barra de progresso arredondada, sem ProgressBar do sistema. */
    protected fun meter(pct: Int, color: Int, heightDp: Int): LinearLayout {
        val track = LinearLayout(this)
        track.orientation = LinearLayout.HORIZONTAL
        track.background = rounded(pal.track, heightDp)
        track.clipToOutline = true
        track.outlineProvider = ViewOutlineProvider.BACKGROUND
        val p = pct.coerceIn(2, 100)
        val fill = View(this)
        fill.background = rounded(color, heightDp)
        track.addView(fill, LinearLayout.LayoutParams(0, matchParent, p.toFloat()))
        track.addView(View(this), LinearLayout.LayoutParams(0, matchParent, (100 - p).toFloat()))
        return track
    }

    protected fun metricLine(name: String, value: String, valueColor: Int): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(tv(name, 14f, pal.text), LinearLayout.LayoutParams(0, wrapContent, 1f))
        row.addView(tv(value, 14f, valueColor, true))
        return row
    }

    protected fun metric(name: String, value: String, pct: Int, warnAt: Int, badAt: Int): LinearLayout {
        val color = if (pct >= badAt) pal.coral else if (pct >= warnAt) pal.gold else pal.brand
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(metricLine(name, value, pal.sub))
        val lp = LinearLayout.LayoutParams(matchParent, dp(8))
        lp.topMargin = dp(6)
        lp.bottomMargin = dp(10)
        box.addView(meter(pct, color, 8), lp)
        return box
    }

    protected fun pill(text: String, primary: Boolean, onClick: () -> Unit): TextView {
        val t = tv(text, 14.5f, if (primary) pal.onBrand else pal.brand, true)
        t.gravity = Gravity.CENTER
        t.minHeight = dp(48)
        t.setPadding(dp(18), dp(10), dp(18), dp(10))
        val fill = rounded(if (primary) pal.brand else pal.tonal, 24)
        t.background = ripple(fill, rounded(Color.WHITE, 24))
        t.isClickable = true
        t.isFocusable = true
        t.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(12)
        t.layoutParams = lp
        return t
    }

    protected fun smallPill(text: String, color: Int, onClick: () -> Unit): TextView {
        val t = tv(text, 12.5f, color, true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(12), dp(7), dp(12), dp(7))
        t.background = ripple(rounded(pal.mix(pal.card, color, 0.18f), 16), rounded(Color.WHITE, 16))
        t.isClickable = true
        t.isFocusable = true
        t.setOnClickListener { onClick() }
        return t
    }

    protected fun linkButton(text: String, onClick: () -> Unit): TextView {
        val t = tv(text, 14f, pal.brand, true)
        t.setPadding(dp(4), dp(10), dp(4), dp(10))
        t.background = ripple(null, rounded(Color.WHITE, 10))
        t.isClickable = true
        t.isFocusable = true
        t.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(wrapContent, wrapContent)
        lp.topMargin = dp(4)
        t.layoutParams = lp
        return t
    }

    /** Link que mostra/esconde um conteúdo, sem redesenhar a tela. */
    protected fun collapsible(closedLabel: String, openLabel: String, content: View): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        content.visibility = View.GONE
        val link = linkButton(closedLabel) {}
        link.setOnClickListener {
            val show = content.visibility != View.VISIBLE
            content.visibility = if (show) View.VISIBLE else View.GONE
            link.text = if (show) openLabel else closedLabel
        }
        box.addView(link)
        box.addView(content)
        return box
    }

    /** Cabeçalho de seção com bolinha de cor e conteúdo recolhível. */
    protected fun section(color: Int, title: String, count: Int, body: View): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        body.visibility = View.GONE
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(4), dp(12), dp(4), dp(12))
        head.background = ripple(null, rounded(Color.WHITE, 12))
        head.isClickable = true
        head.isFocusable = true
        val dlp = LinearLayout.LayoutParams(dp(10), dp(10))
        dlp.rightMargin = dp(10)
        head.addView(dot(color), dlp)
        head.addView(tv(title, 14.5f, pal.text, true), LinearLayout.LayoutParams(0, wrapContent, 1f))
        head.addView(tv("$count", 13f, pal.sub))
        val chev = tv("  ▾", 13f, pal.sub)
        head.addView(chev)
        head.setOnClickListener {
            val show = body.visibility != View.VISIBLE
            body.visibility = if (show) View.VISIBLE else View.GONE
            chev.text = if (show) "  ▴" else "  ▾"
        }
        box.addView(head)
        box.addView(body)
        return box
    }

    protected fun tile(icon: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val t = LinearLayout(this)
        t.orientation = LinearLayout.VERTICAL
        t.setPadding(dp(14), dp(14), dp(14), dp(14))
        tileFlip = !tileFlip
        t.background = ripple(leaf(pal.tonal, 22, 8, tileFlip, true), leaf(Color.WHITE, 22, 8, tileFlip, false))
        t.isClickable = true
        t.isFocusable = true
        t.setOnClickListener { onClick() }
        t.addView(tv(icon, 22f, pal.text))
        val a = tv(title, 14.5f, pal.text, true)
        a.setPadding(0, dp(8), 0, dp(2))
        t.addView(a)
        t.addView(tv(sub, 11.5f, pal.sub))
        return t
    }

    protected fun tileRow(parent: LinearLayout, a: View, b: View) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val la = LinearLayout.LayoutParams(0, matchParent, 1f)
        la.rightMargin = dp(5)
        val lb = LinearLayout.LayoutParams(0, matchParent, 1f)
        lb.leftMargin = dp(5)
        row.addView(a, la)
        row.addView(b, lb)
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(10)
        parent.addView(row, lp)
    }
}
