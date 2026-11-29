package com.otimizador.lite

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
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
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Revive v0.4
 * Interface montada em código, sem bibliotecas de UI. Formas "de folha" (cantos assimétricos),
 * serifa nos destaques e paleta verde-musgo/menta/dourado.
 */
class MainActivity : Activity() {

    private val pal = Pal()
    private lateinit var scroll: ScrollView
    private lateinit var root: LinearLayout

    private val matchParent = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrapContent = ViewGroup.LayoutParams.WRAP_CONTENT

    private val log by lazy { ChangeLog(this) }
    private val ops by lazy { Ops(this, log) }

    private var firstRender = true
    private var animateNow = false
    private var animIdx = 0
    private var cardIdx = 0
    private var tileFlip = false

    // Perfis de apps
    private var profiles: List<AppProfile>? = null
    private var profilesAt = 0L
    private var profilesBusy = false
    private var profilesWithUsage = false
    private var restrictedPkgs: Set<String> = emptySet()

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
        ensureProfiles()
        render()
    }

    override fun onDestroy() {
        ShizukuShell.unlisten()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun styleBars() {
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bg
        if (Build.VERSION.SDK_INT >= 23) {
            var f = window.decorView.systemUiVisibility
            f = f and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            if (Build.VERSION.SDK_INT >= 26) f = f and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            window.decorView.systemUiVisibility = f
        }
    }

    // ============================== Perfis (análise em segundo plano) ==============================

    private fun ensureProfiles() {
        if (profilesBusy) return
        val access = hasUsageAccess()
        val stale = profiles == null ||
            access != profilesWithUsage ||
            System.currentTimeMillis() - profilesAt > 60_000L
        if (!stale) return
        profilesBusy = true
        Thread {
            val usage = if (access) loadUsage() else null
            val list = try {
                AppProfiler.analyze(this, usage)
            } catch (e: Throwable) {
                emptyList()
            }
            runOnUiThread {
                profiles = list
                profilesAt = System.currentTimeMillis()
                profilesWithUsage = usage != null
                profilesBusy = false
                render()
            }
        }.start()
    }

    private fun loadUsage(): Map<String, Long>? {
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

    // ============================== Tela ==============================

    private fun render() {
        val keepY = scroll.scrollY
        animateNow = firstRender
        firstRender = false
        animIdx = 0
        cardIdx = 0
        root.removeAllViews()
        panelView = null
        panelTitle = null
        panelBody = null
        panelSpin = null
        restrictedPkgs = try {
            log.active().filter { it.action == "BG_RESTRICT" }.map { it.pkg }.toSet()
        } catch (e: Exception) {
            emptySet()
        }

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

        // ---- vitalidade (estimativa simples) ----
        var score = 100
        if (storagePct > 60) score -= ((storagePct - 60) * 0.9).toInt()
        if (ramPct > 65) score -= ((ramPct - 65) * 0.8).toInt()
        if (anim > 0.5f) score -= 8
        if (mi.lowMemory) score -= 10
        if (temp >= 42f) score -= 10
        score = score.coerceIn(0, 100)

        val scoreColor = if (score >= 80) pal.brand else if (score >= 60) pal.gold else pal.coral
        val status = if (score >= 80) "Ótimo" else if (score >= 60) "Bom" else "Atenção"
        val advice = when {
            storagePct >= 85 -> "Pouco espaço livre deixa o celular lento. Libere armazenamento."
            mi.lowMemory || ramPct >= 92 -> "Memória apertada. Feche apps que você não usa."
            temp >= 42f -> "O aparelho está quente; o processador pode estar reduzindo a velocidade."
            anim > 0.5f -> "Reduzir as animações é o ajuste mais rápido para ganhar fluidez."
            else -> "Tudo certo por aqui. Continue assim!"
        }

        headerBar()
        heroCard(score, scoreColor, status, advice)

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
            rc.addView(tv("Pouco espaço livre. Tente liberar pelo menos 15%: vídeos, downloads e apps parados.", 12.5f, pal.gold))
        } else if (mi.lowMemory) {
            rc.addView(tv("O sistema está com pouca memória agora. Feche apps que você não está usando.", 12.5f, pal.gold))
        }
        rc.addView(linkButton("Gerenciar armazenamento  ›") { openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS) })

        animationsCard(anim)
        profilesCard()
        shizukuCard(anim)
        historyCard()

        val foot = tv("Revive v0.4", 11f, pal.sub)
        foot.gravity = Gravity.CENTER
        foot.setPadding(0, dp(20), 0, 0)
        root.addView(foot)

        scroll.post { scroll.scrollTo(0, keepY) }
    }

    private fun headerBar() {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val logo = ImageView(this)
        logo.setImageResource(R.drawable.logo_mark)
        row.addView(logo, LinearLayout.LayoutParams(dp(54), dp(54)))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(tv("Revive", 32f, pal.brand, bold = true, serif = true))
        col.addView(tv("Dê uma nova vida ao seu celular.", 13.5f, pal.sub))
        val clp = LinearLayout.LayoutParams(0, wrapContent, 1f)
        clp.leftMargin = dp(12)
        row.addView(col, clp)
        root.addView(row)
    }

    private fun heroCard(score: Int, scoreColor: Int, status: String, advice: String) {
        val hero = LinearLayout(this)
        hero.orientation = LinearLayout.VERTICAL
        hero.setPadding(dp(18), dp(18), dp(18), dp(18))
        val g = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(pal.mix(pal.card, pal.brand, 0.18f), pal.card)
        )
        val b = dp(34).toFloat()
        val s = dp(14).toFloat()
        g.cornerRadii = floatArrayOf(b, b, s, s, b, b, s, s)
        g.setStroke(dp(1), pal.stroke)
        hero.background = g
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(18)
        root.addView(hero, lp)
        animateIn(hero)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val gauge = GaugeView(this)
        gauge.trackColor = pal.track
        gauge.arcColor = scoreColor
        gauge.arcColor2 = pal.mix(scoreColor, Color.WHITE, 0.28f)
        gauge.textColor = pal.text
        gauge.subColor = pal.sub
        gauge.caption = "de 100"
        row.addView(gauge, LinearLayout.LayoutParams(dp(126), dp(126)))

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val label = tv("VITALIDADE", 11f, pal.sub, true)
        label.letterSpacing = 0.12f
        col.addView(label)
        col.addView(tv(status, 28f, scoreColor, bold = true, serif = true))
        col.addView(tv(advice, 13.5f, pal.text))
        val clp = LinearLayout.LayoutParams(0, wrapContent, 1f)
        clp.leftMargin = dp(16)
        row.addView(col, clp)
        hero.addView(row)
        gauge.setScore(score.toFloat(), animateNow)
    }

    private fun animationsCard(anim: Float) {
        val c = card("✨", "Fluidez")
        val good = anim <= 0.5f
        c.addView(metricLine("Escala de animação", "${"%.1f".format(anim)}x", if (good) pal.brand else pal.gold))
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

    // ============================== Perfis de apps ==============================

    private fun profilesCard() {
        val c = card("🌿", "Perfis de apps")
        if (!hasUsageAccess()) {
            c.addView(tv("Para classificar com segurança, o Revive considera também o uso recente. Os dados ficam só no seu celular.", 13.5f, pal.sub))
            c.addView(pill("Conceder acesso de uso", true) { openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) })
        }
        val list = profiles
        if (list == null) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val sp = ProgressBar(this)
            sp.indeterminateTintList = ColorStateList.valueOf(pal.brand)
            row.addView(sp, LinearLayout.LayoutParams(dp(20), dp(20)))
            val t = tv("Analisando seus apps…", 13.5f, pal.sub)
            t.setPadding(dp(10), 0, 0, 0)
            row.addView(t)
            val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
            lp.topMargin = dp(10)
            c.addView(row, lp)
            return
        }

        val safe = list.filter { it.profile == Profile.SAFE }.sortedWith(compareBy({ it.usageMs }, { it.label.lowercase() }))
        val advanced = list.filter { it.profile == Profile.ADVANCED }.sortedBy { it.label.lowercase() }
        val prot = list.filter { it.profile == Profile.PROTECTED }.sortedBy { it.label.lowercase() }
        val unknown = list.filter { it.profile == Profile.UNKNOWN }.sortedBy { it.label.lowercase() }

        val counters = LinearLayout(this)
        counters.orientation = LinearLayout.HORIZONTAL
        counters.addView(counter(safe.size, "Seguro", pal.brand), LinearLayout.LayoutParams(0, wrapContent, 1f))
        counters.addView(counter(advanced.size, "Atenção", pal.gold), LinearLayout.LayoutParams(0, wrapContent, 1f))
        counters.addView(counter(prot.size, "Protegido", pal.coral), LinearLayout.LayoutParams(0, wrapContent, 1f))
        counters.addView(counter(unknown.size, "Incerto", pal.sub), LinearLayout.LayoutParams(0, wrapContent, 1f))
        val clp = LinearLayout.LayoutParams(matchParent, wrapContent)
        clp.topMargin = dp(8)
        c.addView(counters, clp)
        c.addView(tv("A classificação usa a função do app, permissões, serviços e uso recente, nunca só o nome. Na dúvida, o app fica como incerto e nada é restringido.", 12f, pal.sub))

        profileSection(c, pal.brand, "Perfil seguro · Recomendado",
            "Candidatos à otimização (pouco uso e sem sinais de que precisem rodar em segundo plano). Restrição opcional.",
            safe, Profile.SAFE)
        profileSection(c, pal.gold, "Perfil avançado · Atenção",
            "Podem precisar rodar em segundo plano. Avalie um a um; pede confirmação.",
            advanced, Profile.ADVANCED)
        profileSection(c, pal.coral, "Não recomendado · Protegido",
            "Essenciais ao aparelho (launcher, teclado, telefone, acessibilidade, segurança). Só diagnóstico, sem otimização.",
            prot, Profile.PROTECTED)
        profileSection(c, pal.sub, "Incerto · Sem ação automática",
            "Não deu para identificar com segurança. Nenhuma restrição é aplicada.",
            unknown, Profile.UNKNOWN)
    }

    private fun profileSection(c: LinearLayout, color: Int, title: String, desc: String, apps: List<AppProfile>, kind: Profile) {
        if (apps.isEmpty()) return
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.addView(tv(desc, 12.5f, pal.sub))
        if (kind == Profile.SAFE) {
            val pending = apps.filter { it.pkg !in restrictedPkgs }
            if (ShizukuShell.granted() && pending.isNotEmpty()) {
                body.addView(pill("Restringir todos os seguros (${pending.size})", true) { restrictApps(pending, true) })
            } else if (!ShizukuShell.granted()) {
                body.addView(tv("Para restringir, ative o Modo avançado (Shizuku) mais abaixo.", 12.5f, pal.gold))
            }
        }
        for (a in apps.take(15)) body.addView(profileRow(a))
        if (apps.size > 15) body.addView(tv("+ ${apps.size - 15} apps", 12f, pal.sub))

        val div = View(this)
        div.setBackgroundColor(pal.stroke)
        val dlp = LinearLayout.LayoutParams(matchParent, dp(1))
        dlp.topMargin = dp(6)
        c.addView(div, dlp)
        c.addView(section(color, title, apps.size, body))
    }

    private fun profileRow(a: AppProfile): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(4), dp(8), dp(4), dp(8))
        r.background = ripple(null, rounded(Color.WHITE, 12))
        r.isClickable = true
        r.isFocusable = true
        r.setOnClickListener { openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, a.pkg) }

        val icon = ImageView(this)
        try {
            icon.setImageDrawable(packageManager.getApplicationIcon(a.pkg))
        } catch (e: Exception) {
        }
        val ilp = LinearLayout.LayoutParams(dp(40), dp(40))
        ilp.rightMargin = dp(12)
        r.addView(icon, ilp)

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(tv(a.label, 14.5f, pal.text, true))
        if (a.reasons.isNotEmpty()) col.addView(tv(a.reasons.joinToString(" · "), 11.5f, pal.sub))
        r.addView(col, LinearLayout.LayoutParams(0, wrapContent, 1f))

        val restricted = a.pkg in restrictedPkgs
        val action: View = when {
            a.profile == Profile.PROTECTED -> tv("🔒", 16f, pal.sub)
            restricted -> smallPill("Restaurar", pal.brand) { restoreFor(a.pkg) }
            a.profile == Profile.SAFE -> smallPill("Restringir", pal.brand) { restrictApps(listOf(a), false) }
            a.profile == Profile.ADVANCED -> smallPill("Avaliar", pal.gold) { evaluate(a) }
            else -> tv("›", 22f, pal.sub)
        }
        val alp = LinearLayout.LayoutParams(wrapContent, wrapContent)
        alp.leftMargin = dp(8)
        r.addView(action, alp)
        return r
    }

    private fun evaluate(a: AppProfile) {
        val why = a.reasons.joinToString("\n") { "• $it" }
        confirm(
            "Restringir ${a.label}?",
            "Por que está em Atenção:\n$why\n\nRestringir pode atrasar notificações ou sincronização. É reversível pelo Histórico.",
            "Restringir"
        ) { restrictApps(listOf(a), false) }
    }

    // ============================== Modo avançado (Shizuku) ==============================

    private fun shizukuCard(anim: Float) {
        if (!ShizukuShell.running()) {
            val c = card("⚙", "Modo avançado")
            c.addView(tv("Libera ações que o Android normalmente bloqueia: restringir apps, limpar o cache de todos os apps, otimizar apps e acelerar animações. Funciona com o app Shizuku.", 13.5f, pal.sub))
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
            c.addView(tv("Shizuku ativo. Falta autorizar o Revive. Se o pedido não aparecer, abra o Shizuku e autorize o app na lista.", 13.5f, pal.sub))
            c.addView(pill("Conceder permissão", true) { ShizukuShell.requestPermission() })
            return
        }

        val c = card("⚙", "Modo avançado", "● Conectado")
        c.addView(tv("Cada ação diz se pode ser desfeita. Tudo fica no Histórico.", 13.5f, pal.sub))

        val safeApps = (profiles ?: emptyList()).filter { it.profile == Profile.SAFE && it.pkg !in restrictedPkgs }

        val animTile = if (anim > 0.5f) {
            tile("⚡", "Acelerar animações", "Ir para 0,5x · reversível") { setAnimations("0.5") }
        } else {
            tile("↩", "Restaurar animações", "Voltar para 1x · reversível") { setAnimations("1") }
        }
        val cacheTile = tile("🗑", "Limpar cache", "Todos os apps · não reversível") {
            confirm("Limpar o cache de todos os apps?", "Não pode ser desfeito, mas os apps recriam o cache sozinhos. Alguns abrem um pouco mais devagar na primeira vez.", "Limpar") {
                runShell("Limpar cache", "pm trim-caches 999G", showFreed = true, logAction = "CACHE", logLabel = "Cache de todos os apps") { "Concluído." }
            }
        }
        val trimTile = tile("💾", "Armazenamento", "Manutenção · não reversível") {
            runShell("Manutenção do armazenamento", "sm idle-maint run", logAction = "TRIM", logLabel = "Memória de armazenamento") {
                "Iniciada. Pode levar alguns minutos com o celular parado e carregando."
            }
        }
        val compileTile = tile("🚀", "Otimizar apps", "Leva minutos · não reversível") {
            runShell("Otimizando apps (pode levar vários minutos)", "cmd package compile -m speed-profile -a", logAction = "COMPILE", logLabel = "Compilação dos apps") { "Concluído." }
        }
        val diagTile = tile("🔎", "Diagnóstico", "O que mais consome · só leitura") {
            runShell("Diagnóstico", "dumpsys cpuinfo; echo @@@; dumpsys meminfo") { parseDiag(it) }
        }
        val safeTile = tile("🌿", "Apps seguros", "Restringir ${safeApps.size} · reversível") { restrictApps(safeApps, true) }

        tileRow(c, animTile, cacheTile)
        tileRow(c, trimTile, compileTile)
        tileRow(c, diagTile, safeTile)

        val p = LinearLayout(this)
        p.orientation = LinearLayout.VERTICAL
        p.setPadding(dp(14), dp(12), dp(14), dp(12))
        p.background = leaf(pal.bg, 18, 8, false, true)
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
        plp.topMargin = dp(12)
        c.addView(p, plp)
        panelView = p
        panelTitle = pt
        panelBody = pb
        panelSpin = spin
        applyResult()
    }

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

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun confirm(title: String, msg: String, okLabel: String, onOk: () -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton(okLabel) { _, _ -> onOk() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun setAnimations(v: String) {
        showResult("Ajustando animações", "Aguarde…", true)
        Thread {
            val r = try {
                ops.setAnimations(v, System.currentTimeMillis())
            } catch (e: Throwable) {
                "fail"
            }
            val msg = when (r) {
                "ok" -> "Pronto: animações em ${v}x. Dá para desfazer no Histórico."
                "skip" -> "As animações já estavam em ${v}x."
                else -> "Não consegui alterar as animações."
            }
            runOnUiThread {
                showResult("Animações", msg, false)
                render()
            }
        }.start()
    }

    private fun restrictApps(list: List<AppProfile>, confirmFirst: Boolean) {
        if (!ShizukuShell.granted()) {
            toast("Ative o Shizuku no Modo avançado para restringir apps.")
            return
        }
        if (list.isEmpty()) {
            toast("Nenhum app para restringir.")
            return
        }
        val batch = list.take(40)
        if (confirmFirst) {
            confirm(
                "Restringir ${batch.size} apps?",
                "Só apps do perfil seguro: pouco ou nenhum uso e sem sinais de que precisem rodar em segundo plano. Tudo fica registrado e dá para restaurar no Histórico.",
                "Restringir"
            ) { runRestrict(batch) }
        } else {
            runRestrict(batch)
        }
    }

    private fun runRestrict(list: List<AppProfile>) {
        showResult("Restringindo ${list.size} app(s)", "Aguarde…", true)
        Thread {
            val session = System.currentTimeMillis()
            var ok = 0
            var skip = 0
            var fail = 0
            for (a in list) {
                val r = try {
                    ops.restrict(a.pkg, a.label, session)
                } catch (e: Throwable) {
                    "fail"
                }
                when (r) {
                    "ok" -> ok++
                    "skip" -> skip++
                    else -> fail++
                }
            }
            val msg = "$ok restrito(s), $skip já estava(m) restrito(s), $fail falha(s). Veja o Histórico."
            runOnUiThread {
                showResult("Restrição concluída", msg, false)
                toast(msg)
                render()
            }
        }.start()
    }

    private fun restoreFor(pkg: String) {
        val c = log.active().firstOrNull { it.pkg == pkg && it.action == "BG_RESTRICT" }
        if (c == null) {
            toast("Nenhuma restrição ativa encontrada para este app.")
            return
        }
        restoreChanges(listOf(c))
    }

    private fun restoreChanges(list: List<Change>) {
        if (!ShizukuShell.granted()) {
            toast("Conecte o Shizuku para restaurar.")
            return
        }
        showResult("Restaurando…", "Aguarde…", true)
        Thread {
            val msgs = ArrayList<String>()
            for (c in list) {
                msgs.add(
                    try {
                        ops.restore(c)
                    } catch (e: Throwable) {
                        "${c.label}: falhou (${e.message ?: "erro"})"
                    }
                )
            }
            val text = msgs.joinToString("\n")
            runOnUiThread {
                showResult("Restauração concluída", text, false)
                toast(text)
                render()
            }
        }.start()
    }

    private fun runShell(
        title: String,
        cmd: String,
        showFreed: Boolean = false,
        logAction: String? = null,
        logLabel: String = "",
        format: (String) -> String = { it }
    ) {
        showResult(title, "Aguarde…", true)
        Thread {
            val before = freeBytes()
            var ok = false
            val text = try {
                val (code, out) = ShizukuShell.run(cmd)
                ok = code == 0
                if (ok) format(out) else "Erro ($code): ${out.take(300)}"
            } catch (e: Throwable) {
                "Falhou: ${e.message ?: e.javaClass.simpleName}"
            }
            val extra = if (showFreed && ok) "\nEspaço liberado: ${fmt((freeBytes() - before).coerceAtLeast(0L))}" else ""
            if (logAction != null) {
                log.add(
                    System.currentTimeMillis(), "*", logLabel, logAction, "", "",
                    (text + extra).replace("\n", " "), false, if (ok) "DONE" else "FAILED"
                )
            }
            runOnUiThread {
                showResult(title, text + extra, false)
                if (logAction != null) render()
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

    // ============================== Histórico ==============================

    private fun historyCard() {
        val c = card("🕘", "Histórico de alterações")
        val all = try {
            log.recent(30)
        } catch (e: Exception) {
            emptyList()
        }
        if (all.isEmpty()) {
            c.addView(tv("Nada foi alterado ainda. Tudo que o Revive mudar aparece aqui, com a opção de restaurar o estado anterior.", 13.5f, pal.sub))
            return
        }
        val active = log.active()
        val lastSession = all.maxOf { it.session }
        c.addView(tv("${active.size} alteração(ões) ativa(s) · última sessão: ${fmtDate(lastSession)}", 13.5f, pal.sub))

        for (e in all.take(5)) c.addView(historyRow(e))
        if (all.size > 5) {
            val rest = LinearLayout(this)
            rest.orientation = LinearLayout.VERTICAL
            for (e in all.drop(5)) rest.addView(historyRow(e))
            c.addView(collapsible("Ver mais (${all.size - 5})  ▾", "Mostrar menos  ▴", rest))
        }
        if (active.isNotEmpty()) {
            c.addView(pill("Desfazer todas as alterações", false) {
                confirm("Desfazer ${active.size} alteração(ões)?", "O Revive confere o estado atual antes de restaurar e não sobrescreve algo que você mudou depois nas configurações do Android.", "Desfazer") {
                    restoreChanges(active)
                }
            })
            val last = active.filter { it.session == lastSession }
            if (last.isNotEmpty() && last.size < active.size) {
                c.addView(linkButton("Desfazer só a última sessão (${last.size})") { restoreChanges(last) })
            }
        }
    }

    private fun actionName(a: String): String = when (a) {
        "BG_RESTRICT" -> "Restrição de segundo plano"
        "ANIM_SCALE" -> "Escala de animações"
        "CACHE" -> "Limpeza de cache"
        "TRIM" -> "Manutenção do armazenamento"
        "COMPILE" -> "Otimização de compilação"
        else -> a
    }

    private fun stateText(action: String, state: String): String {
        if (action == "ANIM_SCALE") return state.substringBefore("|").replace('.', ',') + "x"
        return ops.human(state)
    }

    private fun historyRow(e: Change): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(14), dp(12), dp(14), dp(12))
        box.background = leaf(pal.tonal, 18, 8, (e.id % 2L) == 0L, false)
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(10)
        box.layoutParams = lp

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(tv(e.label, 14.5f, pal.text, true), LinearLayout.LayoutParams(0, wrapContent, 1f))
        val (chipText, chipColor) = when (e.status) {
            "ACTIVE" -> "Alterado" to pal.gold
            "RESTORED" -> "Restaurado" to pal.brand
            "CHANGED" -> "Mudou depois" to pal.sub
            "FAILED" -> "Falhou" to pal.coral
            else -> "Não reversível" to pal.sub
        }
        val chip = tv(chipText, 11.5f, chipColor, true)
        chip.setPadding(dp(10), dp(3), dp(10), dp(3))
        chip.background = rounded(pal.mix(pal.card, chipColor, 0.18f), 12)
        top.addView(chip)
        box.addView(top)

        box.addView(tv(actionName(e.action), 12.5f, pal.sub))
        if (e.reversible) {
            val now = if (e.status == "RESTORED") e.prev else e.applied
            box.addView(tv("Antes: ${stateText(e.action, e.prev)}  →  Agora: ${stateText(e.action, now)}", 12.5f, pal.text))
        } else {
            box.addView(tv(e.result, 12.5f, pal.text))
        }
        box.addView(tv(fmtDate(e.ts), 11.5f, pal.sub))
        if (e.reversible && e.status == "ACTIVE") {
            box.addView(smallPill("Restaurar estado anterior", pal.brand) { restoreChanges(listOf(e)) }, startLp(dp(6)))
        }
        return box
    }

    private fun startLp(top: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(wrapContent, wrapContent)
        lp.topMargin = top
        return lp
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
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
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

    private fun fmt(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

    private fun fmtDate(ms: Long): String = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(ms))

    // ============================== Componentes visuais ==============================

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun tv(text: String, sp: Float, color: Int, bold: Boolean = false, serif: Boolean = false): TextView {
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

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(radiusDp).toFloat()
        return g
    }

    /** Forma de "folha": cantos opostos grandes e os outros pequenos. */
    private fun leaf(color: Int, big: Int, small: Int, flip: Boolean, border: Boolean): GradientDrawable {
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

    private fun ripple(content: Drawable?, mask: Drawable): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(pal.ripple), content, mask)

    private fun animateIn(v: View) {
        if (!animateNow) return
        v.alpha = 0f
        v.translationY = dp(14).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(300).setStartDelay(animIdx * 70L).start()
        animIdx++
    }

    private fun card(icon: String? = null, title: String? = null, badge: String? = null): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(18), dp(16), dp(18), dp(18))
        c.background = leaf(pal.card, 30, 12, cardIdx % 2 == 1, true)
        cardIdx++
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

    private fun dot(color: Int): View {
        val v = View(this)
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        v.background = g
        return v
    }

    private fun counter(n: Int, label: String, color: Int): LinearLayout {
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

    private fun pill(text: String, primary: Boolean, onClick: () -> Unit): TextView {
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

    private fun smallPill(text: String, color: Int, onClick: () -> Unit): TextView {
        val t = tv(text, 12.5f, color, true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(12), dp(7), dp(12), dp(7))
        t.background = ripple(rounded(pal.mix(pal.card, color, 0.18f), 16), rounded(Color.WHITE, 16))
        t.isClickable = true
        t.isFocusable = true
        t.setOnClickListener { onClick() }
        return t
    }

    private fun linkButton(text: String, onClick: () -> Unit): TextView {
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

    /** Cabeçalho de seção com bolinha de cor e conteúdo recolhível. */
    private fun section(color: Int, title: String, count: Int, body: View): LinearLayout {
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

    private fun tile(icon: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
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
}
