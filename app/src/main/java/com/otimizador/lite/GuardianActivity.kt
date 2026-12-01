package com.otimizador.lite

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Guardião: observa o aparelho em tempo real (enquanto esta tela está aberta), explica o que encontra
 * e propõe correções. Nada é aplicado sem confirmação, e o efeito de cada correção é medido para ensinar o Brain.
 */
class GuardianActivity : BaseActivity() {

    private val brain by lazy { Brain(this) }
    private var monitor: Monitor? = null
    private var paused = false
    private var findings: List<Finding> = emptyList()
    private var lastSample: Sample? = null
    private var lastSig = ""
    private var shownOutcome: Outcome? = null
    private var lastSvcScan = 0L
    private var profiles: List<AppProfile>? = null
    private var profilesBusy = false
    private var hits: List<ServiceHit> = emptyList()

    private var liveRam: TextView? = null
    private var liveCpu: TextView? = null
    private var liveIo: TextView? = null
    private var liveTemp: TextView? = null
    private var spark1: SparkView? = null
    private var spark2: SparkView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupScreen()
    }

    override fun onResume() {
        super.onResume()
        loadProfiles()
        renderAll()
        if (!paused) startMonitor()
    }

    override fun onPause() {
        stopMonitor()
        super.onPause()
    }

    // ============================== Dados ==============================

    private fun loadProfiles() {
        if (profilesBusy || profiles != null) return
        profilesBusy = true
        Thread {
            val usage = if (hasUsageAccess()) loadUsage() else null
            val list = try {
                AppProfiler.analyze(this, usage)
            } catch (e: Throwable) {
                emptyList()
            }
            runOnUiThread {
                profiles = list
                profilesBusy = false
            }
        }.start()
    }

    private fun startMonitor() {
        if (monitor != null) return
        val m = Monitor(this) { s -> onSample(s) }
        monitor = m
        m.start()
    }

    private fun stopMonitor() {
        monitor?.stop()
        monitor = null
    }

    private fun animScale(): Float = listOf(
        Settings.Global.WINDOW_ANIMATION_SCALE,
        Settings.Global.TRANSITION_ANIMATION_SCALE,
        Settings.Global.ANIMATOR_DURATION_SCALE
    ).map { Settings.Global.getFloat(contentResolver, it, 1f) }.maxOrNull() ?: 1f

    private fun evaluateNow(): List<Finding> {
        val hist = monitor?.snapshot() ?: return emptyList()
        if (hist.isEmpty()) return emptyList()
        val restricted = try {
            log.active().filter { it.action == "BG_RESTRICT" }.map { it.pkg }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
        return try {
            brain.evaluate(hist, BrainInput(profiles, hits, animScale(), ShizukuShell.granted(), restricted))
        } catch (e: Throwable) {
            emptyList()
        }
    }

    /** Roda na thread do monitor, a cada ~4 s. */
    private fun onSample(s: Sample) {
        val p = profiles
        val now = System.currentTimeMillis()
        if (p != null && now - lastSvcScan > 60_000L) {
            lastSvcScan = now
            hits = try {
                ServiceScanner.scan(this, p)
            } catch (e: Throwable) {
                hits
            }
        }
        val fs = evaluateNow()
        runOnUiThread {
            lastSample = s
            applyFindings(fs)
        }
    }

    private fun applyFindings(fs: List<Finding>) {
        findings = fs
        for (m in brain.drainEvents()) toast(m)
        val sig = fs.joinToString("|") { it.id }
        if (sig != lastSig || brain.outcome !== shownOutcome) {
            lastSig = sig
            renderAll()
        } else {
            updateLive()
        }
    }

    private fun refreshFindings() {
        val fs = evaluateNow()
        findings = fs
        lastSig = fs.joinToString("|") { it.id }
        renderAll()
    }

    // ============================== Tela ==============================

    private fun renderAll() {
        val keepY = scroll.scrollY
        root.removeAllViews()
        animateNow = false
        cardIdx = 0
        liveRam = null
        liveCpu = null
        liveIo = null
        liveTemp = null
        spark1 = null
        spark2 = null
        shownOutcome = brain.outcome
        topBar("Guardião", "Observa o celular em tempo real. Nada é aplicado sem a sua confirmação.")
        liveCard()
        val o = brain.outcome
        if (o != null) outcomeCard(o)
        findingsSection()
        learningCard()
        scroll.post { scroll.scrollTo(0, keepY) }
    }

    private fun rowLp(left: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(wrapContent, wrapContent)
        lp.leftMargin = left
        lp.topMargin = dp(6)
        return lp
    }

    private fun liveCard() {
        val running = monitor != null
        val c = card("📡", "Ao vivo", if (running) "● Monitorando" else null)
        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.HORIZONTAL
        fun stat(label: String): TextView {
            val box = LinearLayout(this)
            box.orientation = LinearLayout.VERTICAL
            box.addView(tv(label, 10.5f, pal.sub, true))
            val v = tv("–", 17f, pal.text, bold = true, serif = true)
            box.addView(v)
            grid.addView(box, LinearLayout.LayoutParams(0, wrapContent, 1f))
            return v
        }
        liveRam = stat("MEMÓRIA")
        liveCpu = stat("PROCESSADOR")
        liveIo = stat("DISCO")
        liveTemp = stat("TEMP.")
        val glp = LinearLayout.LayoutParams(matchParent, wrapContent)
        glp.topMargin = dp(6)
        c.addView(grid, glp)

        c.addView(tv("Memória em uso", 11.5f, pal.sub))
        val s1 = SparkView(this)
        s1.lineColor = pal.brand
        s1.fillColor = pal.mix(pal.card, pal.brand, 0.22f)
        c.addView(s1, LinearLayout.LayoutParams(matchParent, dp(52)))
        c.addView(tv("Carga do processador", 11.5f, pal.sub))
        val s2 = SparkView(this)
        s2.lineColor = pal.gold
        s2.fillColor = pal.mix(pal.card, pal.gold, 0.22f)
        c.addView(s2, LinearLayout.LayoutParams(matchParent, dp(52)))
        spark1 = s1
        spark2 = s2

        if (lastSample == null) {
            c.addView(tv(if (running) "Coletando os primeiros dados…" else "Monitoramento pausado.", 12f, pal.sub))
        }
        if (!ShizukuShell.granted()) {
            c.addView(tv("Sem o Shizuku, o Guardião mede a carga mas não sabe qual app a causa e não aplica correções que mudam o sistema.", 12f, pal.gold))
        }
        c.addView(pill(if (running) "Pausar monitoramento" else "Retomar monitoramento", false) {
            if (running) {
                paused = true
                stopMonitor()
            } else {
                paused = false
                startMonitor()
            }
            renderAll()
        })
        c.addView(tv("O monitoramento roda só enquanto esta tela está aberta, para não gastar bateria.", 11.5f, pal.sub))
        updateLive()
    }

    private fun updateLive() {
        val s = lastSample ?: return
        liveRam?.text = "${s.ramPct}%"
        liveRam?.setTextColor(if (s.ramPct >= 90) pal.coral else if (s.ramPct >= 82) pal.gold else pal.text)
        val (label, color) = when {
            s.cpuRatio < 1.6f -> "Normal" to pal.text
            s.cpuRatio < 2.5f -> "Alta" to pal.gold
            else -> "Muito alta" to pal.coral
        }
        liveCpu?.text = label
        liveCpu?.setTextColor(color)
        liveIo?.text = if (s.ioMs > 0f) "${s.ioMs.toInt()} ms" else "–"
        liveTemp?.text = if (s.tempC > 0f) "${"%.0f".format(s.tempC)}°C" else "–"
        val h = monitor?.snapshot() ?: return
        spark1?.setValues(h.takeLast(40).map { it.ramPct / 100f })
        spark2?.setValues(h.takeLast(40).map { ((it.cpuRatio - 1f) / 3f).coerceIn(0f, 1f) })
    }

    private fun outcomeCard(o: Outcome) {
        val c = card("📈", "Efeito da última correção")
        c.addView(tv("${o.title}: ${o.text}", 13.5f, pal.text))
        if (o.measured) {
            c.addView(
                tv(
                    if (o.helped == true) "Medi uma melhora. Isso aumenta a confiança nesse tipo de sugestão." else "Não vi melhora clara. Vou confiar menos nesse tipo de sugestão.",
                    12.5f, pal.sub
                )
            )
            c.addView(linkButton("Ok") {
                brain.outcome = null
                renderAll()
            })
        } else {
            c.addView(tv("Ajudou?", 12.5f, pal.sub))
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.addView(smallPill("Ajudou", pal.brand) {
                brain.feedback(true)
                renderAll()
            }, rowLp(0))
            row.addView(smallPill("Não ajudou", pal.coral) {
                brain.feedback(false)
                renderAll()
            }, rowLp(dp(8)))
            c.addView(row)
        }
    }

    private fun findingsSection() {
        if (findings.isEmpty()) {
            val c = card("✦", "Tudo tranquilo")
            c.addView(
                tv(
                    if (monitor != null) "Estou de olho. Se algo começar a pesar, aviso aqui com o motivo e uma sugestão." else "O monitoramento está pausado.",
                    13.5f, pal.sub
                )
            )
        } else {
            for (f in findings) findingCard(f)
        }
        if (brain.hiddenCount > 0) {
            val t = tv("Aprendi que ${brain.hiddenCount} tipo(s) de sugestão não ajudam no seu aparelho e parei de mostrá-las.", 12f, pal.sub)
            t.setPadding(dp(4), dp(10), dp(4), 0)
            root.addView(t)
        }
    }

    private fun findingCard(f: Finding) {
        val c = card()
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val sevColor = if (f.severity >= 3) pal.coral else if (f.severity == 2) pal.gold else pal.brand
        val dlp = LinearLayout.LayoutParams(dp(10), dp(10))
        dlp.rightMargin = dp(10)
        head.addView(dot(sevColor), dlp)
        head.addView(tv(f.title, 16f, pal.text, bold = true, serif = true), LinearLayout.LayoutParams(0, wrapContent, 1f))
        val chip = tv("confiança ${f.confidence}%", 11f, pal.sub, true)
        chip.setPadding(dp(10), dp(3), dp(10), dp(3))
        chip.background = rounded(pal.tonal, 12)
        head.addView(chip)
        c.addView(head)

        val whyTitle = tv("Por que acho isso", 11f, pal.sub, true)
        whyTitle.setPadding(0, dp(8), 0, 0)
        c.addView(whyTitle)
        for (w in f.why) c.addView(tv("• $w", 12.5f, pal.text))

        val fx = f.fix ?: return
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(14), dp(10), dp(14), dp(10))
        box.background = leaf(pal.tonal, 18, 6, false, false)
        val blp = LinearLayout.LayoutParams(matchParent, wrapContent)
        blp.topMargin = dp(10)
        box.addView(tv(fx.title, 13.5f, pal.text, true))
        box.addView(tv(fx.detail, 12.5f, pal.sub))
        val tagColor = if (fx.tag == "Reversível") pal.brand else if (fx.tag == "Não reversível") pal.gold else pal.sub
        box.addView(tv(fx.tag, 11.5f, tagColor, true))
        c.addView(box, blp)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(smallPill(if (fx.kind == "INFO") "Entendi" else "Aplicar", pal.brand) { applyFix(f) }, rowLp(0))
        row.addView(smallPill("Agora não", pal.sub) {
            brain.snooze(f.id, 3_600_000L)
            refreshFindings()
        }, rowLp(dp(8)))
        row.addView(smallPill("Ignorar", pal.coral) {
            brain.dismiss(f)
            refreshFindings()
        }, rowLp(dp(8)))
        c.addView(row)
    }

    private fun learningCard() {
        val c = card("📚", "Aprendizado")
        val stats = brain.stats()
        if (stats.isEmpty()) {
            c.addView(tv("Ainda não aprendi nada sobre o seu aparelho. Cada correção que você aplicar, e o efeito medido depois, me ensina o que realmente ajuda.", 13f, pal.sub))
        } else {
            for ((name, helped, n) in stats) c.addView(metricLine(name, "ajudou $helped de $n", pal.sub))
        }
        c.addView(tv("Também aprendo o seu normal (uso típico de RAM e a melhor velocidade do disco) para não alarmar à toa.", 12f, pal.sub))
        if (stats.isNotEmpty()) {
            c.addView(linkButton("Zerar aprendizado") {
                confirm("Zerar o aprendizado?", "O Guardião esquece o que aprendeu sobre o seu aparelho.", "Zerar") {
                    brain.reset()
                    renderAll()
                }
            })
        }
    }

    // ============================== Correções (sempre com confirmação) ==============================

    private fun needShizuku(): Boolean {
        if (ShizukuShell.granted()) return false
        toast("Ative o Shizuku no Modo avançado da tela inicial.")
        return true
    }

    private fun applyFix(f: Finding) {
        val fx = f.fix ?: return
        val s = lastSample
        val note = "${fx.detail}\n\n${fx.tag}."
        when (fx.kind) {
            "INFO" -> {
                brain.snooze(f.id, 3_600_000L)
                refreshFindings()
            }
            "GOTO_CLEANER" -> startActivity(Intent(this, FilesActivity::class.java))
            "RESTRICT" -> if (!needShizuku()) {
                confirm(fx.title, "$note Dá para desfazer no Histórico.", "Aplicar") {
                    if (s != null) brain.markApplied(f, s)
                    restrictPkgs(fx.pkgs)
                }
            }
            "ANIM" -> if (!needShizuku()) {
                confirm(fx.title, "$note Dá para desfazer no Histórico.", "Aplicar") {
                    if (s != null) brain.markApplied(f, s)
                    setAnimations()
                }
            }
            "TRIM" -> if (!needShizuku()) {
                confirm(fx.title, note, "Aplicar") {
                    if (s != null) brain.markApplied(f, s)
                    trim()
                }
            }
        }
    }

    private fun restrictPkgs(pkgs: List<String>) {
        toast("Aplicando…")
        Thread {
            val session = System.currentTimeMillis()
            var ok = 0
            var skip = 0
            var fail = 0
            for (p in pkgs.take(40)) {
                val label = profiles?.firstOrNull { it.pkg == p }?.label ?: p
                val r = try {
                    ops.restrict(p, label, session)
                } catch (e: Throwable) {
                    "fail"
                }
                when (r) {
                    "ok" -> ok++
                    "skip" -> skip++
                    else -> fail++
                }
            }
            val msg = "$ok restrito(s), $skip já estava(m), $fail falha(s). Veja o Histórico."
            runOnUiThread {
                toast(msg)
                refreshFindings()
            }
        }.start()
    }

    private fun setAnimations() {
        toast("Aplicando…")
        Thread {
            val r = try {
                ops.setAnimations("0.5", System.currentTimeMillis())
            } catch (e: Throwable) {
                "fail"
            }
            val msg = when (r) {
                "ok" -> "Animações em 0,5x. Dá para desfazer no Histórico."
                "skip" -> "As animações já estavam em 0,5x."
                else -> "Não consegui alterar as animações."
            }
            runOnUiThread {
                toast(msg)
                refreshFindings()
            }
        }.start()
    }

    private fun trim() {
        toast("Iniciando a manutenção…")
        Thread {
            val ok = try {
                ShizukuShell.run("sm idle-maint run").first == 0
            } catch (e: Throwable) {
                false
            }
            log.add(
                System.currentTimeMillis(), "*", "Memória de armazenamento", "TRIM", "", "",
                if (ok) "Manutenção iniciada" else "Falhou", false, if (ok) "DONE" else "FAILED"
            )
            runOnUiThread {
                toast(if (ok) "Manutenção iniciada. Pode levar alguns minutos." else "Não consegui iniciar a manutenção.")
                refreshFindings()
            }
        }.start()
    }
}
