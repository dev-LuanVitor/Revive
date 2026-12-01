package com.otimizador.lite

import android.content.Context

class Fix(val kind: String, val title: String, val detail: String, val tag: String, val pkgs: List<String> = emptyList())

class Finding(
    val id: String,
    val detector: String,
    val severity: Int, // 1 = dica, 2 = atenção, 3 = problema
    val title: String,
    val why: List<String>,
    val fix: Fix?,
    val confidence: Int
)

class BrainInput(
    val profiles: List<AppProfile>?,
    val hits: List<ServiceHit>,
    val anim: Float,
    val shizuku: Boolean,
    val restricted: Set<String>
)

class Outcome(val detector: String, val title: String, val text: String, val measured: Boolean, val helped: Boolean?)

/**
 * "Cérebro" do Assistente: detectores explicáveis + aprendizado online simples.
 * - Aprende o que é normal no SEU aparelho (média móvel de RAM, melhor velocidade de disco).
 * - Mede o efeito de cada correção aplicada e ajusta a confiança de cada detector.
 * - Para de mostrar tipos de sugestão que, na prática, não ajudam.
 * Nada é aplicado sozinho: toda correção passa pela confirmação do usuário.
 */
class Brain(private val ctx: Context) {

    private val prefs = ctx.getSharedPreferences("revive_ai", Context.MODE_PRIVATE)
    private val events = ArrayList<String>()

    private class Pending(val detector: String, val title: String, val at: Long, val before: Sample)

    private var pending: Pending? = null
    private var emaRam = -1f
    private var baseIo = prefs.getFloat("base_io", -1f)

    @Volatile
    var outcome: Outcome? = null

    @Volatile
    var hiddenCount = 0

    val names = linkedMapOf(
        "MEM" to "Memória",
        "STORAGE" to "Armazenamento",
        "IO" to "Velocidade do disco",
        "CPU" to "Processador",
        "THERMAL" to "Temperatura",
        "ANIM" to "Animações",
        "SVC" to "Serviços em segundo plano"
    )

    @Synchronized
    fun weight(d: String): Float {
        val n = prefs.getInt("n_$d", 0)
        val h = prefs.getInt("h_$d", 0)
        return (h + 2f) / (n + 4f)
    }

    @Synchronized
    fun record(d: String, helped: Boolean) {
        val n = prefs.getInt("n_$d", 0) + 1
        val h = prefs.getInt("h_$d", 0) + if (helped) 1 else 0
        prefs.edit().putInt("n_$d", n).putInt("h_$d", h).apply()
    }

    @Synchronized
    fun snooze(id: String, ms: Long) {
        prefs.edit().putLong("sn_$id", System.currentTimeMillis() + ms).apply()
    }

    fun dismiss(f: Finding) {
        snooze(f.id, 24L * 3600 * 1000)
        record(f.detector, false)
    }

    @Synchronized
    fun markApplied(f: Finding, s: Sample) {
        pending = Pending(f.detector, f.title, System.currentTimeMillis(), s)
        snooze(f.id, 30L * 60 * 1000)
        outcome = null
    }

    @Synchronized
    fun feedback(helped: Boolean) {
        val o = outcome ?: return
        if (!o.measured) record(o.detector, helped)
        outcome = null
    }

    @Synchronized
    fun drainEvents(): List<String> {
        val l = ArrayList(events)
        events.clear()
        return l
    }

    @Synchronized
    fun stats(): List<Triple<String, Int, Int>> {
        val out = ArrayList<Triple<String, Int, Int>>()
        for ((k, v) in names) {
            val n = prefs.getInt("n_$k", 0)
            if (n > 0) out.add(Triple(v, prefs.getInt("h_$k", 0), n))
        }
        return out
    }

    @Synchronized
    fun reset() {
        prefs.edit().clear().apply()
        baseIo = -1f
        emaRam = -1f
        outcome = null
        pending = null
    }

    private fun f1(x: Float) = "%.1f".format(x)

    private fun checkOutcome(cur: Sample) {
        val p = pending ?: return
        if (cur.ts - p.at < 60_000L) return
        pending = null
        val b = p.before
        var text = "Sem métrica automática para este caso. Me diga se ajudou."
        var helped: Boolean? = null
        when (p.detector) {
            "MEM", "SVC" -> {
                helped = (b.ramPct - cur.ramPct >= 3) || (b.lowMem && !cur.lowMem)
                text = "RAM ${b.ramPct}% → ${cur.ramPct}%"
            }
            "CPU" -> {
                helped = b.cpuRatio - cur.cpuRatio >= 0.4f
                text = "Carga do processador ${f1(b.cpuRatio)}x → ${f1(cur.cpuRatio)}x"
            }
            "STORAGE" -> {
                helped = b.storagePct - cur.storagePct >= 1
                text = "Armazenamento ${b.storagePct}% → ${cur.storagePct}%"
            }
            "IO" -> if (b.ioMs > 0f && cur.ioMs > 0f) {
                helped = cur.ioMs <= b.ioMs * 0.8f
                text = "Gravação de 512 KB ${b.ioMs.toInt()} ms → ${cur.ioMs.toInt()} ms"
            }
        }
        if (helped != null) {
            record(p.detector, helped)
            outcome = Outcome(p.detector, p.title, text, true, helped)
            events.add("Efeito medido: $text (" + (if (helped) "ajudou" else "sem efeito claro") + ").")
        } else {
            outcome = Outcome(p.detector, p.title, text, false, null)
        }
    }

    @Synchronized
    fun evaluate(hist: List<Sample>, inp: BrainInput): List<Finding> {
        if (hist.isEmpty()) return emptyList()
        val cur = hist.last()
        val last = hist.takeLast(5)
        checkOutcome(cur)

        emaRam = if (emaRam < 0f) cur.ramPct.toFloat() else emaRam * 0.98f + cur.ramPct * 0.02f
        if (cur.ioMs > 0f && (baseIo < 0f || cur.ioMs < baseIo)) {
            baseIo = cur.ioMs
            prefs.edit().putFloat("base_io", baseIo).apply()
        }

        val avgRam = last.map { it.ramPct }.average().toFloat()
        val lowCount = last.count { it.lowMem }
        val avgCpu = last.map { it.cpuRatio }.average().toFloat()
        val cpuHigh = hist.size >= 4 && avgCpu >= 2.2f && last.count { it.cpuRatio >= 1.8f } >= 3
        val ioSlow = cur.ioMs > 0f && baseIo > 0f && cur.ioMs >= baseIo * 2.5f && cur.ioMs >= 40f
        val candidates = inp.hits.filter {
            it.unnecessary && it.app.profile == Profile.SAFE && it.app.pkg !in inp.restricted
        }
        val raw = ArrayList<Finding>()

        // ---- Memória ----
        val thr = maxOf(88f, emaRam + 8f)
        if (avgRam >= thr || lowCount >= 2) {
            val why = ArrayList<String>()
            why.add("RAM em uso: ${avgRam.toInt()}% (média dos últimos 20 s)")
            why.add("O normal no seu aparelho é por volta de ${emaRam.toInt()}%")
            if (lowCount >= 2) why.add("O sistema sinalizou pouca memória")
            val conf = (55f + maxOf(0f, (avgRam - thr) * 3f) + lowCount * 8f).toInt().coerceIn(40, 95)
            val fix = if (inp.shizuku && candidates.isNotEmpty()) {
                why.add("${candidates.size} app(s) seguros mantêm serviços ativos sem uso recente")
                Fix(
                    "RESTRICT", "Restringir ${candidates.size} app(s) em segundo plano",
                    candidates.take(8).joinToString(", ") { it.app.label }, "Reversível",
                    candidates.take(12).map { it.app.pkg }
                )
            } else {
                Fix("INFO", "Feche apps que você não usa", "Deslize para fechar os que ficaram abertos e evite widgets e papéis de parede animados.", "Sem alteração")
            }
            raw.add(Finding("MEM", "MEM", 3, "Memória sob pressão", why, fix, conf))
        }

        // ---- Armazenamento ----
        if (cur.storagePct >= 88) {
            raw.add(
                Finding(
                    "STORAGE", "STORAGE", 2, "Armazenamento quase cheio",
                    listOf("${cur.storagePct}% usado", "Pouco espaço livre deixa o sistema e os apps mais lentos"),
                    Fix("GOTO_CLEANER", "Abrir Arquivos", "Só abre a tela Arquivos. Nada é apagado sem você revisar.", "Sem alteração"),
                    (55 + (cur.storagePct - 88) * 4).coerceIn(40, 95)
                )
            )
        }

        // ---- Velocidade do disco ----
        if (ioSlow) {
            val why = ArrayList<String>()
            why.add("Gravar 512 KB levou ${cur.ioMs.toInt()} ms; seu melhor foi ${baseIo.toInt()} ms")
            if (cur.storagePct >= 80) why.add("Com ${cur.storagePct}% cheio, a memória flash fica mais lenta")
            val fix = if (inp.shizuku) {
                Fix("TRIM", "Rodar a manutenção do armazenamento", "Executa o trim da memória flash. Seguro, mas não é reversível.", "Não reversível")
            } else {
                Fix("GOTO_CLEANER", "Abrir Arquivos", "Liberar espaço ajuda a memória flash a voltar à velocidade normal.", "Sem alteração")
            }
            raw.add(Finding("IO", "IO", 2, "Disco mais lento que o normal", why, fix, (50 + minOf(30f, (cur.ioMs / baseIo - 2.5f) * 10f)).toInt()))
        }

        // ---- Processador ----
        if (cpuHigh) {
            val hog = cur.topCpu.firstOrNull { (p, pct) ->
                pct >= 25f && p != ctx.packageName && inp.profiles?.any { it.pkg == p } == true
            }
            val prof = if (hog != null) inp.profiles?.firstOrNull { it.pkg == hog.first } else null
            val why = ArrayList<String>()
            why.add("O processador está ${f1(avgCpu)}x mais lento que no seu melhor momento")
            val baseConf = 50f + minOf(35f, (avgCpu - 2.2f) * 15f)
            if (hog != null && prof != null && prof.profile != Profile.PROTECTED && prof.pkg !in inp.restricted) {
                why.add("${prof.label} usou ${hog.second.toInt()}% de CPU")
                raw.add(
                    Finding(
                        "CPU:${prof.pkg}", "CPU", 3, "${prof.label} está pesando no processador", why,
                        Fix("RESTRICT", "Restringir ${prof.label} em segundo plano", "Impede que o app trabalhe quando você não o está usando.", "Reversível", listOf(prof.pkg)),
                        (baseConf + 10f).toInt()
                    )
                )
            } else {
                val fix = if (hog != null) {
                    why.add("${hog.first} usou ${hog.second.toInt()}% de CPU (app protegido ou do sistema)")
                    Fix("INFO", "Nenhuma ação automática", "Esse processo é essencial. Se o problema continuar, reinicie o aparelho.", "Sem alteração")
                } else if (!inp.shizuku) {
                    Fix("INFO", "Ative o Shizuku para identificar o app", "Sem ele, o Revive mede a carga mas não sabe quem a causa.", "Sem alteração")
                } else {
                    Fix("INFO", "Aguarde e observe", "Nenhum app isolado se destaca. Pode ser um pico temporário.", "Sem alteração")
                }
                raw.add(Finding("CPU", "CPU", 2, "Processador sobrecarregado", why, fix, baseConf.toInt()))
            }
        }

        // ---- Temperatura ----
        if (cur.tempC >= 42f || cur.thermal >= 2) {
            val why = ArrayList<String>()
            if (cur.tempC > 0f) why.add("Bateria a ${"%.0f".format(cur.tempC)} °C")
            if (cur.thermal >= 2) why.add("O Android sinalizou limitação térmica")
            why.add("Quando esquenta, o processador reduz a velocidade sozinho")
            raw.add(
                Finding(
                    "THERMAL", "THERMAL", 2, "Aparelho quente", why,
                    Fix("INFO", "Deixe esfriar", "Tire a capa, evite carregar jogando e saia de lugares quentes.", "Sem alteração"),
                    (60f + maxOf(0f, cur.tempC - 42f) * 5f).toInt().coerceIn(50, 95)
                )
            )
        }

        // ---- Animações ----
        if (inp.anim > 0.5f && (cpuHigh || avgRam >= 80f || ioSlow)) {
            val why = ArrayList<String>()
            why.add("Escala de animação em ${f1(inp.anim)}x")
            why.add("O aparelho está sob carga, e animações longas pioram a sensação de lentidão")
            val fix = if (inp.shizuku) {
                Fix("ANIM", "Reduzir animações para 0,5x", "Muda as 3 escalas de animação do sistema.", "Reversível")
            } else {
                Fix("INFO", "Reduza as animações", "Opções do desenvolvedor > escalas de animação > 0,5x.", "Sem alteração")
            }
            raw.add(Finding("ANIM", "ANIM", 1, "Animações deixam tudo mais lento", why, fix, 50))
        }

        // ---- Serviços desnecessários ----
        if (candidates.size >= 3) {
            val why = ArrayList<String>()
            why.add("${candidates.size} apps seguros iniciam serviços sem você usá-los há dias")
            why.add(candidates.take(4).joinToString(", ") { it.app.label })
            raw.add(
                Finding(
                    "SVC", "SVC", 1, "Apps com serviços desnecessários", why,
                    if (inp.shizuku) {
                        Fix(
                            "RESTRICT", "Restringir ${minOf(candidates.size, 12)} app(s) em segundo plano",
                            candidates.take(8).joinToString(", ") { it.app.label }, "Reversível",
                            candidates.take(12).map { it.app.pkg }
                        )
                    } else {
                        Fix("INFO", "Ative o Shizuku para restringir", "Sem ele, o Revive só consegue listar esses apps. Veja a tela Segundo plano.", "Sem alteração")
                    },
                    (50 + minOf(30, candidates.size * 4))
                )
            )
        }

        // ---- Filtro por aprendizado e silenciamento ----
        val now = System.currentTimeMillis()
        val out = ArrayList<Finding>()
        var hidden = 0
        for (f in raw) {
            if (now < prefs.getLong("sn_${f.id}", 0L)) continue
            val n = prefs.getInt("n_${f.detector}", 0)
            val w = weight(f.detector)
            if (n >= 4 && w < 0.3f) {
                hidden++
                continue
            }
            val conf = (f.confidence * (0.6f + 0.8f * w)).toInt().coerceIn(5, 99)
            out.add(Finding(f.id, f.detector, f.severity, f.title, f.why, f.fix, conf))
        }
        hiddenCount = hidden
        out.sortByDescending { it.severity * 100 + it.confidence }
        return out
    }
}
