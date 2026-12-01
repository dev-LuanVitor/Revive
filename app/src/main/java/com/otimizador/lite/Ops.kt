package com.otimizador.lite

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import java.io.File
import kotlin.math.abs

/** Alterações reversíveis: guarda o estado anterior, confere o resultado e só restaura se nada mudou depois. */
class Ops(private val ctx: Context, private val log: ChangeLog) {

    companion object {
        /** Ações que só podem ser restauradas com o Shizuku conectado. */
        fun needsShell(action: String): Boolean =
            action == "BG_RESTRICT" || action == "ANIM_SCALE" || action == "BOOT_BLOCK"
    }

    private val okComp = Regex("^[A-Za-z0-9._\$]+$")

    private val okPkg = Regex("^[A-Za-z0-9._]+$")
    private val okMode = Regex("^[a-z]+$")

    fun human(state: String): String = when (state) {
        "allow" -> "Permitido"
        "ignore" -> "Restrito"
        "deny" -> "Bloqueado"
        "default" -> "Padrão"
        "foreground" -> "Só em primeiro plano"
        else -> state
    }

    private fun opState(pkg: String): String {
        val (_, out) = ShizukuShell.run("cmd appops get $pkg RUN_IN_BACKGROUND")
        val m = Regex("RUN_IN_BACKGROUND:\\s*(\\w+)").find(out)
        return m?.groupValues?.get(1)?.lowercase() ?: "default"
    }

    private fun animTriple(): List<Float> = listOf(
        Settings.Global.WINDOW_ANIMATION_SCALE,
        Settings.Global.TRANSITION_ANIMATION_SCALE,
        Settings.Global.ANIMATOR_DURATION_SCALE
    ).map { Settings.Global.getFloat(ctx.contentResolver, it, 1f) }

    /** Retorna "ok", "skip" (já estava assim) ou "fail". */
    fun restrict(pkg: String, label: String, session: Long): String {
        if (!okPkg.matches(pkg)) return "fail"
        val prev = opState(pkg)
        if (prev == "ignore") return "skip"
        ShizukuShell.run("cmd appops set $pkg RUN_IN_BACKGROUND ignore")
        val now = opState(pkg)
        val ok = now == "ignore"
        if (ok) log.replaceActive("BG_RESTRICT", pkg)
        log.add(
            session, pkg, label, "BG_RESTRICT", prev, "ignore",
            if (ok) "Confirmado" else "Não confirmado ($now)", true, if (ok) "ACTIVE" else "FAILED"
        )
        return if (ok) "ok" else "fail"
    }

    fun setAnimations(v: String, session: Long): String {
        val vf = v.toFloatOrNull() ?: return "fail"
        val before = animTriple()
        if (before.all { abs(it - vf) < 0.01f }) return "skip"
        val prev = before.joinToString("|")
        ShizukuShell.run(
            "settings put global window_animation_scale $v; " +
                "settings put global transition_animation_scale $v; " +
                "settings put global animator_duration_scale $v"
        )
        val ok = animTriple().all { abs(it - vf) < 0.01f }
        if (ok) log.replaceActive("ANIM_SCALE", "*")
        log.add(
            session, "*", "Animações do sistema", "ANIM_SCALE", prev, v,
            if (ok) "Confirmado" else "Não confirmado", true, if (ok) "ACTIVE" else "FAILED"
        )
        return if (ok) "ok" else "fail"
    }

    private fun compState(pkg: String, cls: String): Int = try {
        ctx.packageManager.getComponentEnabledSetting(ComponentName(pkg, cls))
    } catch (e: Exception) {
        -1
    }

    /** Desativa receptores de BOOT_COMPLETED do app (ele deixa de iniciar sozinho). Reversível. */
    fun blockBoot(pkg: String, label: String, comps: List<String>, session: Long): String {
        if (!okPkg.matches(pkg)) return "fail"
        val valid = comps.filter { okComp.matches(it) }.take(12)
        if (valid.isEmpty()) return "fail"
        if (valid.all { compState(pkg, it) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED }) return "skip"
        val prev = valid.joinToString(",") { "$it=${compState(pkg, it)}" }
        ShizukuShell.run(valid.joinToString("; ") { "pm disable '$pkg/$it'" })
        val ok = valid.all { compState(pkg, it) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED }
        if (ok) log.replaceActive("BOOT_BLOCK", pkg)
        log.add(
            session, pkg, label, "BOOT_BLOCK", prev, valid.joinToString(",") { "$it=2" },
            if (ok) "Confirmado" else "Não confirmado", true, if (ok) "ACTIVE" else "FAILED"
        )
        return if (ok) "ok" else "fail"
    }

    /** Restaura o estado anterior, mas só se o estado atual ainda for o que o Revive aplicou. */
    fun restore(c: Change): String {
        when (c.action) {
            "FILE_TRASH" -> {
                val dir = File(c.applied)
                if (!dir.isDirectory) {
                    log.setStatus(c.id, "PURGED")
                    return "${c.label}: a lixeira já foi esvaziada."
                }
                val (ok, skipped) = Trash.restore(dir)
                log.setStatus(c.id, "RESTORED")
                return "${c.label}: $ok restaurado(s)" +
                    (if (skipped > 0) ", $skipped pulado(s) (já existiam ou sumiram)." else ".")
            }
            "BOOT_BLOCK" -> {
                val pairs = c.prev.split(",").filter { it.contains("=") }
                val comps = pairs.map { it.substringBeforeLast("=") }
                if (!okPkg.matches(c.pkg) || comps.isEmpty() || comps.any { !okComp.matches(it) }) {
                    return "${c.label}: não consegui restaurar."
                }
                val allDisabled = comps.all { compState(c.pkg, it) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED }
                if (!allDisabled) {
                    log.setStatus(c.id, "CHANGED")
                    return "${c.label}: o estado mudou depois. Não alterei."
                }
                ShizukuShell.run(comps.joinToString("; ") { "pm enable '${c.pkg}/$it'" })
                log.setStatus(c.id, "RESTORED")
                return "${c.label}: início automático liberado."
            }
            "BG_RESTRICT" -> {
                if (!okPkg.matches(c.pkg) || !okMode.matches(c.prev)) return "${c.label}: não consegui restaurar."
                val cur = opState(c.pkg)
                if (cur != c.applied) {
                    log.setStatus(c.id, "CHANGED")
                    return "${c.label}: o estado mudou depois (agora: ${human(cur)}). Não alterei."
                }
                ShizukuShell.run("cmd appops set ${c.pkg} RUN_IN_BACKGROUND ${c.prev}")
                log.setStatus(c.id, "RESTORED")
                return "${c.label}: restaurado (${human(c.prev)})."
            }
            "ANIM_SCALE" -> {
                val vf = c.applied.toFloatOrNull() ?: return "Animações: não consegui restaurar."
                if (!animTriple().all { abs(it - vf) < 0.01f }) {
                    log.setStatus(c.id, "CHANGED")
                    return "Animações: você mudou depois. Não alterei."
                }
                val p = c.prev.split("|")
                if (p.size != 3 || p.any { it.toFloatOrNull() == null }) return "Animações: não consegui restaurar."
                ShizukuShell.run(
                    "settings put global window_animation_scale ${p[0]}; " +
                        "settings put global transition_animation_scale ${p[1]}; " +
                        "settings put global animator_duration_scale ${p[2]}"
                )
                log.setStatus(c.id, "RESTORED")
                return "Animações: restauradas."
            }
        }
        return "${c.label}: não reversível."
    }
}
