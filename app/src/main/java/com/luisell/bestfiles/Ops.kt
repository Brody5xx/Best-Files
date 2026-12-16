package com.luisell.bestfiles

import android.app.Activity
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class Cancelled : Exception()

/** Trabajo en segundo plano con progreso */
class Job {
    @Volatile var cancel = false
    @Volatile var total = 0L
    @Volatile var done = 0L
    @Volatile var current = ""
    fun check() { if (cancel) throw Cancelled() }
}

object Ops {
    val bg = Executors.newSingleThreadExecutor()
    val io = Executors.newFixedThreadPool(4)
    val main = Handler(Looper.getMainLooper())

    /** Corre un trabajo; si tarda más de un ratito muestra la ventana de progreso */
    /** Última vez que se cambiaron archivos (para refrescar el inicio) */
    @Volatile var changed = 0L
    fun run(act: Activity, title: String, work: (Job) -> Unit, done: (Throwable?) -> Unit) {
        val job = Job()
        val pd = ProgressDlg(act, title) { job.cancel = true }
        var finished = false
        val tick = object : Runnable {
            override fun run() {
                if (finished) return
                pd.update(job.current, if (job.total > 0) (job.done.toFloat() / job.total).coerceIn(0f, 1f) else -1f)
                main.postDelayed(this, 100)
            }
        }
        main.postDelayed({ if (!finished && !act.isFinishing) { pd.show(); tick.run() } }, 350)
        bg.execute {
            var err: Throwable? = null
            try { work(job) } catch (t: Throwable) { err = t }
            changed = System.currentTimeMillis()
            main.post {
                finished = true
                pd.dismiss()
                done(err)
            }
        }
    }

    fun unique(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (f.exists()) { f = File(dir, "$base ($i)$ext"); i++ }
        return f
    }

    fun sizeOf(f: File, job: Job? = null): Long {
        if (!f.isDirectory) return f.length()
        var s = 0L
        val stack = ArrayDeque<File>(); stack.add(f)
        while (stack.isNotEmpty()) {
            job?.check()
            val d = stack.removeLast()
            val list = d.listFiles() ?: continue
            for (c in list) if (c.isDirectory) stack.add(c) else s += c.length()
        }
        return s
    }

    fun countOf(f: File): Pair<Int, Int> { // (archivos, carpetas)
        var files = 0; var dirs = 0
        val stack = ArrayDeque<File>(); stack.add(f)
        while (stack.isNotEmpty()) {
            val d = stack.removeLast()
            val list = d.listFiles() ?: continue
            for (c in list) if (c.isDirectory) { dirs++; stack.add(c) } else files++
        }
        return files to dirs
    }

    private fun pipe(i: InputStream, o: OutputStream, job: Job) {
        val buf = ByteArray(256 * 1024)
        while (true) {
            job.check()
            val n = i.read(buf)
            if (n < 0) break
            o.write(buf, 0, n); job.done += n
        }
    }

    private fun copyFile(src: File, dst: File, job: Job) {
        job.current = src.name
        try {
            FileInputStream(src).use { i -> FileOutputStream(dst).use { o -> pipe(i, o, job) } }
            dst.setLastModified(src.lastModified())
        } catch (e: Cancelled) { dst.delete(); throw e }
    }

    private fun copyTree(src: File, dst: File, job: Job) {
        if (src.isDirectory) {
            if (!dst.mkdirs() && !dst.isDirectory) throw IOException("mkdir ${dst.name}")
            for (c in src.listFiles() ?: emptyArray()) copyTree(c, File(dst, c.name), job)
        } else copyFile(src, dst, job)
    }

    fun isInside(child: File, parent: File): Boolean {
        val c = child.canonicalPath; val p = parent.canonicalPath
        return c == p || c.startsWith("$p/")
    }

    /** Copia a una carpeta (si ya existe, le pone (1), (2)...) */
    fun copy(srcs: List<File>, destDir: File, job: Job, pairs: MutableList<Pair<File, File>>? = null): List<File> {
        job.total = srcs.sumOf { sizeOf(it, job) }
        val out = ArrayList<File>()
        for (s in srcs) {
            if (s.isDirectory && isInside(destDir, s)) throw IOException(L.t("No se puede copiar una carpeta dentro de sí misma", "Can't copy a folder into itself"))
            val d = unique(destDir, s.name)
            copyTree(s, d, job); out.add(d); pairs?.add(s to d)
        }
        return out
    }

    /** Mueve: rápido si es la misma memoria; si no, copia y borra */
    fun move(srcs: List<File>, destDir: File, job: Job, pairs: MutableList<Pair<File, File>>? = null): List<File> {
        val out = ArrayList<File>()
        val slow = ArrayList<File>()
        for (s in srcs) {
            job.check()
            if (s.parentFile?.canonicalPath == destDir.canonicalPath) { out.add(s); continue }
            if (s.isDirectory && isInside(destDir, s)) throw IOException(L.t("No se puede mover una carpeta dentro de sí misma", "Can't move a folder into itself"))
            val d = unique(destDir, s.name)
            job.current = s.name
            if (s.renameTo(d)) { out.add(d); pairs?.add(s to d) } else slow.add(s)
        }
        if (slow.isNotEmpty()) {
            job.total = slow.sumOf { sizeOf(it, job) }
            for (s in slow) {
                val d = unique(destDir, s.name)
                copyTree(s, d, job)
                s.deleteRecursively(); out.add(d); pairs?.add(s to d)
            }
        }
        return out
    }

    fun deleteForever(files: List<File>, job: Job) {
        for (f in files) { job.check(); job.current = f.name; f.deleteRecursively() }
    }

    /** Comprime en un .zip */
    fun zip(srcs: List<File>, dest: File, job: Job) {
        job.total = srcs.sumOf { sizeOf(it, job) }
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(dest))).use { zo ->
                fun add(f: File, path: String) {
                    job.check()
                    if (f.isDirectory) {
                        zo.putNextEntry(ZipEntry("$path/")); zo.closeEntry()
                        for (c in f.listFiles() ?: emptyArray()) add(c, "$path/${c.name}")
                    } else {
                        job.current = f.name
                        zo.putNextEntry(ZipEntry(path).apply { time = f.lastModified() })
                        BufferedInputStream(FileInputStream(f)).use { pipe(it, zo, job) }
                        zo.closeEntry()
                    }
                }
                for (s in srcs) add(s, s.name)
            }
        } catch (e: Throwable) { dest.delete(); throw e }
    }

    /** Descomprime un .zip en una carpeta nueva con su nombre */
    fun unzip(zip: File, parent: File, job: Job): File {
        val zf = try { ZipFile(zip, Charsets.UTF_8).also { z -> z.entries().toList().forEach { it.name } } }
        catch (e: Exception) { ZipFile(zip, Charset.forName("CP437")) }
        val out = unique(parent, zip.name.substringBeforeLast('.'))
        out.mkdirs()
        val outCanon = out.canonicalPath
        zf.use { z ->
            val entries = z.entries().toList()
            job.total = entries.sumOf { maxOf(it.size, 0L) }
            for (e in entries) {
                job.check()
                val f = File(out, e.name)
                if (!f.canonicalPath.startsWith("$outCanon/") && f.canonicalPath != outCanon) continue // protección
                if (e.isDirectory) { f.mkdirs(); continue }
                f.parentFile?.mkdirs()
                job.current = f.name
                z.getInputStream(e).use { i -> FileOutputStream(f).use { o -> pipe(i, o, job) } }
                if (e.time > 0) f.setLastModified(e.time)
            }
        }
        return out
    }

    /** Avisa al teléfono para que las categorías (fotos, videos...) se actualicen */
    fun scan(c: Context, files: List<File>) {
        val paths = ArrayList<String>()
        for (f in files) {
            if (paths.size > 3000) break
            if (f.isDirectory) f.walkTopDown().take(3000).forEach { if (it.isFile) paths.add(it.absolutePath) }
            else paths.add(f.absolutePath)
        }
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(c.applicationContext, paths.toTypedArray(), null, null)
    }

    /** Lista de rutas de todos los archivos (para avisar después de borrar/mover) */
    fun filePaths(files: List<File>): List<File> {
        val out = ArrayList<File>()
        for (f in files) { if (f.isDirectory) f.walkTopDown().take(3000).filter { it.isFile }.forEach { out.add(it) } else out.add(f) }
        return out
    }
}

/** Papelera: lo borrado se guarda 30 días y se puede recuperar */
object Trash {
    /** Cuántos días se guarda lo borrado (0 = no se vacía sola) */
    val DAYS: Int get() = Prefs.sp.getInt("trash_days", 30)
    val choices = listOf(7, 15, 30, 60, 90, 0)
    fun daysName(d: Int) = if (d == 0) L.t("Nunca (la vacío yo)", "Never (I'll empty it)") else L.t("$d días", "$d days")
    /** Días que le quedan a algo de la papelera */
    fun daysLeft(e: Entry) = if (DAYS == 0) -1 else (DAYS - ((System.currentTimeMillis() - e.time) / 86_400_000L).toInt()).coerceAtLeast(0)

    /** Un día antes de borrar cosas para siempre, avisa (sobre todo si es algo grande) */
    fun remind(c: android.content.Context) {
        if (DAYS == 0) return
        try {
            val soon = System.currentTimeMillis() - (DAYS - 1) * 86_400_000L
            val warned = (Prefs.sp.getStringSet("trash_warned", emptySet()) ?: emptySet())
            val all = load()
            val due = all.filter { it.time < soon && it.id !in warned }
            // se limpian los avisos de cosas que ya no están
            val keep = warned.filter { w -> all.any { it.id == w } }.toMutableSet()
            if (due.isEmpty()) { if (keep.size != warned.size) Prefs.sp.edit().putStringSet("trash_warned", keep).apply(); return }
            val size = due.sumOf { it.size }
            val big = due.maxByOrNull { it.size }!!
            val nm = c.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(android.app.NotificationChannel("papelera", L.t("Papelera", "Trash"), android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val pi = android.app.PendingIntent.getActivity(c, 7840, android.content.Intent(c, MainActivity::class.java).putExtra("trash", true).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            val title = if (due.size == 1) L.t("Mañana se borra para siempre: ${big.name}", "Deleted forever tomorrow: ${big.name}") else L.t("Mañana se borran ${due.size} cosas de la papelera", "${due.size} things leave the trash tomorrow")
            val text = fmtSize(size) + (if (due.size > 1 && big.size > 100L * 1024 * 1024) L.t(". La más grande: ${big.name} (${fmtSize(big.size)})", ". Biggest: ${big.name} (${fmtSize(big.size)})") else "") + L.t(". Toca para revisar.", ". Tap to review.")
            val n = (if (android.os.Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c, "papelera") else @Suppress("DEPRECATION") android.app.Notification.Builder(c))
                .setSmallIcon(R.drawable.ic_note).setContentTitle(title).setContentText(text).setStyle(android.app.Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi).setAutoCancel(true).build()
            nm.notify(7840, n)
            Prefs.sp.edit().putStringSet("trash_warned", keep + due.map { it.id }).apply()
        } catch (_: Exception) {}
    }
    val dir: File get() = File(Storage.root, ".BestFilesTrash").apply {
        if (!exists()) { mkdirs(); File(this, ".nomedia").createNewFile() }
    }
    private val index: File get() = File(dir, "index.json")

    class Entry(val id: String, val name: String, val orig: String, val time: Long, val isDir: Boolean, val size: Long) {
        val file: File get() = File(dir, id)
        fun json() = JSONObject().put("id", id).put("name", name).put("orig", orig).put("time", time).put("dir", isDir).put("size", size)
    }

    @Synchronized fun load(): MutableList<Entry> {
        val out = ArrayList<Entry>()
        try {
            val a = JSONArray(index.readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val e = Entry(o.getString("id"), o.getString("name"), o.getString("orig"), o.getLong("time"), o.optBoolean("dir"), o.optLong("size"))
                if (e.file.exists()) out.add(e)
            }
        } catch (_: Exception) {}
        return out
    }

    @Synchronized fun save(list: List<Entry>) {
        val a = JSONArray(); list.forEach { a.put(it.json()) }
        index.writeText(a.toString())
    }

    fun put(files: List<File>, job: Job): List<Entry> {
        val added = ArrayList<Entry>()
        val slow = ArrayList<Pair<File, Entry>>()
        for (f in files) {
            job.check(); job.current = f.name
            val isDir = f.isDirectory
            val e = Entry("${System.currentTimeMillis()}_${(1000..9999).random()}", f.name, f.absolutePath,
                System.currentTimeMillis(), isDir, if (isDir) Ops.sizeOf(f) else f.length())
            if (f.renameTo(e.file)) added.add(e) else slow.add(f to e)
        }
        if (slow.isNotEmpty()) {
            job.total = slow.sumOf { it.second.size }
            for ((f, e) in slow) {
                Ops.copy(listOf(f), dir, job).firstOrNull()?.renameTo(e.file)
                f.deleteRecursively(); added.add(e)
            }
        }
        synchronized(this) { save(load() + added) }
        return added
    }

    fun restore(entries: List<Entry>, job: Job): List<File> {
        val out = ArrayList<File>()
        for (e in entries) {
            job.check(); job.current = e.name
            val target = File(e.orig)
            val parent = target.parentFile ?: Storage.root
            parent.mkdirs()
            val d = Ops.unique(parent, e.name)
            if (!e.file.renameTo(d)) { Ops.copy(listOf(e.file), parent, job).firstOrNull()?.renameTo(d); e.file.deleteRecursively() }
            out.add(d)
        }
        val ids = entries.map { it.id }.toSet()
        synchronized(this) { save(load().filter { it.id !in ids }) }
        return out
    }

    fun remove(entries: List<Entry>, job: Job) {
        for (e in entries) { job.check(); job.current = e.name; e.file.deleteRecursively() }
        val ids = entries.map { it.id }.toSet()
        synchronized(this) { save(load().filter { it.id !in ids }) }
    }

    fun purgeOld() {
        if (DAYS == 0) return
        try {
            val limit = System.currentTimeMillis() - DAYS * 24L * 3600 * 1000
            val all = load()
            val old = all.filter { it.time < limit }
            if (old.isEmpty()) return
            old.forEach { it.file.deleteRecursively() }
            save(all - old.toSet())
        } catch (_: Exception) {}
    }
}
