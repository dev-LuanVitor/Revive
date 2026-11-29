package com.otimizador.lite

import android.app.Activity
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.provider.Settings
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/** Paleta clara/escura. */
internal class Pal(dark: Boolean) {
    val bg = if (dark) 0xFF0E1217.toInt() else 0xFFF3F5F9.toInt()
    val card = if (dark) 0xFF182029.toInt() else 0xFFFFFFFF.toInt()
    val text = if (dark) 0xFFE8EDF2.toInt() else 0xFF1B2430.toInt()
    val sub = if (dark) 0xFF9AA7B4.toInt() else 0xFF66727F.toInt()
    val brand = if (dark) 0xFF7DB2FF.toInt() else 0xFF1565C0.toInt()
    val onBrand = if (dark) 0xFF0B1B33.toInt() else 0xFFFFFFFF.toInt()
    val tonal = if (dark) 0xFF22324A.toInt() else 0xFFE8F0FC.toInt()
    val track = if (dark) 0xFF2A343F.toInt() else 0xFFE4E9F0.toInt()
    val ripple = if (dark) 0x337DB2FF else 0x221565C0
    val good = if (dark) 0xFF4CC38A.toInt() else 0xFF1E9A58.toInt()
    val goodBg = if (dark) 0xFF1B3A2C.toInt() else 0xFFE0F4E9.toInt()
    val warn = if (dark) 0xFFF0B13C.toInt() else 0xFFE08E0B.toInt()
    val bad = if (dark) 0xFFFF7B7B.toInt() else 0xFFD93F3F.toInt()
}

/**
 * Otimizador Lite v0.3: novo visual.
 * Interface montada em código (sem XML de layout e sem bibliotecas de UI) para continuar leve.
 */
class MainActivity : Activity() {

    private lateinit var pal: Pal
    private lateinit var scroll: ScrollView
    private lateinit var root: LinearLayout

    private val matchParent = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrapContent = ViewGroup.LayoutParams.WRAP_CONTENT

    private var firstRender = true
    private var animateNow = false
    private var animIdx = 0

    private var idlePkgs: List<String> = emptyList()

    // Painel de resultado do modo avançado
    private var resTitle = ""
    private var resBody = ""
    private var resBusy = false
    private var panelView: LinearLayout? = null
    private var panelTitle: TextView? = null
    private var panelBody: TextView? = null
    private var panelSpin: ProgressBar? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Pal(isDark())
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(18), dp(20), dp(18), dp(36))
        scroll = ScrollView(this)
        scroll.setBackgroundColor(pal.bg)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(root)
        setContentView(scroll)
        styleBars()
        ShizukuShell.listen { runOnUiThread { render() } }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroy() {
        ShizukuShell.unlisten()
        super.onDestroy()
    }

    private fun isDark(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    @Suppress("DEPRECATION")
    private fun styleBars() {
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bg
        if (Build.VERSION.SDK_INT >= 23) {
            var f = window.decorView.systemUiVisibility
            f = if (isDark()) f and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() else f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= 26) {
                f = if (isDark()) f and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv() else f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            window.decorView.systemUiVisibility = f
        }
    }

    // ============================== Tela ==============================

    private fun render() {
        val keepY = scroll.scrollY
        animateNow = firstRender
        firstRender = false
        animIdx = 0
        root.removeAllViews()
        idlePkgs = emptyList()
        panelView = null
        panelTitle = null
        panelBody = null
        panelSpin = null

        // ---- métricas ----
        val st = StatFs(Environment.getDataDirectory().path)
        val total = st.blockCountLong * st.blockSizeLong
        val free = st.availableBytes
        val storagePct = (((total - free) * 100) / total).toInt()

        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val ramPct = (((mi.totalMem - mi.availMem) * 100) / mi.totalMem).toInt()

        val anim = animScaleMax()
        val (temp, battery) = batteryInfo()

        // ---- índice de fluidez (estimativa simples) ----
        var score = 100
        if (storagePct > 60) score -= ((storagePct - 60) * 0.9).toInt()
        if (ramPct > 65) score -= ((ramPct - 65) * 0.8).toInt()
        if (anim > 0.5f) score -= 8
        if (mi.lowMemory) score -= 10
        if (temp >= 42f) score -= 10
        score = score.coerceIn(0, 100)

        val scoreColor = if (score >= 80) pal.good else if (score >= 60) pal.warn else pal.bad
        val status = if (score >= 80) "Ótimo" else if (score >= 60) "Bom" else "Atenção"
        val advice = when {
            storagePct >= 85 -> "Pouco espaço livre deixa o celular lento. Libere armazenamento."
            mi.lowMemory || ramPct >= 92 -> "Memória apertada. Feche apps que você não usa."
            temp >= 42f -> "O aparelho está quente; o processador pode estar reduzindo a velocidade."
            anim > 0.5f -> "Reduzir as animações é o ajuste mais rápido para ganhar fluidez."
            else -> "Tudo certo por aqui. Continue assim!"
        }

        // ---- cabeçalho ----
        root.addView(tv("Otimizador Lite", 30f, pal.text, true))
        root.addView(tv("Diagnóstico e ajustes para o seu celular ficar mais ágil.", 14f, pal.sub))

        // ---- hero: índice de fluidez ----
        val hero = card()
        val heroRow = LinearLayout(this)
        heroRow.orientation = LinearLayout.HORIZONTAL
        heroRow.gravity = Gravity.CENTER_VERTICAL
        val gauge = GaugeView(this)
        gauge.trackColor = pal.track
        gauge.arcColor = scoreColor
        gauge.textColor = pal.text
        gauge.subColor = pal.sub
        gauge.caption = "de 100"
        heroRow.addView(gauge, LinearLayout.LayoutParams(dp(124), dp(124)))
        val heroCol = LinearLayout(this)
        heroCol.orientation = LinearLayout.VERTICAL
        val label = tv("ÍNDICE DE FLUIDEZ", 11f, pal.sub, true)
        label.letterSpacing = 0.08f
        heroCol.addView(label)
        heroCol.addView(tv(status, 26f, scoreColor, true))
        heroCol.addView(tv(advice, 13.5f, pal.text))
        val hlp = LinearLayout.LayoutParams(0, wrapContent, 1f)
        hlp.leftMargin = dp(16)
        heroRow.addView(heroCol, hlp)
        hero.addView(heroRow)
        gauge.setScore(score.toFloat(), animateNow)

        // ---- chips ----
        val chips = LinearLayout(this)
        chips.orientation = LinearLayout.HORIZONTAL
        val chipsLp = LinearLayout.LayoutParams(matchParent, wrapContent)
        chipsLp.topMargin = dp(12)
        root.addView(chips, chipsLp)
        if (temp > 0f) chips.addView(chip("🌡 ${"%.0f".format(temp)} °C"), chipLp())
        if (battery >= 0) chips.addView(chip("🔋 $battery%"), chipLp())
        chips.addView(chip("Android ${Build.VERSION.RELEASE}"), chipLp())

        // ---- recursos ----
        val rc = card("📊", "Recursos")
        rc.addView(metric("Armazenamento", "${fmt(total - free)} de ${fmt(total)}", storagePct, 75, 90))
        rc.addView(metric("Memória RAM", "${fmt(mi.totalMem - mi.availMem)} de ${fmt(mi.totalMem)}", ramPct, 82, 93))
        if (storagePct >= 85) {
            rc.addView(tv("Pouco espaço livre. Tente liberar pelo menos 15%: vídeos, downloads e apps parados.", 12.5f, pal.warn))
        } else if (mi.lowMemory) {
            rc.addView(tv("O sistema está com pouca memória agora. Feche apps que você não está usando.", 12.5f, pal.warn))
        }
        rc.addView(linkButton("Gerenciar armazenamento  ›") { openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS) })

        // ---- fluidez ----
        animationsCard(anim)

        // ---- apps ----
        appsCard()

        // ---- modo avançado ----
        shizukuCard(anim)

        val foot = tv("Otimizador Lite v0.3", 11f, pal.sub)
        foot.gravity = Gravity.CENTER
        foot.setPadding(0, dp(20), 0, 0)
        root.addView(foot)

        scroll.post { scroll.scrollTo(0, keepY) }
    }

    private fun animationsCard(anim: Float) {
        val c = card("✨", "Fluidez")
        val good = anim <= 0.5f
        c.addView(metricLine("Escala de animação", "${"%.1f".format(anim)}x", if (good) pal.good else pal.warn))
        if (good) {
            c.addView(tv("Animações já estão reduzidas. Ótimo!", 13.5f, pal.sub))
        } else {
            c.addView(tv("Animações longas fazem o celular parecer lento. Em 0,5x tudo responde mais rápido.", 13.5f, pal.sub))
            val steps = tv(
                "1) Ajustes > Sobre o telefone > toque 7 vezes em \"Número da versão\".\n" +
                    "2) Abra \"Opções do desenvolvedor\".\n" +
                    "3) Ajuste as 3 escalas de animação (janela, transição e duração) para 0,5x ou desativada.",
                13f, pal.sub
            )
            c.addView(collapsible("Ver passo a passo  ▾", "Esconder passo a passo  ▴", steps))
            c.addView(pill("Abrir opções do desenvolvedor", false) {
                openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, null, Settings.ACTION_DEVICE_INFO_SETTINGS)
            })
        }
    }

    private fun appsCard() {
        val c = card("📱", "Apps · últimos 7 dias")
        if (!hasUsageAccess()) {
            c.addView(tv("Veja quais apps você mais usa e quais estão parados. Os dados ficam só no seu celular.", 13.5f, pal.sub))
            c.addView(pill("Conceder acesso de uso", true) { openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) })
            return
        }

        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 7L * 24 * 3600 * 1000, now)
        val usage = HashMap<String, Long>()
        if (stats != null) {
            for (s in stats) usage[s.packageName] = (usage[s.packageName] ?: 0L) + s.totalTimeInForeground
        }

        val pm = packageManager
        val userApps = pm.getInstalledApplications(0).filter {
            (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != packageName
        }
        val used = userApps.filter { (usage[it.packageName] ?: 0L) > 0L }
            .sortedByDescending { usage[it.packageName] ?: 0L }
            .take(8)
        val idle = userApps.filter { (usage[it.packageName] ?: 0L) == 0L }
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
        idlePkgs = idle.map { it.packageName }

        if (used.isEmpty()) {
            c.addView(tv("Ainda sem dados de uso.", 13.5f, pal.sub))
        } else {
            val maxUse = (usage[used[0].packageName] ?: 1L).coerceAtLeast(1L)
            for (a in used) {
                val u = usage[a.packageName] ?: 0L
                c.addView(appRow(a.packageName, pm.getApplicationLabel(a).toString(), fmtTime(u), u.toFloat() / maxUse))
            }
        }

        if (idle.isNotEmpty()) {
            val list = LinearLayout(this)
            list.orientation = LinearLayout.VERTICAL
            list.addView(tv("Candidatos a desinstalar. Toque para abrir os detalhes.", 12f, pal.sub))
            for (a in idle.take(10)) {
                list.addView(appRow(a.packageName, pm.getApplicationLabel(a).toString(), "Sem uso", null))
            }
            c.addView(collapsible("Parados há 7 dias (${idle.size})  ▾", "Esconder parados  ▴", list))
        }
    }

    private fun shizukuCard(anim: Float) {
        if (!ShizukuShell.running()) {
            val c = card("⚙", "Modo avançado")
            c.addView(tv("Libera ações que o Android normalmente bloqueia: limpar o cache de todos os apps, otimizar apps e acelerar animações com um toque. Funciona com o app Shizuku.", 13.5f, pal.sub))
            val guide = tv(
                "1) Instale o app Shizuku.\n" +
                    "2) Android 11 ou mais novo: inicie pelo Shizuku, com depuração sem fio.\n" +
                    "    Android 7 a 10: precisa de um computador com adb (a cada reinicialização) ou root.\n" +
                    "3) Volte aqui e conceda a permissão.",
                13f, pal.sub
            )
            c.addView(collapsible("Como ativar  ▾", "Esconder  ▴", guide))
            c.addView(pill("Abrir Shizuku", true) { openShizuku() })
            return
        }
        if (!ShizukuShell.granted()) {
            val c = card("⚙", "Modo avançado")
            c.addView(tv("Shizuku ativo. Falta autorizar este app. Se o pedido não aparecer, abra o Shizuku e autorize o Otimizador Lite na lista de apps.", 13.5f, pal.sub))
            c.addView(pill("Conceder permissão", true) { ShizukuShell.requestPermission() })
            return
        }

        val c = card("⚙", "Modo avançado", "● Conectado")
        c.addView(tv("Ações rápidas com um toque:", 13.5f, pal.sub))

        val animTile = if (anim > 0.5f) {
            tile("⚡", "Acelerar animações", "Ir para 0,5x") { setAnimations("0.5") }
        } else {
            tile("↩", "Restaurar animações", "Voltar para 1x") { setAnimations("1") }
        }
        val cacheTile = tile("🗑", "Limpar cache", "De todos os apps") {
            runShell("Limpar cache", "pm trim-caches 999G", showFreed = true) { "Concluído." }
        }
        val trimTile = tile("💾", "Armazenamento", "Manutenção da memória") {
            runShell("Manutenção do armazenamento", "sm idle-maint run") {
                "Iniciada. Pode levar alguns minutos com o celular parado e carregando."
            }
        }
        val compileTile = tile("🚀", "Otimizar apps", "Abrem mais rápido · leva minutos") {
            runShell("Otimizando apps (pode levar vários minutos)", "cmd package compile -m speed-profile -a") { "Concluído." }
        }
        val diagTile = tile("🔎", "Diagnóstico", "O que mais consome") {
            runShell("Diagnóstico", "dumpsys cpuinfo; echo @@@; dumpsys meminfo") { parseDiag(it) }
        }
        val idleTile = tile("😴", "Apps parados", "Limitar ${idlePkgs.size} em 2º plano") { restrictIdle() }

        tileRow(c, animTile, cacheTile)
        tileRow(c, trimTile, compileTile)
        tileRow(c, diagTile, idleTile)

        val warn = tv("Limitar apps parados pode atrasar notificações de apps que você não abre há 7 dias (alarmes, bancos). É reversível.", 12f, pal.sub)
        warn.setPadding(0, dp(12), 0, 0)
        c.addView(warn)
        c.addView(linkButton("Desfazer restrições") { undoRestrict() })

        // painel de resultado
        val p = LinearLayout(this)
        p.orientation = LinearLayout.VERTICAL
        p.setPadding(dp(14), dp(12), dp(14), dp(12))
        p.background = rounded(pal.bg, 14)
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val pt = tv("", 13.5f, pal.text, true)
        head.addView(pt, LinearLayout.LayoutParams(0, wrapContent, 1f))
        val spin = ProgressBar(this)
        spin.indeterminateTintList = ColorStateList.valueOf(pal.brand)
        head.addView(spin, LinearLayout.LayoutParams(dp(18), dp(18)))
        p.addView(head)
        val pb = tv("", 12.5f, pal.sub)
        p.addView(pb)
        val plp = LinearLayout.LayoutParams(matchParent, wrapContent)
        plp.topMargin = dp(10)
        c.addView(p, plp)
        panelView = p
        panelTitle = pt
        panelBody = pb
        panelSpin = spin
        applyResult()
    }

    // ============================== Ações (Shizuku) ==============================

    private fun applyResult() {
        val p = panelView ?: return
        if (resTitle.isEmpty()) {
            p.visibility = View.GONE
            return
        }
        p.visibility = View.VISIBLE
        panelTitle?.text = resTitle
        panelBody?.text = resBody
        panelBody?.visibility = if (resBody.isEmpty()) View.GONE else View.VISIBLE
        panelSpin?.visibility = if (resBusy) View.VISIBLE else View.GONE
    }

    private fun showResult(title: String, body: String, busy: Boolean) {
        resTitle = title
        resBody = body
        resBusy = busy
        applyResult()
    }

    private fun setAnimations(v: String) {
        val cmd = "settings put global window_animation_scale $v; " +
            "settings put global transition_animation_scale $v; " +
            "settings put global animator_duration_scale $v"
        runShell("Ajustando animações", cmd, refresh = true) { "Pronto: animações em ${v}x." }
    }

    private fun safePkgs(list: List<String>): List<String> {
        val ok = Regex("^[A-Za-z0-9._]+$")
        return list.filter { ok.matches(it) }
    }

    private fun restrictIdle() {
        if (Build.VERSION.SDK_INT < 26) {
            showResult("Apps parados", "Esse recurso exige Android 8 ou mais novo.", false)
            return
        }
        val pkgs = safePkgs(idlePkgs).take(30)
        if (pkgs.isEmpty()) {
            showResult("Apps parados", "Nenhum app parado encontrado. Conceda o acesso de uso no cartão de apps.", false)
            return
        }
        val prefs = getSharedPreferences("o", MODE_PRIVATE)
        val old = prefs.getStringSet("restricted", emptySet()) ?: emptySet()
        prefs.edit().putStringSet("restricted", old + pkgs).apply()
        val cmd = pkgs.joinToString("; ") { "cmd appops set $it RUN_IN_BACKGROUND ignore; am force-stop $it" }
        runShell("Limitando ${pkgs.size} apps", cmd) {
            "Pronto. Esses apps não rodam mais em segundo plano. Use \"Desfazer restrições\" para voltar ao normal."
        }
    }

    private fun undoRestrict() {
        val prefs = getSharedPreferences("o", MODE_PRIVATE)
        val pkgs = safePkgs((prefs.getStringSet("restricted", emptySet()) ?: emptySet()).toList())
        if (pkgs.isEmpty()) {
            showResult("Desfazer restrições", "Nada para desfazer.", false)
            return
        }
        prefs.edit().remove("restricted").apply()
        val cmd = pkgs.joinToString("; ") { "cmd appops set $it RUN_IN_BACKGROUND allow" }
        runShell("Desfazendo restrições", cmd) { "Restrições removidas." }
    }

    private fun runShell(
        title: String,
        cmd: String,
        showFreed: Boolean = false,
        refresh: Boolean = false,
        format: (String) -> String = { it }
    ) {
        showResult(title, "Aguarde…", true)
        Thread {
            val before = freeBytes()
            val text = try {
                val (code, out) = ShizukuShell.run(cmd)
                if (code == 0) format(out) else "Erro ($code): ${out.take(300)}"
            } catch (e: Throwable) {
                "Falhou: ${e.message ?: e.javaClass.simpleName}"
            }
            val extra = if (showFreed) "\nEspaço liberado: ${fmt((freeBytes() - before).coerceAtLeast(0L))}" else ""
            runOnUiThread {
                showResult(title, text + extra, false)
                if (refresh) render()
            }
        }.start()
    }

    private fun freeBytes(): Long = StatFs(Environment.getDataDirectory().path).availableBytes

    /** Lê "dumpsys cpuinfo" + "@@@" + "dumpsys meminfo" e mostra os 5 maiores consumidores de cada. */
    private fun parseDiag(out: String): String {
        val parts = out.split("@@@")
        val cpu = Regex("""^\s*\+?([\d.]+)% (\d+)/([^:]+):""", RegexOption.MULTILINE)
            .findAll(parts[0]).take(5).map { "${it.groupValues[1]}%  ${it.groupValues[3]}" }.toList()
        val memText = parts.getOrElse(1) { "" }
            .substringAfter("Total PSS by process:", "")
            .substringBefore("Total PSS by OOM")
        val mem = Regex("""^\s*([\d.,]+)K: (\S+)""", RegexOption.MULTILINE)
            .findAll(memText).take(5).map { "${it.groupValues[1]}K  ${it.groupValues[2]}" }.toList()
        val sb = StringBuilder()
        sb.append("Mais CPU recentemente:\n")
        sb.append(if (cpu.isEmpty()) "(não consegui ler)\n" else cpu.joinToString("\n") + "\n")
        sb.append("\nMais RAM:\n")
        sb.append(if (mem.isEmpty()) "(não consegui ler)" else mem.joinToString("\n"))
        return sb.toString()
    }

    private fun openShizuku() {
        try {
            val i = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    // ============================== Dados ==============================

    private fun animScaleMax(): Float {
        val cr = contentResolver
        return listOf(
            Settings.Global.WINDOW_ANIMATION_SCALE,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            Settings.Global.ANIMATOR_DURATION_SCALE
        ).map { Settings.Global.getFloat(cr, it, 1f) }.maxOrNull() ?: 1f
    }

    /** Retorna (temperatura em °C ou -1, nível da bateria em % ou -1). */
    private fun batteryInfo(): Pair<Float, Int> {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val l = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val s = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (l >= 0 && s > 0) l * 100 / s else -1
        return (if (t > 0) t / 10f else -1f) to pct
    }

    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun openSettings(action: String, pkg: String? = null, fallback: String = Settings.ACTION_SETTINGS) {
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

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun fmt(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

    private fun fmtTime(ms: Long): String {
        val m = ms / 60000
        return when {
            m < 1 -> "menos de 1 min"
            m >= 60 -> "${m / 60} h ${m % 60} min"
            else -> "$m min"
        }
    }

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(color)
        t.typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        t.setLineSpacing(0f, 1.12f)
        t.setPadding(0, dp(2), 0, dp(2))
        return t
    }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(radiusDp).toFloat()
        return g
    }

    private fun ripple(content: Drawable?, radiusDp: Int): RippleDrawable {
        val mask = rounded(Color.WHITE, radiusDp)
        return RippleDrawable(ColorStateList.valueOf(pal.ripple), content, mask)
    }

    private fun animateIn(v: View) {
        if (!animateNow) return
        v.alpha = 0f
        v.translationY = dp(14).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(280).setStartDelay(animIdx * 60L).start()
        animIdx++
    }

    private fun card(icon: String? = null, title: String? = null, badge: String? = null): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(18), dp(16), dp(18), dp(18))
        c.background = rounded(pal.card, 22)
        c.elevation = dp(1).toFloat()
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(14)
        root.addView(c, lp)
        if (title != null) c.addView(header(icon ?: "", title, badge))
        animateIn(c)
        return c
    }

    private fun header(icon: String, title: String, badge: String?): LinearLayout {
        val h = LinearLayout(this)
        h.orientation = LinearLayout.HORIZONTAL
        h.gravity = Gravity.CENTER_VERTICAL
        val ic = tv(icon, 16f, pal.text)
        ic.gravity = Gravity.CENTER
        ic.setPadding(0, 0, 0, 0)
        ic.background = rounded(pal.tonal, 12)
        h.addView(ic, LinearLayout.LayoutParams(dp(34), dp(34)))
        val t = tv(title, 16.5f, pal.text, true)
        val tlp = LinearLayout.LayoutParams(0, wrapContent, 1f)
        tlp.leftMargin = dp(12)
        h.addView(t, tlp)
        if (badge != null) {
            val b = tv(badge, 11.5f, pal.good, true)
            b.setPadding(dp(10), dp(4), dp(10), dp(4))
            b.background = rounded(pal.goodBg, 12)
            h.addView(b)
        }
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.bottomMargin = dp(6)
        h.layoutParams = lp
        return h
    }

    private fun chip(text: String): TextView {
        val t = tv(text, 12.5f, pal.sub)
        t.setPadding(dp(12), dp(7), dp(12), dp(7))
        t.background = rounded(pal.card, 20)
        return t
    }

    private fun chipLp(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(wrapContent, wrapContent)
        lp.rightMargin = dp(8)
        return lp
    }

    /** Barra de progresso arredondada, sem ProgressBar do sistema. */
    private fun meter(pct: Int, color: Int, heightDp: Int): LinearLayout {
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

    private fun metricLine(name: String, value: String, valueColor: Int): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(tv(name, 14f, pal.text), LinearLayout.LayoutParams(0, wrapContent, 1f))
        row.addView(tv(value, 14f, valueColor, true))
        return row
    }

    private fun metric(name: String, value: String, pct: Int, warnAt: Int, badAt: Int): LinearLayout {
        val color = if (pct >= badAt) pal.bad else if (pct >= warnAt) pal.warn else pal.good
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(metricLine(name, value, pal.sub))
        val lp = LinearLayout.LayoutParams(matchParent, dp(8))
        lp.topMargin = dp(6)
        lp.bottomMargin = dp(10)
        box.addView(meter(pct, color, 8), lp)
        return box
    }

    private fun pill(text: String, primary: Boolean, onClick: () -> Unit): TextView {
        val t = tv(text, 14.5f, if (primary) pal.onBrand else pal.brand, true)
        t.gravity = Gravity.CENTER
        t.minHeight = dp(48)
        t.setPadding(dp(18), dp(10), dp(18), dp(10))
        t.background = ripple(rounded(if (primary) pal.brand else pal.tonal, 14), 14)
        t.isClickable = true
        t.isFocusable = true
        t.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(12)
        t.layoutParams = lp
        return t
    }

    private fun linkButton(text: String, onClick: () -> Unit): TextView {
        val t = tv(text, 14f, pal.brand, true)
        t.setPadding(dp(4), dp(10), dp(4), dp(10))
        t.background = ripple(null, 10)
        t.isClickable = true
        t.isFocusable = true
        t.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(wrapContent, wrapContent)
        lp.topMargin = dp(4)
        t.layoutParams = lp
        return t
    }

    /** Link que mostra/esconde um conteúdo, sem redesenhar a tela. */
    private fun collapsible(closedLabel: String, openLabel: String, content: View): LinearLayout {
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

    private fun tile(icon: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val t = LinearLayout(this)
        t.orientation = LinearLayout.VERTICAL
        t.setPadding(dp(14), dp(14), dp(14), dp(14))
        t.background = ripple(rounded(pal.tonal, 16), 16)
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

    private fun tileRow(parent: LinearLayout, a: View, b: View) {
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

    private fun appRow(pkg: String, name: String, sub: String, frac: Float?): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(4), dp(8), dp(4), dp(8))
        r.background = ripple(null, 12)
        r.isClickable = true
        r.isFocusable = true
        r.setOnClickListener { openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg) }

        val icon = ImageView(this)
        try {
            icon.setImageDrawable(packageManager.getApplicationIcon(pkg))
        } catch (e: Exception) {
        }
        val ilp = LinearLayout.LayoutParams(dp(40), dp(40))
        ilp.rightMargin = dp(12)
        r.addView(icon, ilp)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(tv(name, 14.5f, pal.text, true))
        col.addView(tv(sub, 12f, pal.sub))
        if (frac != null) {
            val mlp = LinearLayout.LayoutParams(matchParent, dp(4))
            mlp.topMargin = dp(4)
            col.addView(meter((frac * 100).toInt(), pal.brand, 4), mlp)
        }
        r.addView(col, LinearLayout.LayoutParams(0, wrapContent, 1f))
        r.addView(tv("›", 22f, pal.sub))
        return r
    }
}
