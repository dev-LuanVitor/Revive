package com.otimizador.lite

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar

/**
 * Segundo plano: mostra quem inicia sozinho ao ligar e quem mantém serviços ativos,
 * e permite restringir o segundo plano ou bloquear o início automático. Tudo reversível e registrado no Histórico.
 */
class BackgroundActivity : BaseActivity() {

    private var profiles: List<AppProfile>? = null
    private var hits: List<ServiceHit> = emptyList()
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupScreen()
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        if (loading) return
        loading = true
        renderAll()
        Thread {
            val usage = if (hasUsageAccess()) loadUsage() else null
            val list = try {
                AppProfiler.analyze(this, usage)
            } catch (e: Throwable) {
                emptyList()
            }
            val h = try {
                ServiceScanner.scan(this, list)
            } catch (e: Throwable) {
                emptyList()
            }
            runOnUiThread {
                profiles = list
                hits = h
                loading = false
                renderAll()
            }
        }.start()
    }

    private fun renderAll() {
        val keepY = scroll.scrollY
        root.removeAllViews()
        animateNow = false
        cardIdx = 0
        topBar("Segundo plano", "Quem inicia sozinho e mantém serviços ativos")

        val intro = card("📡", "Como funciona")
        intro.addView(tv("O Revive procura apps que iniciam ao ligar o celular e apps que mantêm serviços ativos. Os sem uso recente são marcados como desnecessários. Apps essenciais (launcher, teclado, telefone, acessibilidade, segurança) nunca aparecem aqui.", 13f, pal.sub))
        if (!ShizukuShell.granted()) {
            intro.addView(tv("Sem o Shizuku, dá para ver quem inicia ao ligar, mas não restringir nem ver os serviços ativos agora. Ative o Shizuku no Modo avançado da tela inicial.", 12.5f, pal.gold))
        }
        if (!hasUsageAccess()) {
            intro.addView(tv("Conceda o acesso de uso para considerar o uso recente de cada app.", 12.5f, pal.gold))
            intro.addView(pill("Conceder acesso de uso", true) { openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) })
        }

        if (loading) {
            val c = card()
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val sp = ProgressBar(this)
            sp.indeterminateTintList = ColorStateList.valueOf(pal.brand)
            row.addView(sp, LinearLayout.LayoutParams(dp(20), dp(20)))
            val t = tv("Verificando apps e serviços…", 13.5f, pal.sub)
            t.setPadding(dp(10), 0, 0, 0)
            row.addView(t)
            c.addView(row)
            return
        }

        val active = try {
            log.active()
        } catch (e: Exception) {
            emptyList()
        }
        val restricted = active.filter { it.action == "BG_RESTRICT" }.map { it.pkg }.toSet()
        val blocked = active.filter { it.action == "BOOT_BLOCK" }.map { it.pkg }.toSet()

        val bad = hits.filter { it.unnecessary && it.app.pkg !in restricted && it.app.pkg !in blocked }
        val c = card("🎯", "Desnecessários")
        c.addView(
            tv(
                if (bad.isEmpty()) "Nada desnecessário no momento." else "${bad.size} app(s) iniciam serviços sem você usá-los.",
                13.5f, pal.sub
            )
        )
        for (h in bad.take(15)) c.addView(hitRow(h, restricted, blocked))
        val safeBad = bad.filter { it.app.profile == Profile.SAFE }
        if (safeBad.isNotEmpty() && ShizukuShell.granted()) {
            c.addView(pill("Restringir os ${safeBad.size} do perfil seguro", true) { confirmBatch(safeBad) })
            c.addView(tv("Apps do perfil avançado ficam de fora: toque em cada um para decidir.", 12f, pal.sub))
        }
        c.addView(pill("Verificar de novo", false) { load() })

        val boot = hits.filter { it.boot }
        if (boot.isNotEmpty()) {
            val g = card("🔌", "Iniciam ao ligar", "${boot.size}")
            val body = LinearLayout(this)
            body.orientation = LinearLayout.VERTICAL
            for (h in boot.take(30)) body.addView(hitRow(h, restricted, blocked))
            g.addView(collapsible("Mostrar lista  ▾", "Esconder lista  ▴", body))
        }
        val runningNow = hits.filter { it.running > 0 }
        if (runningNow.isNotEmpty()) {
            val g = card("⚙", "Serviços ativos agora", "${runningNow.size}")
            val body = LinearLayout(this)
            body.orientation = LinearLayout.VERTICAL
            for (h in runningNow.sortedByDescending { it.running }.take(30)) body.addView(hitRow(h, restricted, blocked))
            g.addView(collapsible("Mostrar lista  ▾", "Esconder lista  ▴", body))
        }

        val mine = hits.filter { it.app.pkg in restricted || it.app.pkg in blocked }
        if (mine.isNotEmpty()) {
            val g = card("↩", "Já controlados pelo Revive", "${mine.size}")
            for (h in mine) g.addView(hitRow(h, restricted, blocked))
        }
        scroll.post { scroll.scrollTo(0, keepY) }
    }

    private fun hitRow(h: ServiceHit, restricted: Set<String>, blocked: Set<String>): LinearLayout {
        val a = h.app
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(4), dp(8), dp(4), dp(8))
        r.background = ripple(null, rounded(Color.WHITE, 12))
        r.isClickable = true
        r.isFocusable = true
        r.setOnClickListener { options(h, restricted, blocked) }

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
        val status = ArrayList<String>()
        if (a.pkg in restricted) status.add("Segundo plano restrito")
        if (a.pkg in blocked) status.add("Início automático bloqueado")
        col.addView(tv((status + h.reasons).joinToString(" · "), 11.5f, pal.sub))
        r.addView(col, LinearLayout.LayoutParams(0, wrapContent, 1f))

        val tag = when (a.profile) {
            Profile.SAFE -> "Seguro" to pal.brand
            Profile.ADVANCED -> "Atenção" to pal.gold
            else -> "Incerto" to pal.sub
        }
        r.addView(smallPill(tag.first, tag.second) { options(h, restricted, blocked) })
        return r
    }

    private fun options(h: ServiceHit, restricted: Set<String>, blocked: Set<String>) {
        val a = h.app
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        if (a.profile != Profile.PROTECTED) {
            if (a.pkg in restricted) {
                labels.add("Restaurar segundo plano")
                actions.add { restoreOf(a.pkg, "BG_RESTRICT") }
            } else {
                labels.add("Restringir em segundo plano")
                actions.add { confirmRestrict(h) }
            }
            if (h.bootComps.isNotEmpty()) {
                if (a.pkg in blocked) {
                    labels.add("Liberar início automático")
                    actions.add { restoreOf(a.pkg, "BOOT_BLOCK") }
                } else {
                    labels.add("Bloquear início automático")
                    actions.add { confirmBlock(h) }
                }
            }
        }
        labels.add("Abrir detalhes do app")
        actions.add { openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, a.pkg) }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(a.label)
            .setItems(labels.toTypedArray()) { _, i -> actions[i]() }
            .show()
    }

    private fun needShizuku(): Boolean {
        if (ShizukuShell.granted()) return false
        toast("Ative o Shizuku no Modo avançado da tela inicial.")
        return true
    }

    private fun confirmRestrict(h: ServiceHit) {
        if (needShizuku()) return
        val why = h.reasons.joinToString("\n") { "• $it" }
        confirm(
            "Restringir ${h.app.label}?",
            "$why\n\nRestringir pode atrasar notificações ou sincronização. É reversível e fica no Histórico.",
            "Restringir"
        ) { runRestrict(listOf(h.app)) }
    }

    private fun confirmBatch(list: List<ServiceHit>) {
        if (needShizuku()) return
        confirm(
            "Restringir ${list.size} apps?",
            "Só apps do perfil seguro: pouco ou nenhum uso e sem sinais de que precisem rodar em segundo plano. Tudo fica registrado e dá para restaurar.",
            "Restringir"
        ) { runRestrict(list.take(40).map { it.app }) }
    }

    private fun confirmBlock(h: ServiceHit) {
        if (needShizuku()) return
        confirm(
            "Bloquear o início automático de ${h.app.label}?",
            "O app deixa de iniciar sozinho ao ligar o celular. Ele continua funcionando quando você o abre. É reversível e fica no Histórico.",
            "Bloquear"
        ) {
            toast("Bloqueando…")
            Thread {
                val r = try {
                    ops.blockBoot(h.app.pkg, h.app.label, h.bootComps, System.currentTimeMillis())
                } catch (e: Throwable) {
                    "fail"
                }
                val msg = when (r) {
                    "ok" -> "Início automático de ${h.app.label} bloqueado."
                    "skip" -> "Já estava bloqueado."
                    else -> "Não consegui bloquear."
                }
                runOnUiThread {
                    toast(msg)
                    renderAll()
                }
            }.start()
        }
    }

    private fun runRestrict(list: List<AppProfile>) {
        toast("Restringindo…")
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
            val msg = "$ok restrito(s), $skip já estava(m), $fail falha(s). Veja o Histórico."
            runOnUiThread {
                toast(msg)
                renderAll()
            }
        }.start()
    }

    private fun restoreOf(pkg: String, action: String) {
        if (needShizuku()) return
        val c = log.active().firstOrNull { it.pkg == pkg && it.action == action }
        if (c == null) {
            toast("Nenhuma alteração ativa encontrada.")
            return
        }
        Thread {
            val msg = try {
                ops.restore(c)
            } catch (e: Throwable) {
                "Falhou: ${e.message ?: "erro"}"
            }
            runOnUiThread {
                toast(msg)
                renderAll()
            }
        }.start()
    }
}
