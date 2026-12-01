package com.otimizador.lite

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.view.Gravity
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File

/** Gerenciador de arquivos: limpeza profunda, arquivos grandes, análise de pastas e espaço por app. */
class FilesActivity : BaseActivity() {

    private var tab = 0
    private var body: LinearLayout? = null
    private var trashInfo: TextView? = null
    private var selInfo: TextView? = null

    private var scanning = false
    private var scanText: TextView? = null
    private var cancel = FileScanner.Cancel()

    private var cleanItems: List<FileItem>? = null
    private var largeItems: List<FileItem>? = null
    private var largeMin = 100L * 1024 * 1024
    private val selected = HashSet<String>()
    private val boxes = HashMap<String, CheckBox>()

    private var folderPath = ""
    private var folderEntries: List<FolderEntry>? = null
    private var folderLoading = false
    private var appList: List<AppSize>? = null
    private var appLoading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupScreen()
        folderPath = FileScanner.root().path
        if (FileScanner.hasAccess(this)) {
            Thread {
                try {
                    for (p in Trash.purgeExpired()) log.markPurged(p)
                } catch (e: Throwable) {
                }
            }.start()
        }
    }

    override fun onResume() {
        super.onResume()
        renderAll()
    }

    override fun onDestroy() {
        cancel.on = true
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        renderAll()
    }

    // ============================== Estrutura ==============================

    private fun renderAll() {
        val keepY = scroll.scrollY
        root.removeAllViews()
        animateNow = false
        cardIdx = 0
        topBar("Arquivos", "Limpeza profunda com pré-visualização")
        if (!FileScanner.hasAccess(this)) {
            permissionCard()
            return
        }
        storageCard()
        tabs()
        val b = LinearLayout(this)
        b.orientation = LinearLayout.VERTICAL
        root.addView(b)
        body = b
        renderBody()
        scroll.post { scroll.scrollTo(0, keepY) }
    }

    private fun renderBody() {
        val b = body ?: return
        b.removeAllViews()
        boxes.clear()
        cardIdx = 0
        when (tab) {
            0 -> cleanTab(b)
            1 -> largeTab(b)
            2 -> folderTab(b)
            else -> appsTab(b)
        }
    }

    private fun permissionCard() {
        val c = card("🔑", "Permissão necessária")
        c.addView(tv("Para analisar e limpar arquivos, o Revive precisa de acesso a todos os arquivos. Ele só lê o que você mandar analisar e nada é apagado sem a sua revisão.", 13.5f, pal.sub))
        c.addView(pill("Conceder acesso", true) { askAccess() })
    }

    private fun askAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (e2: Exception) {
                }
            }
        } else {
            requestPermissions(
                arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE),
                21
            )
        }
    }

    private fun freeBytes(): Long = StatFs(Environment.getDataDirectory().path).availableBytes

    private fun storageCard() {
        val c = card("💽", "Armazenamento")
        val st = StatFs(Environment.getDataDirectory().path)
        val total = st.blockCountLong * st.blockSizeLong
        val free = st.availableBytes
        val pct = (((total - free) * 100) / total).toInt()
        c.addView(metric("Interno", "${fmt(total - free)} de ${fmt(total)}", pct, 75, 90))
        val ti = tv("Lixeira: calculando…", 13f, pal.sub)
        trashInfo = ti
        c.addView(ti)
        c.addView(linkButton("Esvaziar lixeira") { emptyTrash() })
        Thread {
            val sz = try {
                Trash.sizeBytes()
            } catch (e: Throwable) {
                0L
            }
            runOnUiThread {
                trashInfo?.text = if (sz > 0) "Lixeira do Revive: ${fmt(sz)} (apaga sozinha em 7 dias)" else "Lixeira vazia."
            }
        }.start()
    }

    private fun tabs() {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val names = listOf("Limpeza", "Grandes", "Pastas", "Apps")
        for ((i, n) in names.withIndex()) {
            val sel = i == tab
            val t = tv(n, 13.5f, if (sel) pal.onBrand else pal.sub, true)
            t.gravity = Gravity.CENTER
            t.setPadding(dp(6), dp(10), dp(6), dp(10))
            t.background = rounded(if (sel) pal.brand else pal.card, 20)
            t.isClickable = true
            t.setOnClickListener {
                tab = i
                renderAll()
            }
            val lp = LinearLayout.LayoutParams(0, wrapContent, 1f)
            lp.rightMargin = dp(6)
            row.addView(t, lp)
        }
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(14)
        root.addView(row, lp)
    }

    // ============================== Limpeza profunda ==============================

    private fun cleanTab(b: LinearLayout) {
        val c = card("♻", "Limpeza profunda", null, b)
        val shell = ShizukuShell.granted()
        c.addView(tv("Procura temporários, logs, miniaturas antigas e APKs baixados" +
            (if (shell || Build.VERSION.SDK_INT < 30) ", além de sobras de apps desinstalados e cache de apps." else "."), 13.5f, pal.sub))
        if (!shell && Build.VERSION.SDK_INT >= 30) {
            c.addView(tv("Sobras e cache em Android/data só aparecem com o Shizuku conectado.", 12.5f, pal.gold))
        }
        if (scanning) {
            scanRow(c)
        } else {
            c.addView(pill(if (cleanItems == null) "Analisar o aparelho" else "Analisar de novo", true) { startClean() })
        }
        val items = cleanItems ?: return
        if (items.isEmpty()) {
            c.addView(tv("Nada para limpar. Seu aparelho está em ordem.", 13.5f, pal.brand))
            return
        }
        val groups = listOf(
            Triple(FileScanner.CAT_TEMP, "Temporários e resíduos", pal.brand),
            Triple(FileScanner.CAT_APK, "APKs baixados", pal.gold),
            Triple(FileScanner.CAT_ORPHAN, "Sobras de apps desinstalados", pal.coral),
            Triple(FileScanner.CAT_CACHE, "Cache de apps (pasta externa)", pal.brand)
        )
        val results = card("📋", "Resultado · ${fmt(items.sumOf { it.size })}", null, b)
        results.addView(tv("Toque em \"Ver\" para pré-visualizar antes de apagar.", 12.5f, pal.sub))
        for ((cat, title, color) in groups) {
            val g = items.filter { it.category == cat }
            if (g.isEmpty()) continue
            val box = LinearLayout(this)
            box.orientation = LinearLayout.VERTICAL
            val ctrl = LinearLayout(this)
            ctrl.orientation = LinearLayout.HORIZONTAL
            ctrl.addView(linkButton("Marcar tudo") {
                for (x in g) {
                    selected.add(x.path)
                    boxes[x.path]?.isChecked = true
                }
                updateSel()
            })
            val gap = LinearLayout.LayoutParams(dp(16), 1)
            ctrl.addView(View0(), gap)
            ctrl.addView(linkButton("Desmarcar") {
                for (x in g) {
                    selected.remove(x.path)
                    boxes[x.path]?.isChecked = false
                }
                updateSel()
            })
            box.addView(ctrl)
            for (x in g.take(40)) box.addView(fileRow(x))
            if (g.size > 40) box.addView(tv("+ ${g.size - 40} itens (\"Marcar tudo\" inclui todos)", 12f, pal.sub))
            results.addView(section(color, "$title · ${fmt(g.sumOf { it.size })}", g.size, box))
        }
        footer(b)
    }

    private fun View0(): android.view.View = android.view.View(this)

    private fun scanRow(c: LinearLayout) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val sp = ProgressBar(this)
        sp.indeterminateTintList = ColorStateList.valueOf(pal.brand)
        row.addView(sp, LinearLayout.LayoutParams(dp(20), dp(20)))
        val t = tv("Analisando…", 13.5f, pal.sub)
        t.setPadding(dp(10), 0, 0, 0)
        scanText = t
        row.addView(t, LinearLayout.LayoutParams(0, wrapContent, 1f))
        row.addView(smallPill("Cancelar", pal.coral) { cancel.on = true })
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(12)
        c.addView(row, lp)
    }

    private fun startClean() {
        if (scanning) return
        scanning = true
        cancel = FileScanner.Cancel()
        selected.clear()
        val cn = cancel
        val useShell = ShizukuShell.granted()
        renderBody()
        Thread {
            val res = try {
                FileScanner.scanClean(this, useShell, cn) { n -> runOnUiThread { scanText?.text = "Analisando… $n arquivos" } }
            } catch (e: Throwable) {
                emptyList()
            }
            runOnUiThread {
                scanning = false
                if (!cn.on) {
                    cleanItems = res
                    for (item in res) if (item.preselect) selected.add(item.path)
                }
                renderBody()
                updateSel()
            }
        }.start()
    }

    // ============================== Arquivos grandes ==============================

    private fun largeTab(b: LinearLayout) {
        val c = card("📦", "Arquivos grandes", null, b)
        c.addView(tv("Encontra os maiores arquivos do armazenamento interno. Nada vem marcado: você escolhe.", 13.5f, pal.sub))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for ((label, mb) in listOf("50 MB" to 50L, "100 MB" to 100L, "500 MB" to 500L, "1 GB" to 1024L)) {
            val v = mb * 1024 * 1024
            val sel = largeMin == v
            val t = tv(label, 12.5f, if (sel) pal.onBrand else pal.sub, true)
            t.gravity = Gravity.CENTER
            t.setPadding(dp(6), dp(8), dp(6), dp(8))
            t.background = rounded(if (sel) pal.brand else pal.tonal, 16)
            t.isClickable = true
            t.setOnClickListener {
                largeMin = v
                renderBody()
            }
            val lp = LinearLayout.LayoutParams(0, wrapContent, 1f)
            lp.rightMargin = dp(6)
            row.addView(t, lp)
        }
        val rlp = LinearLayout.LayoutParams(matchParent, wrapContent)
        rlp.topMargin = dp(10)
        c.addView(row, rlp)
        if (scanning) {
            scanRow(c)
        } else {
            c.addView(pill(if (largeItems == null) "Procurar arquivos grandes" else "Procurar de novo", true) { startLarge() })
        }
        val items = largeItems ?: return
        if (items.isEmpty()) {
            c.addView(tv("Nenhum arquivo acima desse tamanho.", 13.5f, pal.sub))
            return
        }
        val list = card("📋", "${items.size} arquivo(s) · ${fmt(items.sumOf { it.size })}", null, b)
        for (x in items.take(60)) list.addView(fileRow(x))
        footer(b)
    }

    private fun startLarge() {
        if (scanning) return
        scanning = true
        cancel = FileScanner.Cancel()
        selected.clear()
        val cn = cancel
        val min = largeMin
        renderBody()
        Thread {
            val res = try {
                FileScanner.scanLarge(min, cn) { n -> runOnUiThread { scanText?.text = "Analisando… $n arquivos" } }
            } catch (e: Throwable) {
                emptyList()
            }
            runOnUiThread {
                scanning = false
                if (!cn.on) largeItems = res
                renderBody()
                updateSel()
            }
        }.start()
    }

    // ============================== Seleção, pré-visualização e limpeza ==============================

    private fun fileRow(item: FileItem): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, dp(4), 0, dp(4))
        val cb = CheckBox(this)
        cb.buttonTintList = ColorStateList.valueOf(pal.brand)
        cb.isChecked = item.path in selected
        cb.setOnCheckedChangeListener { _, on ->
            if (on) selected.add(item.path) else selected.remove(item.path)
            updateSel()
        }
        boxes[item.path] = cb
        r.addView(cb)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(tv(item.name, 14f, pal.text, true))
        val extra = if (item.modified > 0L) " · ${fmtDate(item.modified)}" else ""
        col.addView(tv("${item.reason} · ${fmt(item.size)}$extra", 11.5f, pal.sub))
        r.addView(col, LinearLayout.LayoutParams(0, wrapContent, 1f))
        r.addView(smallPill("Ver", pal.brand) { preview(item) })
        return r
    }

    private fun footer(parent: LinearLayout) {
        val c = card("✅", "Revisar e limpar", null, parent)
        val t = tv("", 13.5f, pal.text)
        selInfo = t
        c.addView(t)
        c.addView(pill("Revisar e limpar selecionados", true) { review() })
        updateSel()
    }

    private fun allItems(): List<FileItem> =
        ((cleanItems ?: emptyList()) + (largeItems ?: emptyList())).distinctBy { it.path }

    private fun updateSel() {
        val sel = allItems().filter { it.path in selected }
        selInfo?.text = if (sel.isEmpty()) "Nada selecionado." else "${sel.size} item(ns) · ${fmt(sel.sumOf { it.size })}"
    }

    private fun preview(item: FileItem) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(0))
        val iv = ImageView(this)
        iv.adjustViewBounds = true
        iv.maxHeight = dp(260)
        box.addView(iv)
        val info = "Caminho: ${item.path}\nTamanho: ${fmt(item.size)}" +
            (if (item.modified > 0L) "\nModificado: ${fmtDate(item.modified)}" else "") +
            (if (item.reason.isNotEmpty()) "\nMotivo: ${item.reason}" else "")
        box.addView(tv(info, 12.5f, pal.sub))
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(item.name)
            .setView(box)
            .setPositiveButton("Fechar", null)
            .show()
        Thread {
            val bmp = if (item.isDir) null else FileScanner.thumb(File(item.path), 600)
            runOnUiThread {
                if (bmp != null) iv.setImageBitmap(bmp) else iv.visibility = android.view.View.GONE
            }
        }.start()
    }

    private fun review() {
        val sel = allItems().filter { it.path in selected }
        if (sel.isEmpty()) {
            toast("Selecione algo para limpar.")
            return
        }
        val canTrash = sel.filter { it.trashable }
        val perm = sel.filter { !it.trashable }
        if (perm.any { it.shell } && !ShizukuShell.granted()) {
            toast("Alguns itens precisam do Shizuku conectado.")
            return
        }
        val msg = StringBuilder()
        msg.append("${sel.size} item(ns) · ${fmt(sel.sumOf { it.size })}\n\n")
        if (canTrash.isNotEmpty()) {
            msg.append("• ${canTrash.size} arquivo(s) vão para a lixeira do Revive: dá para restaurar por 7 dias, e o espaço só volta ao esvaziar.\n")
        }
        if (perm.isNotEmpty()) {
            msg.append("• ${perm.size} pasta(s) de cache ou sobras serão apagadas de vez (não reversível).\n")
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Revisar antes de limpar")
            .setMessage(msg.toString())
            .setPositiveButton("Limpar") { _, _ -> execute(sel, false) }
            .setNeutralButton("Apagar tudo de vez") { _, _ ->
                confirm("Apagar de vez?", "Não dá para desfazer.", "Apagar") { execute(sel, true) }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun deleteViaShell(path: String): Boolean {
        val base = FileScanner.root().path
        val safe = Regex("^[A-Za-z0-9._/-]+$").matches(path) &&
            (path.startsWith("$base/Android/data/") || path.startsWith("$base/Android/obb/"))
        if (!safe) return false
        return try {
            ShizukuShell.run("rm -rf '$path'").first == 0
        } catch (e: Throwable) {
            false
        }
    }

    private fun execute(sel: List<FileItem>, permanent: Boolean) {
        toast("Limpando…")
        Thread {
            val session = System.currentTimeMillis()
            val before = freeBytes()
            val removed = HashSet<String>()
            val msgs = ArrayList<String>()

            val files = sel.filter { it.trashable }
            if (files.isNotEmpty()) {
                if (!permanent) {
                    val (moved, failed, bytes) = Trash.move(files, session)
                    for (f in files) if (!File(f.path).exists()) removed.add(f.path)
                    if (moved > 0) {
                        log.add(
                            session, "Lixeira", "$moved arquivo(s) · ${fmt(bytes)}", "FILE_TRASH",
                            "original", Trash.dirFor(session).path, "Movido para a lixeira", true, "ACTIVE"
                        )
                    }
                    msgs.add("$moved movido(s) para a lixeira" + (if (failed > 0) ", $failed falha(s)" else ""))
                } else {
                    var n = 0
                    var bytes = 0L
                    for (f in files) {
                        if (File(f.path).delete()) {
                            n++
                            bytes += f.size
                            removed.add(f.path)
                        }
                    }
                    if (n > 0) {
                        log.add(session, "Arquivos", "$n arquivo(s) · ${fmt(bytes)}", "FILE_DELETE", "", "", "Apagado de vez", false, "DONE")
                    }
                    msgs.add("$n apagado(s) de vez")
                }
            }

            for (cat in listOf(FileScanner.CAT_ORPHAN, FileScanner.CAT_CACHE)) {
                val dirs = sel.filter { !it.trashable && it.category == cat }
                if (dirs.isEmpty()) continue
                var n = 0
                var bytes = 0L
                for (d in dirs) {
                    val ok = if (d.shell) deleteViaShell(d.path) else File(d.path).deleteRecursively()
                    if (ok) {
                        n++
                        bytes += d.size
                        removed.add(d.path)
                    }
                }
                val action = if (cat == FileScanner.CAT_ORPHAN) "ORPHAN" else "CACHE_EXT"
                if (n > 0) log.add(session, "Pastas", "$n pasta(s) · ${fmt(bytes)}", action, "", "", "Apagado", false, "DONE")
                msgs.add("$n pasta(s) de ${if (cat == FileScanner.CAT_ORPHAN) "sobras" else "cache"} apagada(s)")
            }

            val freed = (freeBytes() - before).coerceAtLeast(0L)
            runOnUiThread {
                cleanItems = cleanItems?.filter { it.path !in removed }
                largeItems = largeItems?.filter { it.path !in removed }
                selected.removeAll(removed)
                toast(msgs.joinToString("\n") + "\nEspaço livre agora: +${fmt(freed)}")
                renderAll()
            }
        }.start()
    }

    private fun emptyTrash() {
        confirm("Esvaziar a lixeira?", "Os arquivos movidos serão apagados de vez. Não dá para desfazer.", "Esvaziar") {
            Thread {
                val before = Trash.sizeBytes()
                val dirs = try {
                    Trash.empty()
                } catch (e: Throwable) {
                    emptyList()
                }
                for (d in dirs) log.markPurged(d)
                runOnUiThread {
                    toast("Lixeira esvaziada: ${fmt(before)} liberados.")
                    renderAll()
                }
            }.start()
        }
    }

    // ============================== Pastas ==============================

    private fun loadingRow(c: LinearLayout, text: String) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val sp = ProgressBar(this)
        sp.indeterminateTintList = ColorStateList.valueOf(pal.brand)
        row.addView(sp, LinearLayout.LayoutParams(dp(20), dp(20)))
        val t = tv(text, 13.5f, pal.sub)
        t.setPadding(dp(10), 0, 0, 0)
        row.addView(t)
        val lp = LinearLayout.LayoutParams(matchParent, wrapContent)
        lp.topMargin = dp(12)
        c.addView(row, lp)
    }

    private fun folderTab(b: LinearLayout) {
        val c = card("🗂", "Análise de pastas", null, b)
        val base = FileScanner.root().path
        val rel = folderPath.removePrefix(base).ifEmpty { "/" }
        c.addView(tv("Em: $rel", 13f, pal.sub))
        if (folderPath != base) {
            c.addView(linkButton("‹ Subir um nível") {
                folderPath = File(folderPath).parent ?: base
                folderEntries = null
                renderBody()
            })
        }
        val list = folderEntries
        if (list == null) {
            if (!folderLoading) loadFolder()
            loadingRow(c, "Calculando tamanhos…")
            return
        }
        if (list.isEmpty()) {
            c.addView(tv("Pasta vazia ou sem acesso. Para ver Android/data, use o Shizuku.", 13f, pal.sub))
            return
        }
        val max = list.maxOf { it.size }.coerceAtLeast(1L)
        for (e in list) c.addView(folderRow(e, max))
    }

    private fun loadFolder() {
        folderLoading = true
        val p = folderPath
        Thread {
            val res = try {
                FileScanner.folder(p, ShizukuShell.granted())
            } catch (e: Throwable) {
                emptyList()
            }
            runOnUiThread {
                folderLoading = false
                if (p == folderPath) folderEntries = res
                renderBody()
            }
        }.start()
    }

    private fun folderRow(e: FolderEntry, max: Long): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.VERTICAL
        r.setPadding(dp(4), dp(8), dp(4), dp(8))
        r.background = ripple(null, rounded(android.graphics.Color.WHITE, 12))
        r.isClickable = true
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.addView(tv((if (e.isDir) "📁 " else "📄 ") + e.name, 14f, pal.text, true), LinearLayout.LayoutParams(0, wrapContent, 1f))
        top.addView(tv(fmt(e.size), 13f, pal.sub))
        r.addView(top)
        val mlp = LinearLayout.LayoutParams(matchParent, dp(4))
        mlp.topMargin = dp(4)
        r.addView(meter(((e.size * 100) / max).toInt(), if (e.isDir) pal.brand else pal.gold, 4), mlp)
        r.setOnClickListener {
            if (e.isDir) {
                folderPath = e.path
                folderEntries = null
                renderBody()
            } else {
                preview(FileItem(e.path, e.name, e.size, File(e.path).lastModified(), "", "", false, true, false, false))
            }
        }
        return r
    }

    // ============================== Espaço por app ==============================

    private fun appsTab(b: LinearLayout) {
        val c = card("📱", "Espaço por app", null, b)
        if (Build.VERSION.SDK_INT < 26) {
            c.addView(tv("Disponível a partir do Android 8.", 13.5f, pal.sub))
            return
        }
        if (!hasUsageAccess()) {
            c.addView(tv("O Android só informa o tamanho dos apps com o acesso de uso concedido.", 13.5f, pal.sub))
            c.addView(pill("Conceder acesso de uso", true) { openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) })
            return
        }
        if (ShizukuShell.granted()) {
            c.addView(pill("Limpar cache de todos os apps", false) { trimCaches() })
        }
        val list = appList
        if (list == null) {
            if (!appLoading) loadApps()
            loadingRow(c, "Lendo tamanhos…")
            return
        }
        if (list.isEmpty()) {
            c.addView(tv("Não consegui ler os tamanhos neste aparelho.", 13.5f, pal.sub))
            return
        }
        c.addView(tv("Total dos apps: ${fmt(list.sumOf { it.app + it.data })}", 13.5f, pal.text))
        val max = (list[0].app + list[0].data).coerceAtLeast(1L)
        for (a in list.take(40)) c.addView(appSizeRow(a, max))
    }

    private fun loadApps() {
        appLoading = true
        Thread {
            val res = try {
                FileScanner.appSizes(this)
            } catch (e: Throwable) {
                emptyList()
            }
            runOnUiThread {
                appLoading = false
                appList = res
                renderBody()
            }
        }.start()
    }

    private fun appSizeRow(a: AppSize, max: Long): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(4), dp(8), dp(4), dp(8))
        r.background = ripple(null, rounded(android.graphics.Color.WHITE, 12))
        r.isClickable = true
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
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.addView(tv(a.label, 14.5f, pal.text, true), LinearLayout.LayoutParams(0, wrapContent, 1f))
        top.addView(tv(fmt(a.app + a.data), 13f, pal.text, true))
        col.addView(top)
        col.addView(tv("App ${fmt(a.app)} · Dados ${fmt(a.data)} (cache ${fmt(a.cache)})", 11.5f, pal.sub))
        val mlp = LinearLayout.LayoutParams(matchParent, dp(4))
        mlp.topMargin = dp(4)
        col.addView(meter((((a.app + a.data) * 100) / max).toInt(), pal.brand, 4), mlp)
        r.addView(col, LinearLayout.LayoutParams(0, wrapContent, 1f))
        return r
    }

    private fun trimCaches() {
        toast("Limpando cache… aguarde.")
        Thread {
            val before = freeBytes()
            val ok = try {
                ShizukuShell.run("pm trim-caches 999G").first == 0
            } catch (e: Throwable) {
                false
            }
            val freed = (freeBytes() - before).coerceAtLeast(0L)
            if (ok) {
                log.add(System.currentTimeMillis(), "*", "Cache de todos os apps", "CACHE", "", "", "Liberou ${fmt(freed)}", false, "DONE")
            }
            runOnUiThread {
                toast(if (ok) "Cache limpo. Espaço liberado: ${fmt(freed)}" else "Não consegui limpar o cache.")
                appList = null
                renderAll()
            }
        }.start()
    }
}
