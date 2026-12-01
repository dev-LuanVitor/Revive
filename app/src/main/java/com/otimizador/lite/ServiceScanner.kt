package com.otimizador.lite

import android.content.Context
import android.content.Intent

class ServiceHit(
    val app: AppProfile,
    val boot: Boolean,
    val bootComps: List<String>, // classes dos receptores de BOOT_COMPLETED (para bloquear o início automático)
    val running: Int,
    val foreground: Int,
    val reasons: List<String>,
    val unnecessary: Boolean
)

/** Descobre apps que iniciam sozinhos e mantêm serviços ativos sem necessidade. */
object ServiceScanner {

    private fun bootComponents(ctx: Context): Map<String, List<String>> {
        val m = HashMap<String, ArrayList<String>>()
        try {
            for (r in ctx.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED), 0)) {
                val ai = r.activityInfo ?: continue
                m.getOrPut(ai.packageName) { ArrayList() }.add(ai.name)
            }
        } catch (e: Exception) {
        }
        return m
    }

    /** pacote -> (serviços ativos, em primeiro plano). Precisa do Shizuku. */
    private fun running(): Map<String, Pair<Int, Int>>? {
        if (!ShizukuShell.granted()) return null
        return try {
            val (_, out) = ShizukuShell.run("dumpsys activity services")
            val rec = Regex("ServiceRecord\\{[0-9a-f]+ u\\d+ ([A-Za-z0-9_.]+)/")
            val total = HashMap<String, Int>()
            val fg = HashMap<String, Int>()
            var cur: String? = null
            for (raw in out.lineSequence()) {
                val line = raw.trimStart()
                if (line.startsWith("* ServiceRecord{")) {
                    cur = rec.find(line)?.groupValues?.get(1)
                    val c = cur
                    if (c != null) total[c] = (total[c] ?: 0) + 1
                } else {
                    val c = cur
                    if (c != null && line.contains("isForeground=true")) fg[c] = (fg[c] ?: 0) + 1
                }
            }
            total.mapValues { (k, v) -> v to (fg[k] ?: 0) }
        } catch (e: Throwable) {
            null
        }
    }

    fun scan(ctx: Context, profiles: List<AppProfile>): List<ServiceHit> {
        val boot = bootComponents(ctx)
        val run = running()
        val hits = ArrayList<ServiceHit>()
        for (a in profiles) {
            if (a.profile == Profile.PROTECTED) continue
            val comps = boot[a.pkg] ?: emptyList()
            val isBoot = comps.isNotEmpty()
            val pair = run?.get(a.pkg)
            val n = pair?.first ?: 0
            val fg = pair?.second ?: 0
            if (!isBoot && n == 0) continue
            val unused = a.usageMs in 0L..(5L * 60000)
            val why = ArrayList<String>()
            if (isBoot) why.add("Inicia sozinho ao ligar o celular")
            if (n > 0) why.add("$n serviço(s) ativo(s) agora" + if (fg > 0) " ($fg em primeiro plano)" else "")
            if (unused) why.add("Sem uso nos últimos 7 dias")
            val unnecessary = (unused && (n > 0 || isBoot)) || (a.profile == Profile.SAFE && n >= 3)
            hits.add(ServiceHit(a, isBoot, comps, n, fg, why, unnecessary))
        }
        hits.sortWith(compareByDescending<ServiceHit> { it.unnecessary }.thenByDescending { it.running })
        return hits
    }
}
