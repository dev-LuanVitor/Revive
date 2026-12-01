package com.otimizador.lite

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.StatFs
import java.io.File
import java.io.FileOutputStream

class Sample(
    val ts: Long,
    val ramPct: Int,
    val availMb: Long,
    val lowMem: Boolean,
    val storagePct: Int,
    val tempC: Float,
    val battery: Int,
    val charging: Boolean,
    val thermal: Int,
    val cpuRatio: Float,   // 1,0 = melhor momento visto; acima disso o processador está disputado ou limitado
    val ioMs: Float,       // tempo para gravar e sincronizar 512 KB; -1 = ainda não medido
    val topCpu: List<Pair<String, Float>>
)

/** Coleta sinais do aparelho a cada poucos segundos, enquanto o Assistente está aberto. */
class Monitor(private val ctx: Context, private val onSample: (Sample) -> Unit) {

    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    @Volatile
    private var running = false
    private val history = ArrayList<Sample>()

    private var baseCpuNs = Long.MAX_VALUE
    private var sink = 0.0
    private var lastIoAt = 0L
    private var lastIoMs = -1f
    private var lastTopAt = 0L
    private var lastTop: List<Pair<String, Float>> = emptyList()

    fun snapshot(): List<Sample> = synchronized(history) { ArrayList(history) }

    fun start() {
        if (running) return
        running = true
        val t = HandlerThread("revive-monitor")
        t.start()
        thread = t
        val h = Handler(t.looper)
        handler = h
        h.post(object : Runnable {
            override fun run() {
                if (!running) return
                try {
                    val s = sample()
                    synchronized(history) {
                        history.add(s)
                        if (history.size > 90) history.removeAt(0)
                    }
                    onSample(s)
                } catch (e: Throwable) {
                }
                if (running) handler?.postDelayed(this, 4000)
            }
        })
    }

    fun stop() {
        running = false
        handler?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        thread = null
        handler = null
    }

    private fun sample(): Sample {
        val now = System.currentTimeMillis()
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val ramPct = (((mi.totalMem - mi.availMem) * 100) / mi.totalMem).toInt()

        val st = StatFs(Environment.getDataDirectory().path)
        val total = st.blockCountLong * st.blockSizeLong
        val stPct = (((total - st.availableBytes) * 100) / total).toInt()

        val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val l = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val sc = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = (bi?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val thermal = if (Build.VERSION.SDK_INT >= 29) {
            try {
                (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
            } catch (e: Exception) {
                0
            }
        } else {
            0
        }

        val cpu = probeCpu()
        if (now - lastIoAt > 30_000) {
            lastIoAt = now
            lastIoMs = probeIo()
        }
        if (ShizukuShell.granted() && now - lastTopAt > 15_000) {
            lastTopAt = now
            lastTop = topCpu()
        }
        return Sample(
            now, ramPct, mi.availMem / (1024 * 1024), mi.lowMemory, stPct,
            if (t > 0) t / 10f else -1f,
            if (l >= 0 && sc > 0) l * 100 / sc else -1,
            plugged, thermal, cpu, lastIoMs, lastTop
        )
    }

    /** Roda uma conta fixa e compara com o melhor tempo já visto: se o processador está disputado, o tempo sobe. */
    private fun probeCpu(): Float {
        val runs = LongArray(3)
        for (r in 0 until 3) {
            val t0 = System.nanoTime()
            var x = 1.0001
            for (i in 0 until 300_000) {
                x = x * 1.0000001 + 0.0000001
                if (x > 1e9) x = 1.0
            }
            sink = x
            runs[r] = System.nanoTime() - t0
        }
        runs.sort()
        val med = runs[1]
        if (med < baseCpuNs) baseCpuNs = med
        return med.toFloat() / baseCpuNs
    }

    /** Grava 512 KB e força a sincronização: mede a velocidade real da memória flash. */
    private fun probeIo(): Float {
        return try {
            val f = File(ctx.cacheDir, "probe.bin")
            val buf = ByteArray(512 * 1024) { (it * 31).toByte() }
            val t0 = System.nanoTime()
            FileOutputStream(f).use {
                it.write(buf)
                it.fd.sync()
            }
            val ms = (System.nanoTime() - t0) / 1_000_000f
            f.delete()
            ms
        } catch (e: Exception) {
            -1f
        }
    }

    private fun topCpu(): List<Pair<String, Float>> {
        return try {
            val (_, out) = ShizukuShell.run("dumpsys cpuinfo")
            Regex("""^\s*\+?([\d.]+)% (\d+)/([^:]+):""", RegexOption.MULTILINE)
                .findAll(out).take(6)
                .map { it.groupValues[3] to (it.groupValues[1].toFloatOrNull() ?: 0f) }
                .toList()
        } catch (e: Throwable) {
            emptyList()
        }
    }
}
