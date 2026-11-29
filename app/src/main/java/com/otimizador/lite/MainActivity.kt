package com.otimizador.lite

import android.app.Activity
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.provider.Settings
import android.text.format.Formatter
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/**
 * Otimizador Lite v0.1
 * Sem AppCompat, sem Compose, sem bibliotecas: interface montada em código para ser leve.
 */
class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private val matchParent = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrapContent = ViewGroup.LayoutParams.WRAP_CONTENT
    private val grey = 0xFF666666.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(0xFFF2F4F7.toInt())
        scroll.addView(root)
        setContentView(scroll)
        ShizukuShell.listen { runOnUiThread { render() } }
    }

    override fun onDestroy() {
        ShizukuShell.unlisten()
        super.onDestroy()
    }

    // Atualiza ao voltar das telas de Ajustes.
    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        root.removeAllViews()
        shizukuOut = null
        idlePkgs = emptyList()
        root.addView(label("Otimizador Lite", 24f, true))
        root.addView(label("Diagnóstico e ajustes para deixar o celular mais fluido.", 14f, false, grey))
        storageCard()
        memoryCard()
        animationsCard()
        appsCard()
        shizukuCard()
    }

    // ---------- Cartões ----------

    private fun storageCard() {
        val c = card("Armazenamento")
        val st = StatFs(Environment.getDataDirectory().path)
        val total = st.blockCountLong * st.blockSizeLong
        val free = st.availableBytes
        val pct = (((total - free) * 100) / total).toInt()
        c.addView(label("Usado: ${fmt(total - free)} de ${fmt(total)} ($pct%)"))
        c.addView(bar(pct))
        val tip = if (pct >= 85) {
            "Pouco espaço livre deixa o celular lento. Tente liberar pelo menos 15%: apague vídeos, downloads e apps que você não usa."
        } else {
            "Espaço em bom nível."
        }
        c.addView(label(tip, 13f, false, grey))
        c.addView(button("Abrir armazenamento") { openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS) })
    }

    private fun memoryCard() {
        val c = card("Memória RAM")
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val pct = (((mi.totalMem - mi.availMem) * 100) / mi.totalMem).toInt()
        c.addView(label("Em uso: ${fmt(mi.totalMem - mi.availMem)} de ${fmt(mi.totalMem)} ($pct%)"))
        c.addView(bar(pct))
        val tip = if (mi.lowMemory) {
            "O sistema está com pouca memória agora. Feche apps que você não está usando."
        } else {
            "Dica: evite widgets e papéis de parede animados e limite apps em segundo plano."
        }
        c.addView(label(tip, 13f, false, grey))
    }

    private fun animationsCard() {
        val c = card("Fluidez (animações)")
        val cr = contentResolver
        val scales = listOf(
            Settings.Global.WINDOW_ANIMATION_SCALE,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            Settings.Global.ANIMATOR_DURATION_SCALE
        ).map { Settings.Global.getFloat(cr, it, 1f) }
        val max = scales.maxOrNull() ?: 1f
        c.addView(label("Escala de animação atual: ${"%.1f".format(max)}x"))
        if (max > 0.5f) {
            c.addView(label(
                "Reduzir para 0,5x ou desativar faz o celular parecer bem mais rápido.\n\n" +
                    "1) Ajustes > Sobre o telefone > toque 7 vezes em \"Número da versão\".\n" +
                    "2) Abra \"Opções do desenvolvedor\".\n" +
                    "3) Ajuste as 3 escalas de animação (janela, transição e duração) para 0,5x ou desativada.",
                13f, false, grey
            ))
        } else {
            c.addView(label("Animações já estão reduzidas. Ótimo!", 13f, false, grey))
        }
        c.addView(button("Abrir opções do desenvolvedor") {
            openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, null, Settings.ACTION_DEVICE_INFO_SETTINGS)
        })
    }

    private fun appsCard() {
        val c = card("Apps (últimos 7 dias)")
        if (!hasUsageAccess()) {
            c.addView(label(
                "Para ver quais apps você mais usa e quais estão parados, conceda o acesso de uso. Os dados ficam só no seu celular.",
                13f, false, grey
            ))
            c.addView(button("Conceder acesso de uso") { openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) })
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
        c.addView(label("Mais usados", 14f, true))
        if (used.isEmpty()) c.addView(label("Sem dados de uso ainda.", 13f, false, grey))
        for (a in used) {
            c.addView(appRow(pm.getApplicationLabel(a).toString(), fmtTime(usage[a.packageName] ?: 0L), a.packageName))
        }

        if (idle.isNotEmpty()) {
            c.addView(label("Sem uso nesta semana (${idle.size})", 14f, true))
            c.addView(label("Candidatos a desinstalar. Toque para abrir os detalhes do app.", 12f, false, grey))
            for (a in idle.take(10)) {
                c.addView(appRow(pm.getApplicationLabel(a).toString(), "Sem uso", a.packageName))
            }
        }
    }

    // ---------- Modo avançado (Shizuku) ----------

    private var shizukuOut: TextView? = null
    private var idlePkgs: List<String> = emptyList()

    private fun shizukuCard() {
        val c = card("Modo avançado (Shizuku)")
        if (!ShizukuShell.running()) {
            c.addView(label(
                "Com o Shizuku o app faz o que o Android normalmente bloqueia: limpar o cache de todos os apps, " +
                    "reduzir animações com um toque, otimizar apps e mostrar o que mais consome CPU e RAM.\n\n" +
                    "1) Instale o app Shizuku.\n" +
                    "2) Android 11 ou mais novo: inicie pelo Shizuku usando depuração sem fio.\n" +
                    "    Android 7 a 10: é preciso um computador com adb (a cada reinicialização) ou root.\n" +
                    "3) Volte aqui e conceda a permissão.",
                13f, false, grey
            ))
            c.addView(button("Abrir Shizuku") { openShizuku() })
            return
        }
        if (!ShizukuShell.granted()) {
            c.addView(label(
                "Shizuku ativo. Falta autorizar este app. Se o pedido não aparecer, abra o Shizuku e autorize o Otimizador Lite na lista de apps.",
                13f, false, grey
            ))
            c.addView(button("Conceder permissão") { ShizukuShell.requestPermission() })
            return
        }

        c.addView(label("Shizuku conectado. Escolha uma ação:", 13f, false, grey))
        c.addView(button("Acelerar animações (0,5x)") { setAnimations("0.5") })
        c.addView(button("Restaurar animações (1x)") { setAnimations("1") })
        c.addView(button("Limpar cache de todos os apps") {
            runShell("Limpando cache", "pm trim-caches 999G", true) { "Concluído." }
        })
        c.addView(button("Manutenção do armazenamento") {
            runShell("Manutenção do armazenamento", "sm idle-maint run") {
                "Iniciada. Pode levar alguns minutos com o celular parado e carregando."
            }
        })
        c.addView(label("A otimização abaixo pode levar vários minutos. Mantenha o app aberto.", 12f, false, grey))
        c.addView(button("Otimizar compilação dos apps") {
            runShell("Otimizando apps", "cmd package compile -m speed-profile -a") { "Concluído." }
        })
        c.addView(button("Diagnóstico: o que mais consome") {
            runShell("Diagnóstico", "dumpsys cpuinfo; echo @@@; dumpsys meminfo") { parseDiag(it) }
        })

        if (Build.VERSION.SDK_INT >= 26) {
            c.addView(label(
                "Atenção: apps que você não abriu em 7 dias (alarmes, bancos, mensageiros) podem deixar de notificar. É reversível.",
                12f, false, grey
            ))
            c.addView(button("Restringir apps parados (${idlePkgs.size})") { restrictIdle() })
            c.addView(button("Desfazer restrições") { undoRestrict() })
        } else {
            c.addView(label("Restringir apps em segundo plano exige Android 8 ou mais novo.", 12f, false, grey))
        }

        val out = label("", 12f, false, 0xFF1565C0.toInt())
        c.addView(out)
        shizukuOut = out
    }

    private fun setAnimations(v: String) {
        val cmd = "settings put global window_animation_scale $v; " +
            "settings put global transition_animation_scale $v; " +
            "settings put global animator_duration_scale $v"
        runShell("Ajustando animações", cmd) { "Pronto: animações em ${v}x." }
    }

    private fun safePkgs(list: List<String>): List<String> {
        val ok = Regex("^[A-Za-z0-9._]+$")
        return list.filter { ok.matches(it) }
    }

    private fun restrictIdle() {
        val pkgs = safePkgs(idlePkgs).take(30)
        if (pkgs.isEmpty()) {
            shizukuOut?.text = "Nenhum app parado encontrado. Conceda o acesso de uso no cartão de apps."
            return
        }
        val prefs = getSharedPreferences("o", MODE_PRIVATE)
        val old = prefs.getStringSet("restricted", emptySet()) ?: emptySet()
        prefs.edit().putStringSet("restricted", old + pkgs).apply()
        val cmd = pkgs.joinToString("; ") { "cmd appops set $it RUN_IN_BACKGROUND ignore; am force-stop $it" }
        runShell("Restringindo ${pkgs.size} apps", cmd) {
            "Pronto. Esses apps não rodam mais em segundo plano. Use \"Desfazer restrições\" para voltar ao normal."
        }
    }

    private fun undoRestrict() {
        val prefs = getSharedPreferences("o", MODE_PRIVATE)
        val pkgs = safePkgs((prefs.getStringSet("restricted", emptySet()) ?: emptySet()).toList())
        if (pkgs.isEmpty()) {
            shizukuOut?.text = "Nada para desfazer."
            return
        }
        prefs.edit().remove("restricted").apply()
        val cmd = pkgs.joinToString("; ") { "cmd appops set $it RUN_IN_BACKGROUND allow" }
        runShell("Desfazendo restrições", cmd) { "Restrições removidas." }
    }

    private fun runShell(title: String, cmd: String, showFreed: Boolean = false, format: (String) -> String = { it }) {
        shizukuOut?.text = "$title... aguarde"
        Thread {
            val before = freeBytes()
            val text = try {
                val (code, out) = ShizukuShell.run(cmd)
                if (code == 0) format(out) else "Erro ($code): ${out.take(300)}"
            } catch (e: Throwable) {
                "Falhou: ${e.message ?: e.javaClass.simpleName}"
            }
            val extra = if (showFreed) "\nEspaço liberado: ${fmt((freeBytes() - before).coerceAtLeast(0L))}" else ""
            runOnUiThread { shizukuOut?.text = "$title\n$text$extra" }
        }.start()
    }

    private fun freeBytes(): Long = StatFs(Environment.getDataDirectory().path).availableBytes

    /** Lê a saída de "dumpsys cpuinfo" + "@@@" + "dumpsys meminfo" e mostra os 5 maiores consumidores de cada. */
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

    // ---------- Ajudantes ----------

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
                // Sem tela de Ajustes disponível: nada a fazer.
            }
        }
    }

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

    private fun label(text: String, sp: Float = 14f, bold: Boolean = false, color: Int = 0xFF222222.toInt()): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        t.setPadding(0, dp(4), 0, dp(4))
        return t
    }

    private fun card(title: String): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(16), dp(12), dp(16), dp(12))
        val bg = GradientDrawable()
        bg.setColor(Color.WHITE)
        bg.cornerRadius = dp(14).toFloat()
        c.background = bg
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(12)
        root.addView(c, lp)
        c.addView(label(title, 17f, true, 0xFF1565C0.toInt()))
        return c
    }

    private fun bar(pct: Int): ProgressBar {
        val b = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        b.max = 100
        b.progress = pct
        return b
    }

    private fun button(text: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.setOnClickListener { onClick() }
        return b
    }

    private fun appRow(name: String, sub: String, pkg: String): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.VERTICAL
        r.setPadding(0, dp(6), 0, dp(6))
        r.addView(label(name, 14f, false))
        r.addView(label(sub, 12f, false, grey))
        r.setOnClickListener { openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg) }
        return r
    }
}
