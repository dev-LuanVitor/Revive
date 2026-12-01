package com.otimizador.lite

import android.annotation.TargetApi
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.storage.StorageManager
import java.io.File

class FileItem(
    val path: String,
    val name: String,
    val size: Long,
    val modified: Long,
    val category: String,
    val reason: String,
    val isDir: Boolean,
    val trashable: Boolean, // arquivo comum que pode ir para a lixeira do Revive
    val shell: Boolean,     // só dá para apagar via Shizuku
    val preselect: Boolean
)

class FolderEntry(val name: String, val path: String, val size: Long, val isDir: Boolean)

class AppSize(val pkg: String, val label: String, val app: Long, val data: Long, val cache: Long)

object FileScanner {
    const val CAT_TEMP = "TEMP"
    const val CAT_APK = "APK"
    const val CAT_ORPHAN = "ORPHAN"
    const val CAT_CACHE = "CACHE"
    const val CAT_LARGE = "LARGE"

    class Cancel {
        @Volatile
        var on = false
    }

    private val nameOk = Regex("^[A-Za-z0-9._-]+$")
    private val pathOk = Regex("^[^'\\n]+$")
    private val img = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
    private val vid = setOf("mp4", "mkv", "avi", "mov", "3gp", "webm")

    fun root(): File = Environment.getExternalStorageDirectory()

    fun hasAccess(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            ctx.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    fun kindOf(f: File): String = when (f.extension.lowercase()) {
        in img -> "Imagem"
        in vid -> "Vídeo"
        "mp3", "m4a", "wav", "flac", "ogg", "opus" -> "Áudio"
        "zip", "rar", "7z", "tar", "gz" -> "Compactado"
        "apk" -> "APK"
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx" -> "Documento"
        else -> "Arquivo"
    }

    /** Miniatura para pré-visualização (imagem ou primeiro quadro do vídeo). */
    fun thumb(f: File, px: Int): Bitmap? {
        val ext = f.extension.lowercase()
        return try {
            if (ext in img) {
                val o = BitmapFactory.Options()
                o.inJustDecodeBounds = true
                BitmapFactory.decodeFile(f.path, o)
                var s = 1
                while (o.outWidth / s > px * 2 || o.outHeight / s > px * 2) s *= 2
                val o2 = BitmapFactory.Options()
                o2.inSampleSize = s
                BitmapFactory.decodeFile(f.path, o2)
            } else if (ext in vid) {
                val r = MediaMetadataRetriever()
                r.setDataSource(f.path)
                val b = r.getFrameAtTime(0)
                r.release()
                b
            } else {
                null
            }
        } catch (e: Throwable) {
            null
        }
    }

    private fun walkFiles(cancel: Cancel, tick: (Int) -> Unit, visit: (File) -> Unit) {
        val base = root()
        var n = 0
        base.walkTopDown()
            .onEnter { d ->
                !cancel.on && !(d.parentFile?.path == base.path && (d.name == "Android" || d.name == ".revive_trash"))
            }
            .forEach { f ->
                if (!cancel.on && f.isFile) {
                    visit(f)
                    n++
                    if (n % 400 == 0) tick(n)
                }
            }
        tick(n)
    }

    // ---------------------------------------------------------------- limpeza profunda

    fun scanClean(ctx: Context, useShell: Boolean, cancel: Cancel, tick: (Int) -> Unit): List<FileItem> {
        val out = ArrayList<FileItem>()
        val pm = ctx.packageManager
        val now = System.currentTimeMillis()
        val day = 24L * 3600 * 1000

        walkFiles(cancel, tick) { f ->
            val ext = f.extension.lowercase()
            val n = f.name.lowercase()
            val old = now - f.lastModified() > day
            var reason: String? = null
            var cat = CAT_TEMP
            var pre = true
            when {
                (ext == "tmp" || ext == "temp" || n.endsWith("~")) && old -> reason = "Arquivo temporário"
                ext == "log" && old -> reason = "Registro (log)"
                (ext == "crdownload" || ext == "part" || ext == "partial") && old -> reason = "Download incompleto"
                n.startsWith(".thumbdata") || n == "thumbs.db" || f.parentFile?.name == ".thumbnails" -> reason = "Miniaturas antigas"
                ext == "apk" -> {
                    cat = CAT_APK
                    val pi = try {
                        pm.getPackageArchiveInfo(f.path, 0)
                    } catch (e: Exception) {
                        null
                    }
                    var installed = false
                    if (pi != null) {
                        installed = try {
                            pm.getPackageInfo(pi.packageName, 0)
                            true
                        } catch (e: Exception) {
                            false
                        }
                    }
                    reason = if (installed) "APK de app que já está instalado" else "APK baixado (não instalado)"
                    pre = installed
                }
            }
            if (reason != null) {
                out.add(FileItem(f.path, f.name, f.length(), f.lastModified(), cat, reason, false, true, false, pre))
            }
        }
        if (!cancel.on) out.addAll(scanAppDirs(ctx, useShell))
        return out.sortedByDescending { it.size }
    }

    private fun listNames(path: String, useShell: Boolean): List<String> {
        val l = File(path).list()
        if (l != null) return l.toList()
        if (!useShell) return emptyList()
        return try {
            val (code, o) = ShizukuShell.run("ls -1 '$path'")
            if (code == 0) o.lines().map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
        } catch (e: Throwable) {
            emptyList()
        }
    }

    private fun sizes(paths: List<String>, useShell: Boolean): Map<String, Long> {
        val m = HashMap<String, Long>()
        if (paths.isEmpty()) return m
        if (useShell) {
            try {
                for (chunk in paths.chunked(40)) {
                    val cmd = "du -sk " + chunk.joinToString(" ") { "'$it'" } + " 2>/dev/null"
                    val (_, o) = ShizukuShell.run(cmd)
                    for (line in o.lines()) {
                        val t = line.trim().split(Regex("\\s+"), 2)
                        if (t.size == 2) {
                            val kb = t[0].toLongOrNull()
                            if (kb != null) m[t[1]] = kb * 1024
                        }
                    }
                }
                return m
            } catch (e: Throwable) {
            }
        }
        for (p in paths) m[p] = File(p).walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return m
    }

    private fun scanAppDirs(ctx: Context, useShell: Boolean): List<FileItem> {
        val out = ArrayList<FileItem>()
        val pm = ctx.packageManager
        val base = root().path
        val dataPath = "$base/Android/data"
        val obbPath = "$base/Android/obb"
        fun installed(n: String): Boolean = try {
            pm.getPackageInfo(n, 0)
            true
        } catch (e: Exception) {
            false
        }

        val data = listNames(dataPath, useShell).filter { nameOk.matches(it) && it.contains('.') }
        val obb = listNames(obbPath, useShell).filter { nameOk.matches(it) && it.contains('.') }

        val orphanPaths = ArrayList<String>()
        for (n in data) if (!installed(n)) orphanPaths.add("$dataPath/$n")
        for (n in obb) if (!installed(n)) orphanPaths.add("$obbPath/$n")
        val os = sizes(orphanPaths, useShell)
        for (p in orphanPaths) {
            val sz = os[p] ?: 0L
            if (sz > 0L) {
                out.add(
                    FileItem(p, p.substringAfterLast('/'), sz, File(p).lastModified(), CAT_ORPHAN,
                        "Sobras de app desinstalado", true, false, useShell, true)
                )
            }
        }

        val cachePaths = data.filter { installed(it) }.map { "$dataPath/$it/cache" }
        val cs = sizes(cachePaths, useShell)
        for (p in cachePaths) {
            val sz = cs[p] ?: 0L
            if (sz >= 512 * 1024) {
                val app = p.removePrefix("$dataPath/").substringBefore('/')
                out.add(FileItem(p, app, sz, 0L, CAT_CACHE, "Cache do app (pasta externa)", true, false, useShell, true))
            }
        }
        return out
    }

    // ---------------------------------------------------------------- arquivos grandes

    fun scanLarge(minBytes: Long, cancel: Cancel, tick: (Int) -> Unit): List<FileItem> {
        val out = ArrayList<FileItem>()
        walkFiles(cancel, tick) { f ->
            val len = f.length()
            if (len >= minBytes) {
                out.add(FileItem(f.path, f.name, len, f.lastModified(), CAT_LARGE, kindOf(f), false, true, false, false))
            }
        }
        return out.sortedByDescending { it.size }.take(80)
    }

    // ---------------------------------------------------------------- análise de pastas

    fun folder(path: String, useShell: Boolean): List<FolderEntry> {
        if (useShell && pathOk.matches(path)) {
            try {
                val (_, o) = ShizukuShell.run("du -ak -d 1 '$path' 2>/dev/null")
                val (_, l) = ShizukuShell.run("ls -1p '$path' 2>/dev/null")
                val dirs = l.lines().map { it.trim() }.filter { it.endsWith("/") }.map { it.trimEnd('/') }.toSet()
                val res = ArrayList<FolderEntry>()
                for (line in o.lines()) {
                    val t = line.trim().split(Regex("\\s+"), 2)
                    if (t.size != 2) continue
                    val kb = t[0].toLongOrNull() ?: continue
                    val p = t[1].trimEnd('/')
                    if (p == path.trimEnd('/')) continue
                    val name = p.substringAfterLast('/')
                    res.add(FolderEntry(name, p, kb * 1024, name in dirs))
                }
                if (res.isNotEmpty()) return res.sortedByDescending { it.size }.take(40)
            } catch (e: Throwable) {
            }
        }
        val kids = File(path).listFiles() ?: return emptyList()
        return kids.map { k ->
            val sz = if (k.isDirectory) k.walkTopDown().filter { it.isFile }.sumOf { it.length() } else k.length()
            FolderEntry(k.name, k.path, sz, k.isDirectory)
        }.sortedByDescending { it.size }.take(40)
    }

    // ---------------------------------------------------------------- espaço por app

    @TargetApi(Build.VERSION_CODES.O)
    fun appSizes(ctx: Context): List<AppSize> {
        val out = ArrayList<AppSize>()
        if (Build.VERSION.SDK_INT < 26) return out
        val ssm = ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val user = Process.myUserHandle()
        val pm = ctx.packageManager
        for (a in pm.getInstalledApplications(0)) {
            try {
                val s = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, a.packageName, user)
                val label = try {
                    pm.getApplicationLabel(a).toString()
                } catch (e: Exception) {
                    a.packageName
                }
                out.add(AppSize(a.packageName, label, s.appBytes, s.dataBytes, s.cacheBytes))
            } catch (e: Exception) {
            }
        }
        return out.sortedByDescending { it.app + it.data }
    }
}

/** Lixeira do Revive: mover é instantâneo e reversível; o espaço só volta ao esvaziar. */
object Trash {
    private const val MAX_AGE_MS = 7L * 24 * 3600 * 1000

    fun root(): File {
        val r = File(FileScanner.root(), ".revive_trash")
        if (!r.exists()) {
            r.mkdirs()
            try {
                File(r, ".nomedia").createNewFile()
            } catch (e: Exception) {
            }
        }
        return r
    }

    /** Retorna (movidos, falhas, bytes movidos, pasta da sessão). */
    fun move(items: List<FileItem>, session: Long): Triple<Int, Int, Long> {
        val dir = File(root(), session.toString())
        dir.mkdirs()
        val manifest = StringBuilder()
        var moved = 0
        var failed = 0
        var bytes = 0L
        var i = 0
        for (item in items) {
            val src = File(item.path)
            val dst = File(dir, "${i}_${src.name}")
            if (src.renameTo(dst)) {
                manifest.append(dst.name).append('\t').append(item.path).append('\n')
                moved++
                bytes += item.size
            } else {
                failed++
            }
            i++
        }
        File(dir, "manifest.tsv").writeText(manifest.toString())
        return Triple(moved, failed, bytes)
    }

    fun dirFor(session: Long): File = File(root(), session.toString())

    /** Devolve (restaurados, pulados). Não sobrescreve nada que já exista no destino. */
    fun restore(dir: File): Pair<Int, Int> {
        val mf = File(dir, "manifest.tsv")
        var ok = 0
        var skipped = 0
        if (mf.exists()) {
            for (line in mf.readLines()) {
                val parts = line.split('\t')
                if (parts.size != 2) continue
                val src = File(dir, parts[0])
                val dst = File(parts[1])
                if (!src.exists() || dst.exists()) {
                    skipped++
                    continue
                }
                dst.parentFile?.mkdirs()
                if (src.renameTo(dst)) ok++ else skipped++
            }
        }
        val left = dir.listFiles()?.filter { it.name != "manifest.tsv" } ?: emptyList()
        if (left.isEmpty()) dir.deleteRecursively()
        return ok to skipped
    }

    fun sizeBytes(): Long {
        val r = File(FileScanner.root(), ".revive_trash")
        if (!r.exists()) return 0L
        return r.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** Apaga sessões com mais de 7 dias. Retorna os caminhos apagados. */
    fun purgeExpired(): List<String> {
        val out = ArrayList<String>()
        val r = File(FileScanner.root(), ".revive_trash")
        val now = System.currentTimeMillis()
        for (d in r.listFiles() ?: emptyArray()) {
            val ts = d.name.toLongOrNull() ?: continue
            if (d.isDirectory && now - ts > MAX_AGE_MS) {
                d.deleteRecursively()
                out.add(d.path)
            }
        }
        return out
    }

    fun empty(): List<String> {
        val out = ArrayList<String>()
        val r = File(FileScanner.root(), ".revive_trash")
        for (d in r.listFiles() ?: emptyArray()) {
            if (d.isDirectory) {
                d.deleteRecursively()
                out.add(d.path)
            }
        }
        return out
    }
}
