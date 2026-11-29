package com.otimizador.lite

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/** Ponte fina com o Shizuku: checa estado, pede permissão e roda comandos de shell (uid "shell"). */
object ShizukuShell {
    private const val REQUEST_CODE = 1001
    private var listener: Shizuku.OnRequestPermissionResultListener? = null

    fun running(): Boolean = try {
        Shizuku.pingBinder()
    } catch (e: Throwable) {
        false
    }

    fun granted(): Boolean = try {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) {
        false
    }

    fun requestPermission() {
        try {
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (e: Throwable) {
            // Shizuku indisponível: a interface continua mostrando as instruções.
        }
    }

    fun listen(onResult: () -> Unit) {
        val l = Shizuku.OnRequestPermissionResultListener { _, _ -> onResult() }
        listener = l
        try {
            Shizuku.addRequestPermissionResultListener(l)
        } catch (e: Throwable) {
        }
    }

    fun unlisten() {
        val l = listener ?: return
        try {
            Shizuku.removeRequestPermissionResultListener(l)
        } catch (e: Throwable) {
        }
        listener = null
    }

    /** Roda um comando de shell. Chamar fora da thread principal. Retorna (código de saída, saída). */
    fun run(cmd: String): Pair<Int, String> {
        // newProcess é privado nas versões recentes da API; a reflexão funciona nas duas situações.
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", "($cmd) 2>&1"), null, null) as Process
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        return code to out.trim()
    }
}
