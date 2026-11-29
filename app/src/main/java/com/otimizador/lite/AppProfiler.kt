package com.otimizador.lite

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

enum class Profile { SAFE, ADVANCED, PROTECTED, UNKNOWN }

class AppProfile(
    val pkg: String,
    val label: String,
    val profile: Profile,
    val reasons: List<String>,
    val usageMs: Long // -1 = sem dados de uso
)

/**
 * Classifica apps pela FUNÇÃO (launcher, teclado, telefone, acessibilidade, administrador),
 * pelas permissões e serviços declarados e pelo uso recente. O nome do pacote nunca decide sozinho
 * (só uma pequena lista de serviços essenciais do Google serve de rede de segurança extra).
 * Na dúvida, o app vira "desconhecido" e nada é restringido automaticamente.
 */
object AppProfiler {

    fun analyze(ctx: Context, usage: Map<String, Long>?): List<AppProfile> {
        val pm = ctx.packageManager
        val protectedMap = protectedMap(ctx)
        val launchable = HashSet<String>()
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        for (r in pm.queryIntentActivities(launcherIntent, 0)) {
            r.activityInfo?.packageName?.let { launchable.add(it) }
        }

        val out = ArrayList<AppProfile>()
        for (a in pm.getInstalledApplications(0)) {
            val pkg = a.packageName
            if (pkg == ctx.packageName) continue
            val isSystem = (a.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val updatedSystem = (a.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val canLaunch = pkg in launchable
            val label = try {
                pm.getApplicationLabel(a).toString()
            } catch (e: Exception) {
                pkg
            }
            val used = usage?.get(pkg) ?: if (usage == null) -1L else 0L

            val why = protectedMap[pkg]
            if (why != null) {
                out.add(AppProfile(pkg, label, Profile.PROTECTED, listOf(why), used))
                continue
            }
            if ((a.flags and ApplicationInfo.FLAG_PERSISTENT) != 0) {
                out.add(AppProfile(pkg, label, Profile.PROTECTED, listOf("Processo persistente do sistema"), used))
                continue
            }
            if (isSystem && !updatedSystem) {
                if (canLaunch) out.add(AppProfile(pkg, label, Profile.PROTECTED, listOf("App do sistema"), used))
                continue // componentes do sistema sem ícone não aparecem
            }
            if (!canLaunch) {
                out.add(AppProfile(pkg, label, Profile.UNKNOWN, listOf("Sem ícone na tela inicial (pode ser um serviço)"), used))
                continue
            }
            out.add(classifyUserApp(pm, a, label, used, usage != null))
        }
        return out
    }

    private fun classifyUserApp(
        pm: PackageManager, a: ApplicationInfo, label: String, used: Long, hasUsage: Boolean
    ): AppProfile {
        val pkg = a.packageName
        val info = try {
            pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        } catch (e: Exception) {
            null
        } ?: return AppProfile(pkg, label, Profile.UNKNOWN, listOf("Não consegui ler os dados do app"), used)

        val perms = info.requestedPermissions?.toSet() ?: emptySet()
        fun has(p: String) = ("android.permission.$p") in perms

        var need = 0
        val why = ArrayList<String>()
        if (has("FOREGROUND_SERVICE")) {
            need += 2
            why.add("Pode manter serviços ativos")
        }
        if (has("SCHEDULE_EXACT_ALARM") || has("USE_EXACT_ALARM")) {
            need += 3
            why.add("Usa alarmes precisos")
        }
        if (has("RECEIVE_BOOT_COMPLETED")) need += 1
        if (has("POST_NOTIFICATIONS")) need += 1

        val push = try {
            pm.queryIntentServices(Intent("com.google.firebase.MESSAGING_EVENT").setPackage(pkg), 0).isNotEmpty()
        } catch (e: Exception) {
            false
        }
        if (push) {
            need += 2
            why.add("Recebe notificações push")
        }

        var knownCategory = false
        if (Build.VERSION.SDK_INT >= 26) {
            when (a.category) {
                ApplicationInfo.CATEGORY_GAME -> {
                    need -= 2
                    why.add("Jogo")
                    knownCategory = true
                }
                ApplicationInfo.CATEGORY_SOCIAL -> {
                    need += 2
                    why.add("Rede social ou mensagens")
                    knownCategory = true
                }
                ApplicationInfo.CATEGORY_AUDIO -> {
                    need += 2
                    why.add("Toca áudio em segundo plano")
                    knownCategory = true
                }
                ApplicationInfo.CATEGORY_NEWS, ApplicationInfo.CATEGORY_PRODUCTIVITY -> {
                    need += 1
                    knownCategory = true
                }
                ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_IMAGE, ApplicationInfo.CATEGORY_MAPS -> {
                    knownCategory = true
                }
            }
        }

        if (perms.isEmpty() && !knownCategory && need == 0) {
            return AppProfile(pkg, label, Profile.UNKNOWN, listOf("Poucas informações para classificar"), used)
        }

        val minutes = if (used < 0) -1L else used / 60000
        val usageNote = when {
            used < 0 -> null
            minutes < 1 -> "Sem uso nos últimos 7 dias"
            else -> "Uso em 7 dias: $minutes min"
        }
        val reasons = ArrayList<String>()
        if (usageNote != null) reasons.add(usageNote)
        reasons.addAll(why)

        val profile = when {
            !hasUsage -> {
                if (need >= 2) Profile.ADVANCED else Profile.UNKNOWN
            }
            need >= 3 -> Profile.ADVANCED
            minutes >= 30 -> Profile.ADVANCED
            need >= 2 -> Profile.ADVANCED
            need <= 1 && minutes < 10 -> Profile.SAFE
            else -> Profile.ADVANCED
        }
        if (!hasUsage && profile == Profile.UNKNOWN) reasons.add("Conceda o acesso de uso para analisar")
        return AppProfile(pkg, label, profile, reasons.take(3), used)
    }

    /** Apps essenciais, identificados pela função que exercem no aparelho. */
    private fun protectedMap(ctx: Context): Map<String, String> {
        val pm = ctx.packageManager
        val m = HashMap<String, String>()
        fun add(pkg: String?, why: String) {
            if (!pkg.isNullOrEmpty() && !m.containsKey(pkg)) m[pkg] = why
        }

        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            for (r in pm.queryIntentActivities(home, 0)) add(r.activityInfo?.packageName, "Tela inicial (launcher)")
        } catch (e: Exception) {
        }
        try {
            val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            for (i in imm.enabledInputMethodList) add(i.packageName, "Teclado ativo")
        } catch (e: Exception) {
        }
        try {
            val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            add(tm.defaultDialerPackage, "Telefone")
        } catch (e: Exception) {
        }
        try {
            add(Telephony.Sms.getDefaultSmsPackage(ctx), "SMS padrão")
        } catch (e: Exception) {
        }
        try {
            val acc = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            acc?.split(":")?.forEach { add(it.substringBefore("/"), "Serviço de acessibilidade ativo") }
        } catch (e: Exception) {
        }
        try {
            val nl = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
            nl?.split(":")?.forEach { add(it.substringBefore("/"), "Lê suas notificações (ex.: relógio)") }
        } catch (e: Exception) {
        }
        try {
            val dpm = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            dpm.activeAdmins?.forEach { add(it.packageName, "Administrador do dispositivo (segurança)") }
        } catch (e: Exception) {
        }
        for (p in listOf("com.google.android.gms", "com.android.vending", "com.google.android.gsf")) {
            add(p, "Serviços essenciais do Google")
        }
        return m
    }
}
