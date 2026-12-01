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
class MainActivity : BaseActivity() {




    internal var firstRender = true

    // Perfis de apps
    internal var profiles: List<AppProfile>? = null
    internal var profilesAt = 0L
    internal var profilesBusy = false
    internal var profilesWithUsage = false
    internal var restrictedPkgs: Set<String> = emptySet()

    // Painel de resultado do modo avançado
    internal var resTitle = ""
    internal var resBody = ""
    internal var resBusy = false
    internal var panelView: LinearLayout? = null
    internal var panelTitle: TextView? = null
    internal var panelBody: TextView? = null
    internal var panelSpin: ProgressBar? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupScreen()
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

    // ============================== Perfis (análise em segundo plano) ==============================

    internal fun ensureProfiles() {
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

    // ============================== Tela ==============================

    internal fun render() {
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

        toolsCards()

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

        val foot = tv("Revive v0.5", 11f, pal.sub)
        foot.gravity = Gravity.CENTER
        foot.setPadding(0, dp(20), 0, 0)
        root.addView(foot)

        scroll.post { scroll.scrollTo(0, keepY) }
    }


    internal fun toolsCards() {
        val g = card("🛡", "Guardião", "● Novo")
        g.addView(tv("Observa o celular em tempo real, descobre o que está causando lag e propõe correções. Nada acontece sem a sua aprovação.", 13.5f, pal.sub))
        g.addView(pill("Abrir Guardião", true) { startActivity(Intent(this, GuardianActivity::class.java)) })
        val c = card("🛠", "Ferramentas")
        tileRow(
            c,
            tile("📁", "Arquivos", "Limpeza profunda e espaço") { startActivity(Intent(this, FilesActivity::class.java)) },
            tile("📡", "Segundo plano", "Serviços desnecessários") { startActivity(Intent(this, BackgroundActivity::class.java)) }
        )
    }

    internal fun headerBar() {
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

    internal fun heroCard(score: Int, scoreColor: Int, status: String, advice: String) {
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

    internal fun animationsCard(anim: Float) {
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

    internal fun profilesCard() {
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

    internal fun profileSection(c: LinearLayout, color: Int, title: String, desc: String, apps: List<AppProfile>, kind: Profile) {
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

    internal fun profileRow(a: AppProfile): LinearLayout {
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

    internal fun evaluate(a: AppProfile) {
        val why = a.reasons.joinToString("\n") { "• $it" }
        confirm(
            "Restringir ${a.label}?",
            "Por que está em Atenção:\n$why\n\nRestringir pode atrasar notificações ou sincronização. É reversível pelo Histórico.",
            "Restringir"
        ) { restrictApps(listOf(a), false) }
    }

    // ============================== Modo avançado (Shizuku) ==============================

    internal fun shizukuCard(anim: Float) {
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

    internal fun applyResult() {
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

    internal fun showResult(title: String, body: String, busy: Boolean) {
        resTitle = title
        resBody = body
        resBusy = busy
        applyResult()
    }

    internal fun setAnimations(v: String) {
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

    internal fun restrictApps(list: List<AppProfile>, confirmFirst: Boolean) {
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

    internal fun runRestrict(list: List<AppProfile>) {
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

    internal fun restoreFor(pkg: String) {
        val c = log.active().firstOrNull { it.pkg == pkg && it.action == "BG_RESTRICT" }
        if (c == null) {
            toast("Nenhuma restrição ativa encontrada para este app.")
            return
        }
        restoreChanges(listOf(c))
    }

    internal fun restoreChanges(list: List<Change>) {
        if (list.any { Ops.needsShell(it.action) } && !ShizukuShell.granted()) {
            toast("Conecte o Shizuku para restaurar.")
            return
        }
        if (panelView != null) showResult("Restaurando…", "Aguarde…", true)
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
                if (panelView != null) showResult("Restauração concluída", text, false)
                toast(text)
                render()
            }
        }.start()
    }

    internal fun runShell(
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

    internal fun freeBytes(): Long = StatFs(Environment.getDataDirectory().path).availableBytes

    /** Lê "dumpsys cpuinfo" + "@@@" + "dumpsys meminfo" e mostra os 5 maiores consumidores de cada. */
    internal fun parseDiag(out: String): String {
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

    internal fun openShizuku() {
        try {
            val i = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    // ============================== Histórico ==============================

    internal fun historyCard() {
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

    internal fun actionName(a: String): String = when (a) {
        "BG_RESTRICT" -> "Restrição de segundo plano"
        "ANIM_SCALE" -> "Escala de animações"
        "CACHE" -> "Limpeza de cache"
        "TRIM" -> "Manutenção do armazenamento"
        "COMPILE" -> "Otimização de compilação"
        "FILE_TRASH" -> "Arquivos movidos para a lixeira"
        "FILE_DELETE" -> "Arquivos apagados de vez"
        "ORPHAN" -> "Sobras de apps desinstalados"
        "CACHE_EXT" -> "Cache de apps (pasta externa)"
        "BOOT_BLOCK" -> "Início automático bloqueado"
        else -> a
    }

    internal fun stateText(action: String, state: String): String {
        if (action == "ANIM_SCALE") return state.substringBefore("|").replace('.', ',') + "x"
        return ops.human(state)
    }

    internal fun historyRow(e: Change): LinearLayout {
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
            "PURGED" -> "Lixeira esvaziada" to pal.sub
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

    internal fun startLp(top: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(wrapContent, wrapContent)
        lp.topMargin = top
        return lp
    }

    // ============================== Dados ==============================

    internal fun animScaleMax(): Float {
        val cr = contentResolver
        return listOf(
            Settings.Global.WINDOW_ANIMATION_SCALE,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            Settings.Global.ANIMATOR_DURATION_SCALE
        ).map { Settings.Global.getFloat(cr, it, 1f) }.maxOrNull() ?: 1f
    }

    /** Retorna (temperatura em °C ou -1, nível da bateria em % ou -1). */
    internal fun batteryInfo(): Pair<Float, Int> {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val l = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val s = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (l >= 0 && s > 0) l * 100 / s else -1
        return (if (t > 0) t / 10f else -1f) to pct
    }
}
