package com.luisell.bestfiles

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicLong

/**
 * Descarga rápida: baja un archivo en muchos pedazos a la vez (varias conexiones) y,
 * si se corta el internet, sigue donde iba en vez de empezar de cero.
 */
object FastDl {
    const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    /** 0 = Auto: Best Files prueba cuántas conexiones van mejor con cada servidor */
    val CONNS = intArrayOf(0, 4, 8, 16, 32)
    var conns: Int
        get() = Prefs.sp.getInt("fdl_conns2", 0)
        set(v) { Prefs.sp.edit().putInt("fdl_conns2", v).apply() }
    /** Avisar cuando Chrome empieza a bajar algo, para bajarlo rápido aquí */
    var catchOn: Boolean
        get() = Prefs.sp.getBoolean("fdl_catch", false)
        set(v) { Prefs.sp.edit().putBoolean("fdl_catch", v).apply() }

    enum class St { WAIT, RUN, PAUSE, DONE, ERROR }
    /** Un error que no se arregla esperando (enlace malo, página en vez de archivo...) */
    class Fatal(m: String) : Exception(m)

    /** Un pedazo del archivo: de start a end (incluido); pos = cuánto ya bajó */
    class Chunk(val start: Long, @Volatile var end: Long, @Volatile var pos: Long) {
        @Volatile var busy = false
        val left get() = end - (start + pos) + 1
        val done get() = start + pos > end
    }

    class Job(val id: String, var url: String) {
        var name = ""; var size = -1L; var ranges = false
        /** Lo que la página usó al descargar (para sitios que piden iniciar sesión o que arman el enlace) */
        var cookie = ""; var referer = ""; var ua = ""
        /** El enlace era una página: hay que abrirla y tocar su botón de descarga */
        var page = false; var pageShown = false
        /** Conexiones automáticas: se va subiendo mientras la velocidad mejore */
        var auto = false
        /** Programada: empieza sola a esta hora (0 = no) */
        var at = 0L
        /** Velocidades de los últimos segundos, para la gráfica */
        val hist = FloatArray(60); @Volatile var histN = 0
        fun push(v: Float) { synchronized(hist) { if (histN < hist.size) hist[histN++] = v else { System.arraycopy(hist, 1, hist, 0, hist.size - 1); hist[hist.size - 1] = v } } }
        @Volatile var st = St.WAIT
        var err = ""; var path = ""; var conns = FastDl.conns
        val chunks = ArrayList<Chunk>()
        val got = AtomicLong(0)            // bytes bajados (para un solo pedazo sin tamaño conocido)
        @Volatile var active = 0           // conexiones trabajando ahora
        @Volatile var speed = 0L           // bytes por segundo
        var added = System.currentTimeMillis(); var finished = 0L
        @Volatile var waitingNet = false
        @Volatile var stop = false
        val part get() = File(Sorter.downloads, ".$id.part")
        fun doneBytes(): Long = synchronized(this) { if (chunks.isEmpty()) got.get() else chunks.sumOf { minOf(it.pos, it.end - it.start + 1) } }
        fun progress(): Float = if (st == St.DONE) 1f else if (size > 0) (doneBytes().toFloat() / size).coerceIn(0f, 1f) else 0f
    }

    val jobs = ArrayList<Job>()
    private var loaded = false
    @Volatile var onChange: (() -> Unit)? = null

    @Synchronized fun load() {
        if (loaded) return; loaded = true
        try {
            val arr = JSONArray(Prefs.sp.getString("fdl_jobs", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val j = Job(o.getString("id"), o.getString("url"))
                j.name = o.optString("name"); j.size = o.optLong("size", -1); j.ranges = o.optBoolean("ranges")
                j.cookie = o.optString("ck"); j.referer = o.optString("ref"); j.ua = o.optString("ua"); j.page = o.optBoolean("page"); j.pageShown = true; j.auto = o.optBoolean("auto"); j.at = o.optLong("at")
                j.st = St.valueOf(o.optString("st", "PAUSE")); j.err = o.optString("err"); j.path = o.optString("path")
                j.conns = o.optInt("conns", 16); j.added = o.optLong("added"); j.finished = o.optLong("fin")
                j.got.set(o.optLong("got"))
                val cs = o.optJSONArray("ch")
                if (cs != null) for (k in 0 until cs.length()) { val c = cs.getJSONArray(k); j.chunks += Chunk(c.getLong(0), c.getLong(1), c.getLong(2)) }
                // lo que estaba bajando cuando se cerró la app queda en pausa (se sigue con un toque, o solo si el servicio vuelve)
                if (j.st == St.RUN) j.st = St.PAUSE
                jobs += j
            }
        } catch (_: Exception) {}
    }

    @Synchronized fun save() {
        val arr = JSONArray()
        for (j in jobs) {
            val o = JSONObject().put("id", j.id).put("url", j.url).put("name", j.name).put("size", j.size).put("ranges", j.ranges).put("ck", j.cookie).put("ref", j.referer).put("ua", j.ua).put("page", j.page).put("auto", j.auto).put("at", j.at)
                .put("st", j.st.name).put("err", j.err).put("path", j.path).put("conns", j.conns).put("added", j.added).put("fin", j.finished).put("got", j.got.get())
            if (j.st != St.DONE) { val cs = JSONArray(); synchronized(j) { j.chunks.toList() }.forEach { cs.put(JSONArray().put(it.start).put(it.end).put(it.pos)) }; o.put("ch", cs) }
            arr.put(o)
        }
        Prefs.sp.edit().putString("fdl_jobs", arr.toString()).apply()
    }

    fun changed() { Handler(Looper.getMainLooper()).post { onChange?.invoke() } }

    /** Saca el enlace de un texto compartido o copiado */
    fun findUrl(text: CharSequence?): String? {
        if (text == null) return null
        return Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE).find(text)?.value?.trimEnd('.', ',', ')', ']', ';')
    }

    /** Agregar y empezar */
    fun add(c: Context, url: String, cookie: String = "", referer: String = "", ua: String = "", name: String? = null, size: Long = -1, at: Long = 0): Job {
        load()
        val j = Job(System.currentTimeMillis().toString(36) + (100..999).random(), url)
        j.cookie = cookie; j.referer = referer; j.ua = ua
        j.name = name?.takeIf { it.isNotBlank() } ?: guessName(url, null, null)
        if (size > 0) j.size = size
        synchronized(this) { jobs.add(0, j) }
        if (at > System.currentTimeMillis()) { j.at = at; j.st = St.PAUSE; save(); changed(); schedule(c) } else { save(); start(c, j) }
        return j
    }

    /** Todos los enlaces de un texto (para pegar varios a la vez) */
    fun findUrls(text: CharSequence?): List<String> {
        if (text == null) return emptyList()
        return Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE).findAll(text).map { it.value.trimEnd('.', ',', ')', ']', ';') }.distinct().toList()
    }

    /** Lugar en la fila (1 = la próxima) */
    fun queuePos(j: Job): Int = synchronized(this) { jobs.filter { it.st == St.WAIT }.sortedBy { it.added }.indexOf(j) + 1 }

    /** Despertador para las descargas programadas */
    fun schedule(c: Context) {
        load()
        val am = c.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val pi = PendingIntent.getBroadcast(c, 7310, Intent(c, FastDlAlarm::class.java).setAction("fdl_at"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val next = synchronized(this) { jobs.filter { it.at > 0 && it.st != St.DONE }.minOfOrNull { it.at } }
        if (next == null) { am.cancel(pi); return }
        try { if (Timers.canExact(c)) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, next, pi) else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, next, pi) } catch (_: Exception) { am.set(android.app.AlarmManager.RTC_WAKEUP, next, pi) }
    }

    /** Ya es la hora de las programadas */
    fun due(c: Context) {
        load()
        val now = System.currentTimeMillis() + 30_000
        synchronized(this) { jobs.filter { it.at in 1..now && it.st != St.DONE } }.forEach { it.at = 0; start(c, it) }
        schedule(c)
    }

    fun fmtAt(t: Long): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = t }
        val today = java.util.Calendar.getInstance()
        val h = cal.get(java.util.Calendar.HOUR_OF_DAY); val m = cal.get(java.util.Calendar.MINUTE)
        val hh = String.format(java.util.Locale.getDefault(), "%d:%02d %s", if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "a. m." else "p. m.")
        return if (cal.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR)) L.t("hoy a las ", "today at ") + hh else L.t("mañana a las ", "tomorrow at ") + hh
    }

    fun start(c: Context, j: Job) {
        if (j.st == St.RUN || j.st == St.DONE) return
        j.st = St.WAIT; j.err = ""; j.stop = false; j.at = 0
        save(); changed()
        FastDlService.go(c)
    }

    fun pause(j: Job) { if (j.st == St.RUN || j.st == St.WAIT) { j.stop = true; j.st = St.PAUSE; j.active = 0; j.speed = 0; save(); changed() } }

    fun remove(j: Job, deleteFile: Boolean) {
        j.stop = true
        synchronized(this) { jobs.remove(j) }
        try { j.part.delete() } catch (_: Exception) {}
        if (deleteFile && j.path.isNotEmpty()) try { File(j.path).delete() } catch (_: Exception) {}
        save(); changed()
    }

    /** El ordenador de descargas movió archivos: se actualiza dónde quedó cada descarga */
    fun moved(list: List<Pair<File, File>>) {
        load()
        var any = false
        synchronized(this) { for ((from, to) in list) jobs.filter { it.path == from.absolutePath }.forEach { it.path = to.absolutePath; any = true } }
        if (any) { save(); changed() }
    }

    /** Dónde está ahora el archivo de una descarga (si lo movieron, se busca por nombre y tamaño) */
    fun locate(j: Job): File? {
        val f = File(j.path)
        if (f.exists()) return f
        val name = f.name; val size = if (j.size > 0) j.size else -1L
        fun look(d: File, depth: Int): File? {
            val kids = d.listFiles() ?: return null
            kids.firstOrNull { it.isFile && it.name == name && (size < 0 || it.length() == size) }?.let { return it }
            if (depth > 0) for (k in kids) if (k.isDirectory && !k.name.startsWith(".")) look(k, depth - 1)?.let { return it }
            return null
        }
        val found = look(Sorter.downloads, 3) ?: look(Storage.root, 1)
        if (found != null) { j.path = found.absolutePath; save() }
        return found
    }

    fun clearDone() { synchronized(this) { jobs.removeAll { it.st == St.DONE } }; save(); changed() }

    // ---------------- el motor ----------------

    private fun open(j: Job, url: String, range: String?, method: String = "GET"): HttpURLConnection {
        var u = url
        repeat(8) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 25_000
            c.requestMethod = method
            c.setRequestProperty("User-Agent", j.ua.ifEmpty { UA })
            if (j.cookie.isNotEmpty()) c.setRequestProperty("Cookie", j.cookie)
            if (j.referer.isNotEmpty()) c.setRequestProperty("Referer", j.referer)
            c.setRequestProperty("Accept", "*/*")
            c.setRequestProperty("Accept-Encoding", "identity")
            if (range != null) c.setRequestProperty("Range", range)
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: return c
                c.disconnect(); u = URL(URL(u), loc).toString(); return@repeat
            }
            return c
        }
        throw Exception(L.t("Demasiadas redirecciones", "Too many redirects"))
    }

    /** Pregunta al servidor el tamaño, el nombre y si acepta pedazos */
    private fun probe(j: Job) {
        val c = open(j, j.url, "bytes=0-0")
        try {
            val code = c.responseCode
            if (code >= 400) throw Fatal(when (code) {
                401, 403 -> L.t("La página no deja descargar este enlace desde otra app (pide iniciar sesión o el enlace venció). Bájalo con Chrome.", "The site doesn't allow this link outside the browser (it needs a sign-in or it expired). Download it with Chrome.")
                404, 410 -> L.t("Ese archivo ya no existe en el servidor", "That file no longer exists on the server")
                else -> L.t("El servidor respondió ", "The server answered ") + code
            })
            j.url = c.url.toString()
            val type = c.contentType?.substringBefore(';')?.trim()?.lowercase()
            val disp = c.getHeaderField("Content-Disposition")
            if (type == "text/html" && disp == null) { j.page = true; j.name = L.t("Página de ", "Page on ") + (try { URL(j.url).host.let { h -> if (h.all { it.isDigit() || it == '.' }) h else h.removePrefix("www.").split('.').takeLast(2).joinToString(".") } } catch (_: Exception) { "descarga" }); throw Fatal(L.t("Este enlace es la página de descarga, no el archivo. Ábrela aquí y toca su botón de descargar.",
                "This link is the download page, not the file. Open it here and tap its download button.")) }
            j.name = guessName(j.url, disp, type)
            if (code == 206) {
                val total = c.getHeaderField("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull() ?: -1
                j.size = total; j.ranges = total > 0
            } else {
                j.size = c.getHeaderFieldLong("Content-Length", -1); j.ranges = false
            }
        } finally { c.disconnect() }
    }

    fun guessName(url: String, disp: String?, type: String?): String {
        var n: String? = null
        if (disp != null) {
            Regex("filename\\*\\s*=\\s*[^']*''([^;]+)", RegexOption.IGNORE_CASE).find(disp)?.let { n = try { URLDecoder.decode(it.groupValues[1].trim('"'), "UTF-8") } catch (_: Exception) { null } }
            if (n == null) Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(disp)?.let { n = it.groupValues[1].trim() }
        }
        if (n.isNullOrBlank()) n = try { URLDecoder.decode(URL(url).path.substringAfterLast('/'), "UTF-8") } catch (_: Exception) { "" }
        var name = n!!.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim().take(150)
        if (name.isBlank()) name = L.t("descarga", "download")
        if (!name.contains('.') && type != null) MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.let { name += ".$it" }
        return name
    }

    private fun online(c: Context): Boolean = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val n = cm.activeNetwork; n != null && cm.getNetworkCapabilities(n) != null
    } catch (_: Exception) { true }

    /** Baja un trabajo completo (lo llama el servicio en su propio hilo) */
    fun run(c: Context, j: Job) {
        j.st = St.RUN; j.stop = false; changed()
        var tries = 0
        while (!j.stop) {
            try {
                if (j.chunks.isEmpty() && j.got.get() == 0L) {
                    probe(j)
                    j.auto = conns == 0
                    j.conns = if (j.auto) 4 else conns
                    if (j.ranges && j.size > 0) {
                        // pedazos chicos: así las conexiones rápidas agarran más y el final no se queda esperando por una sola
                        val n = if (j.auto) 32 else j.conns
                        val piece = (j.size / (n * 4)).coerceIn(256L * 1024, 16L * 1024 * 1024)
                        var s = 0L
                        while (s < j.size) { val e = minOf(s + piece - 1, j.size - 1); j.chunks += Chunk(s, e, 0); s = e + 1 }
                        RandomAccessFile(j.part, "rw").use { it.setLength(j.size) }
                    }
                    save(); changed()
                }
                if (j.ranges && j.chunks.isNotEmpty()) multi(c, j) else single(c, j)
                if (j.stop) break
                // listo
                val dest = unique(File(Sorter.downloads, j.name))
                if (!j.part.renameTo(dest)) { j.part.copyTo(dest, true); j.part.delete() }
                j.path = dest.absolutePath; j.st = St.DONE; j.finished = System.currentTimeMillis(); j.speed = 0; j.active = 0
                j.chunks.clear()
                save(); changed()
                Ops.scan(c, listOf(dest))
                return
            } catch (e: Exception) {
                if (j.stop) break
                // sin internet o un error pasajero: esperar y seguir donde iba
                val net = online(c)
                j.waitingNet = !net; j.active = 0; j.speed = 0; changed()
                tries = if (net) tries + 1 else 0
                if (e is Fatal || e is java.net.MalformedURLException || e is java.net.UnknownHostException && net || tries > 6) { j.st = St.ERROR; j.err = e.message ?: e.javaClass.simpleName; j.waitingNet = false; save(); changed(); return }
                save()
                var w = 0L; val until = minOf(30_000L, 1500L * (1 shl minOf(tries, 4)))
                while (!j.stop && w < until && (net || !online(c))) { Thread.sleep(500); w += 500; if (!net && online(c)) break }
                j.waitingNet = false
            }
        }
        save(); changed()
    }

    /** Muchas conexiones a la vez, cada una pide pedazos libres hasta que no quede nada */
    private fun multi(c: Context, j: Job) {
        val errors = AtomicLong(0); var fail: Exception? = null
        val bytes = AtomicLong(0)
        val threads = java.util.concurrent.CopyOnWriteArrayList<Thread>()
        fun spawn(k: Int) {
            threads += Thread {
                RandomAccessFile(j.part, "rw").use { raf ->
                    while (!j.stop && errors.get() <= j.conns * 3L) {
                        val ch = synchronized(j) { j.chunks.firstOrNull { !it.done && !it.busy }?.also { it.busy = true } } ?: splitBiggest(j) ?: break
                        synchronized(j) { j.active++ }
                        try {
                            val con = open(j, j.url, "bytes=${ch.start + ch.pos}-${ch.end}")
                            try {
                                if (con.responseCode != 206) throw Exception(L.t("El servidor respondió ", "The server answered ") + con.responseCode)
                                con.inputStream.use { inp ->
                                    val buf = ByteArray(64 * 1024)
                                    while (!j.stop && !ch.done) {
                                        val want = minOf(buf.size.toLong(), ch.left).toInt()
                                        if (want <= 0) break
                                        val r = inp.read(buf, 0, want)
                                        if (r < 0) break
                                        synchronized(raf) { raf.seek(ch.start + ch.pos); raf.write(buf, 0, r) }
                                        ch.pos += r; bytes.addAndGet(r.toLong())
                                    }
                                }
                            } finally { con.disconnect() }
                            if (!ch.done && !j.stop) throw Exception(L.t("Se cortó la conexión", "The connection dropped"))
                        } catch (e: Exception) {
                            errors.incrementAndGet(); fail = e
                            if (!j.stop) Thread.sleep(800)
                        } finally {
                            ch.busy = false
                            synchronized(j) { j.active = maxOf(0, j.active - 1) }
                        }
                    }
                }
            }.apply { isDaemon = true; name = "fdl-$k"; start() }
        }
        val first = if (j.auto) minOf(j.conns, 32) else j.conns
        repeat(minOf(first, j.chunks.count { !it.done }.coerceAtLeast(1))) { spawn(it) }
        // Auto: cada 3 segundos se prueba con el doble de conexiones; si ya no sube la velocidad, se queda así
        var levelAt = System.currentTimeMillis(); var prevSpeed = 0L; var growing = j.auto
        val samples = ArrayList<Long>()
        meter(j, bytes, { threads.any { it.isAlive } }) {
            if (!growing) return@meter
            samples += j.speed
            if (System.currentTimeMillis() - levelAt < 3000) return@meter
            val avg = samples.drop(samples.size / 3).average().toLong(); samples.clear()
            val free = j.chunks.count { !it.done && !it.busy }
            if (j.conns < 32 && (prevSpeed == 0L || avg > prevSpeed * 112 / 100) && free > 0 && errors.get() < 3) {
                prevSpeed = avg
                val more = j.conns
                j.conns = minOf(32, j.conns * 2)
                repeat(more) { spawn(threads.size) }
                levelAt = System.currentTimeMillis()
            } else growing = false
        }
        threads.forEach { it.join() }
        if (!j.stop && j.chunks.any { !it.done }) throw (fail ?: Exception(L.t("No terminó", "It didn't finish")))
    }

    /** Si ya no hay pedazos libres, parte por la mitad el pedazo que más falta (así nadie se queda sin hacer nada al final) */
    private fun splitBiggest(j: Job): Chunk? = synchronized(j) {
        val big = j.chunks.filter { it.busy && !it.done }.maxByOrNull { it.left } ?: return null
        if (big.left < 512 * 1024) return null
        // el pedazo grande se acorta hasta la mitad de lo que le falta; la otra mitad la baja otra conexión
        val mid = big.start + big.pos + big.left / 2
        val tail = Chunk(mid, big.end, 0).also { it.busy = true }
        big.end = mid - 1
        j.chunks.add(j.chunks.indexOf(big) + 1, tail)
        tail
    }

    /** Un solo pedazo (el servidor no acepta partes): se sigue donde iba si se puede */
    private fun single(c: Context, j: Job) {
        val bytes = AtomicLong(0)
        val from = if (j.part.exists()) j.part.length() else 0L
        val con = open(j, j.url, if (from > 0) "bytes=$from-" else null)
        try {
            if (con.responseCode >= 400) throw Exception(L.t("El servidor respondió ", "The server answered ") + con.responseCode)
            val append = from > 0 && con.responseCode == 206
            if (!append) j.got.set(0) else j.got.set(from)
            if (j.size <= 0) j.size = con.getHeaderFieldLong("Content-Length", -1).let { if (it > 0) it + (if (append) from else 0) else -1 }
            j.active = 1; changed()
            var running = true
            val m = Thread { meter(j, bytes, { running }) }.apply { isDaemon = true; start() }
            java.io.FileOutputStream(j.part, append).use { out ->
                con.inputStream.use { inp ->
                    val buf = ByteArray(64 * 1024)
                    while (!j.stop) { val r = inp.read(buf); if (r < 0) break; out.write(buf, 0, r); j.got.addAndGet(r.toLong()); bytes.addAndGet(r.toLong()) }
                }
            }
            running = false; m.join(1500)
            if (!j.stop && j.size > 0 && j.got.get() < j.size) throw Exception(L.t("Se cortó la conexión", "The connection dropped"))
        } finally { con.disconnect(); j.active = 0 }
    }

    /** Calcula la velocidad y guarda el avance cada tanto */
    private fun meter(j: Job, bytes: AtomicLong, alive: () -> Boolean, tick: (() -> Unit)? = null) {
        val hist = ArrayDeque<Pair<Long, Long>>()
        var lastSave = System.currentTimeMillis()
        while (alive() && !j.stop) {
            Thread.sleep(400)
            val now = System.currentTimeMillis(); val b = bytes.get()
            hist.addLast(now to b); while (hist.size > 8) hist.removeFirst()
            val (t0, b0) = hist.first()
            j.speed = if (now > t0) (b - b0) * 1000 / (now - t0) else 0
            j.push(j.speed.toFloat())
            tick?.invoke()
            if (now - lastSave > 3000) { save(); lastSave = now }
            changed()
        }
    }

    private fun unique(f: File): File {
        if (!f.exists()) return f
        val base = f.nameWithoutExtension; val ext = f.extension.let { if (it.isEmpty()) "" else ".$it" }
        var i = 1
        while (true) { val g = File(f.parentFile, "$base ($i)$ext"); if (!g.exists()) return g; i++ }
    }

    fun eta(j: Job): Long = if (j.speed > 0 && j.size > 0) (j.size - j.doneBytes()) / j.speed else -1

    fun fmtTime(s: Long): String = when {
        s < 0 -> "--"
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min ${s % 60} s"
        else -> "${s / 3600} h ${(s % 3600) / 60} min"
    }
}

/** El servicio que baja aunque cierres la app, con su notificación */
class FastDlService : Service() {
    companion object {
        fun go(c: Context) {
            val i = Intent(c, FastDlService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (_: Exception) { try { c.startService(i) } catch (_: Exception) {} }
        }
    }
    private val h = Handler(Looper.getMainLooper())
    private val running = HashSet<String>()
    private var lastNoti = 0L

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Prefs.init(applicationContext); L.update(); FastDl.load()
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("fastdl", L.t("Descarga rápida", "Fast download"), NotificationManager.IMPORTANCE_LOW))
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(7300, noti(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(7300, noti())
        } catch (_: Exception) {}
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            "pause" -> FastDl.jobs.filter { it.st == FastDl.St.RUN || it.st == FastDl.St.WAIT }.forEach { FastDl.pause(it) }
        }
        pump()
        return START_NOT_STICKY
    }

    /** Arranca lo que esté esperando (hasta 2 descargas a la vez) y se apaga cuando no queda nada */
    private fun pump() {
        // una a la vez, en el orden en que las agregaste (cada una ya usa muchas conexiones)
        val waiting = synchronized(FastDl) { FastDl.jobs.filter { it.st == FastDl.St.WAIT && it.id !in running }.sortedBy { it.added } }
        for (j in waiting) {
            if (running.size >= 1) break
            running += j.id
            Thread {
                try { FastDl.run(applicationContext, j) } catch (_: Exception) {}
                h.post { running -= j.id; if (j.st == FastDl.St.DONE) doneNoti(j); pump() }
            }.apply { isDaemon = true; start() }
        }
        if (running.isEmpty()) { h.removeCallbacks(tick); stopForegroundCompat(); stopSelf(); return }
        h.removeCallbacks(tick); h.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (running.isEmpty()) return
            val now = System.currentTimeMillis()
            if (now - lastNoti > 1000) { lastNoti = now; try { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(7300, noti()) } catch (_: Exception) {} }
            h.postDelayed(this, 1000)
        }
    }

    private fun stopForegroundCompat() { try { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true) } catch (_: Exception) {} }

    private fun open(): PendingIntent = PendingIntent.getActivity(this, 7301, Intent(this, MainActivity::class.java).putExtra("fastdl", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun noti(): Notification {
        val act = FastDl.jobs.filter { it.st == FastDl.St.RUN || it.st == FastDl.St.WAIT }
        val j = act.firstOrNull()
        val b = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "fastdl") else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open())
        if (j == null) return b.setContentTitle(L.t("Descarga rápida", "Fast download")).build()
        val pct = (j.progress() * 100).toInt()
        val txt = if (j.waitingNet) L.t("Esperando internet...", "Waiting for internet...")
            else fmtSize(j.speed) + "/s  ·  " + (if (j.size > 0) "$pct%  ·  " + L.t("faltan ", "") + FastDl.fmtTime(FastDl.eta(j)) + L.t("", " left") else fmtSize(j.doneBytes()))
        b.setContentTitle(j.name + if (act.size > 1) "  (+${act.size - 1})" else "").setContentText(txt)
            .setProgress(100, pct, j.size <= 0)
            .addAction(Notification.Action.Builder(null, L.t("Pausar", "Pause"), PendingIntent.getService(this, 7302, Intent(this, FastDlService::class.java).setAction("pause"), PendingIntent.FLAG_IMMUTABLE)).build())
        return b.build()
    }

    private fun doneNoti(j: FastDl.Job) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val f = File(j.path)
        val pi = PendingIntent.getActivity(this, j.id.hashCode(), Intent(this, MainActivity::class.java).putExtra("openPath", j.path).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "fastdl") else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle(if (extOf(f.name) in setOf("apk", "apks", "xapk", "apkm")) L.t("App lista para instalar", "App ready to install") else L.t("Descarga lista", "Download finished"))
            .setContentText(f.name + "  ·  " + fmtSize(f.length())).setAutoCancel(true).setContentIntent(pi)
            .apply { if (extOf(f.name) in setOf("apk", "apks", "xapk", "apkm")) addAction(Notification.Action.Builder(null, L.t("Instalar", "Install"), pi).build()) }
            .build()
        try { nm.notify(7400 + (j.id.hashCode() and 0xFF), n) } catch (_: Exception) {}
    }

    override fun onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy() }
}

/** Para "Compartir > Descarga rápida" desde Chrome u otra app */
class FastDlShareActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(applicationContext); L.update()
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT) ?: intent?.dataString
        val urls = FastDl.findUrls(text)
        intent?.getIntExtra("noti", 0)?.takeIf { it != 0 }?.let { (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).cancel(it) }
        if (urls.isEmpty()) android.widget.Toast.makeText(this, L.t("No encontré un enlace para descargar", "I didn't find a link to download"), android.widget.Toast.LENGTH_LONG).show()
        else {
            urls.forEach { FastDl.add(applicationContext, it, referer = intent?.getStringExtra("referer") ?: "", name = intent?.getStringExtra("name")) }
            android.widget.Toast.makeText(this, L.t("Descargando con Descarga rápida", "Downloading with Fast download"), android.widget.Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, MainActivity::class.java).putExtra("fastdl", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
        finish(); overridePendingTransition(0, 0)
    }
}

/** Mapa de pedazos: cada rayita es un pedazo, se va llenando con color */
class ChunkMap(c: Context) : View(c) {
    var job: FastDl.Job? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val colors = intArrayOf(0xFF3D7BFF.toInt(), 0xFF8B5CF6.toInt(), 0xFFEC4899.toInt(), 0xFFF97316.toInt(), 0xFFF5A524.toInt(), 0xFF22B07D.toInt(), 0xFF0EA5E9.toInt())
    override fun onDraw(cv: Canvas) {
        val j = job ?: return
        val w = width.toFloat(); val h = height.toFloat()
        p.color = Pal.card2; r.set(0f, 0f, w, h); cv.drawRoundRect(r, h / 2, h / 2, p)
        if (j.size <= 0) {
            // sin tamaño conocido: terminada = llena; bajando = una franja que se mueve
            if (j.st == FastDl.St.DONE) { p.color = Pal.ok; r.set(0f, 0f, w, h); cv.drawRoundRect(r, h / 2, h / 2, p) }
            else if (j.st == FastDl.St.RUN) { val t = (System.currentTimeMillis() % 1400) / 1400f; p.color = Pal.accent; r.set((t * 1.4f - 0.4f) * w, 0f, (t * 1.4f) * w, h); cv.drawRoundRect(r, h / 2, h / 2, p) }
            return
        }
        cv.save(); val path = android.graphics.Path().apply { addRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, android.graphics.Path.Direction.CW) }; cv.clipPath(path)
        val list = synchronized(j) { j.chunks.toList() }
        if (list.isEmpty()) { p.color = if (j.st == FastDl.St.DONE) Pal.ok else Pal.accent; r.set(0f, 0f, w * j.progress(), h); cv.drawRect(r, p) }
        list.forEachIndexed { i, ch ->
            val x0 = w * ch.start / j.size; val len = (ch.end - ch.start + 1).toFloat()
            val x1 = x0 + w * minOf(ch.pos.toFloat(), len) / j.size
            p.color = if (ch.done) colors[i % colors.size] else (colors[i % colors.size] and 0x00FFFFFF) or (if (ch.busy) 0xFF000000.toInt() else 0x99000000.toInt())
            r.set(x0, 0f, maxOf(x1, x0), h); cv.drawRect(r, p)
        }
        cv.restore()
    }
}

/** Gráfica de la velocidad en vivo: una línea que sube y baja con su sombra de color */
class SpeedGraph(c: Context) : View(c) {
    var job: FastDl.Job? = null
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * c.resources.displayMetrics.density; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10.5f * c.resources.displayMetrics.scaledDensity }
    override fun onDraw(cv: Canvas) {
        val j = job ?: return
        val pts = synchronized(j.hist) { j.hist.copyOf(j.histN) }
        val w = width.toFloat(); val h = height.toFloat(); val top = 4f; val bot = h - 2f
        if (pts.size < 2) return
        val max = maxOf(pts.max(), 1f) * 1.15f
        val step = w / (j.hist.size - 1)
        val x0 = w - (pts.size - 1) * step
        val path = android.graphics.Path()
        fun y(v: Float) = bot - (bot - top) * (v / max)
        path.moveTo(x0, y(pts[0]))
        for (i in 1 until pts.size) {
            val xa = x0 + (i - 1) * step; val xb = x0 + i * step
            val mx = (xa + xb) / 2
            path.cubicTo(mx, y(pts[i - 1]), mx, y(pts[i]), xb, y(pts[i]))
        }
        val area = android.graphics.Path(path).apply { lineTo(w, h); lineTo(x0, h); close() }
        fill.shader = android.graphics.LinearGradient(0f, 0f, 0f, h, (Pal.accent and 0x00FFFFFF) or 0x55000000, Pal.accent and 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
        cv.drawPath(area, fill)
        line.shader = android.graphics.LinearGradient(0f, 0f, w, 0f, 0xFF8B5CF6.toInt(), Pal.accent, android.graphics.Shader.TileMode.CLAMP)
        cv.drawPath(path, line)
        dot.color = Pal.accent; cv.drawCircle(w - 3f, y(pts.last()), 4.5f * resources.displayMetrics.density, dot)
        txt.color = Pal.sub
        cv.drawText(L.t("máx. ", "max ") + fmtSize(pts.max().toLong()) + "/s", 2f, txt.textSize, txt)
    }
}

/** La pantalla de Descarga rápida */
class FastDlScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val list = a.vbox()
    private val cards = HashMap<String, Card>()
    private val h = Handler(Looper.getMainLooper())
    private val field: EditText
    private val clipRow = a.hbox()
    private var lastSeenClip = Prefs.sp.getString("fdl_clip", "") ?: ""
    private val loop: Runnable = object : Runnable { override fun run() {
        cards.values.forEach { it.update() }
        // si el enlace era la página de descarga, se abre sola para que toques su botón
        val pg = synchronized(FastDl) { FastDl.jobs.firstOrNull { it.page && !it.pageShown && it.st == FastDl.St.ERROR && System.currentTimeMillis() - it.added < 120_000 } }
        if (pg != null && a.stack.lastOrNull() === this@FastDlScreen) { pg.pageShown = true; a.push(FastDlBrowser(a, pg)) }
        h.postDelayed(this, 500)
    } }

    private inner class Card(val j: FastDl.Job) {
        val root = a.vbox().apply { background = round(Pal.card, 22f); setPadding(18.dp, 16.dp, 18.dp, 14.dp) }
        val name = FitTitle(a, j.name, 16f).apply { setTextColor(Pal.text); typeface = android.graphics.Typeface.DEFAULT_BOLD }
        val pct = a.label("", 30f, Pal.text, true)
        val info = a.label("", 13f, Pal.sub)
        val map = ChunkMap(a)
        val graph = SpeedGraph(a)
        val msg = a.label("", 14f, Pal.danger).apply { setLineSpacing(0f, 1.2f) }
        val nums = a.hbox().apply { gravity = Gravity.BOTTOM }
        val stats = a.hbox()
        val sSpeed = stat(L.t("Velocidad", "Speed")); val sLeft = stat(L.t("Falta", "Left")); val sConn = stat(L.t("Conexiones", "Connections"))
        val btns = a.hbox().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        var lastKey = ""
        private fun stat(t: String): TextView {
            val b = a.vbox(); b.addView(a.label(t, 11.5f, Pal.sub)); val v = a.label("--", 14.5f, Pal.text, true); b.addView(v)
            stats.addView(b, lp(0, WRAP, 1f)); return v
        }
        init {
            root.addView(name, lp(MATCH, WRAP))
            nums.addView(pct); nums.addView(info, lp(0, WRAP, 1f).m(l = 10.dp, b = 5.dp))
            root.addView(nums, lp(MATCH, WRAP).m(t = 4.dp))
            root.addView(msg, lp(MATCH, WRAP).m(t = 8.dp))
            root.addView(map, lp(MATCH, 12.dp).m(t = 8.dp))
            root.addView(graph, lp(MATCH, 54.dp).m(t = 12.dp))
            root.addView(stats, lp(MATCH, WRAP).m(t = 10.dp))
            root.addView(btns, lp(MATCH, WRAP).m(t = 10.dp))
            update()
        }
        fun btn(t: String, color: Int, fill: Boolean = false, on: () -> Unit) = a.label(t, 14f, if (fill) Color.WHITE else color, true).apply {
            gravity = Gravity.CENTER; setPadding(16.dp, 9.dp, 16.dp, 9.dp)
            background = ripple(round(if (fill) color else Pal.card2, 18f), 18f); setOnClickListener { on() }; press()
        }
        private fun gap() = lp(WRAP, WRAP).m(r = 8.dp)
        private val isApp get() = extOf(j.name) in setOf("apk", "apks", "xapk", "apkm")
        fun update() {
            name.text = j.name
            map.job = j; map.invalidate()
            val done = j.doneBytes()
            val later = j.at > 0 && j.st == FastDl.St.PAUSE
            val queued = j.st == FastDl.St.WAIT
            pct.text = when {
                j.st == FastDl.St.DONE -> "100%"
                j.size > 0 -> "${(j.progress() * 1000).toInt() / 10f}%".replace(".0%", "%").let { if (L.es) it.replace('.', ',') else it }
                else -> fmtSize(done)
            }
            info.text = when {
                j.st == FastDl.St.DONE -> fmtSize(File(j.path).length().takeIf { it > 0 } ?: j.size) + "  ·  " + File(j.path).parentFile.let { d -> if (d == null || d.absolutePath == Sorter.downloads.absolutePath) L.t("en Descargas", "in Downloads") else L.t("en ", "in ") + d.absolutePath.removePrefix(Storage.root.absolutePath + "/") }
                j.st == FastDl.St.ERROR -> j.err
                later -> L.t("Empieza sola ", "Starts by itself ") + FastDl.fmtAt(j.at)
                j.st == FastDl.St.PAUSE -> L.t("En pausa", "Paused") + if (j.size > 0) "  ·  " + fmtSize(done) + " / " + fmtSize(j.size) else ""
                queued -> FastDl.queuePos(j).let { p -> if (p <= 1) L.t("Preparando...", "Getting ready...") else L.t("En fila: es la número $p", "In line: number $p") }
                j.waitingNet -> L.t("Sin internet: sigue sola cuando vuelva", "No internet: it continues when it's back")
                j.size > 0 -> fmtSize(done) + " / " + fmtSize(j.size)
                else -> L.t("Bajando...", "Downloading...")
            }
            info.setTextColor(if (later) Pal.accent else Pal.sub)
            val err = j.st == FastDl.St.ERROR
            // en fila o programada sin empezar: solo el texto (sin "0 B" ni barra)
            val fresh = (queued || later || j.st == FastDl.St.PAUSE) && done == 0L
            pct.visibility = if (fresh) View.GONE else View.VISIBLE
            (info.layoutParams as? LinearLayout.LayoutParams)?.let { l -> val lm = if (fresh) 0 else 10.dp; val bm = if (fresh) 0 else 5.dp; if (l.leftMargin != lm || l.bottomMargin != bm) { l.leftMargin = lm; l.bottomMargin = bm; info.layoutParams = l } }
            info.textSize = if (fresh) 14f else 13f
            nums.visibility = if (err) View.GONE else View.VISIBLE
            map.visibility = if (err || fresh) View.GONE else View.VISIBLE
            msg.visibility = if (err) View.VISIBLE else View.GONE
            msg.text = j.err; msg.setTextColor(if (j.page) Pal.text else Pal.danger)
            val run = j.st == FastDl.St.RUN
            graph.visibility = if (run) View.VISIBLE else View.GONE
            if (run) { graph.job = j; graph.invalidate() }
            stats.visibility = if (run || (j.st == FastDl.St.PAUSE && !later && done > 0)) View.VISIBLE else View.GONE
            sSpeed.text = if (run) fmtSize(j.speed) + "/s" else "--"
            sLeft.text = if (run) FastDl.fmtTime(FastDl.eta(j)) else "--"
            sConn.text = if (run) "${j.active} / ${if (j.ranges) j.conns else 1}" + (if (j.auto) " " + L.t("(auto)", "(auto)") else "")
                else if (j.chunks.isEmpty() && j.size > 0 && !j.ranges) "1" else if (j.auto || FastDl.conns == 0) "Auto" else "${j.conns}"
            val key = "${j.st}|$later|${j.page}"
            if (lastKey == key) return
            lastKey = key
            btns.removeAllViews()
            when {
                run || queued -> btns.addView(btn(L.t("Pausar", "Pause"), Pal.text) { FastDl.pause(j) })
                later -> {
                    btns.addView(btn(L.t("Quitar", "Remove"), Pal.sub) { FastDl.remove(j, false); FastDl.schedule(a) }, gap())
                    btns.addView(btn(L.t("Cambiar hora", "Change time"), Pal.text) { pickTime { t -> j.at = t; FastDl.save(); FastDl.schedule(a); lastKey = ""; update() } }, gap())
                    btns.addView(btn(L.t("Empezar", "Start"), Pal.accent, true) { FastDl.start(a, j); FastDl.schedule(a) })
                }
                err && j.page -> {
                    btns.addView(btn(L.t("Quitar", "Remove"), Pal.sub) { FastDl.remove(j, false) }, gap())
                    btns.addView(btn(L.t("Abrir la página", "Open the page"), Pal.accent, true) { a.push(FastDlBrowser(a, j)) })
                }
                err -> {
                    btns.addView(btn(L.t("Quitar", "Remove"), Pal.sub) { FastDl.remove(j, false) }, gap())
                    btns.addView(btn(L.t("Intentar otra vez", "Try again"), Pal.accent, true) { if (j.chunks.none { it.pos > 0 }) { j.chunks.clear(); j.got.set(0) }; FastDl.start(a, j) })
                }
                j.st == FastDl.St.PAUSE -> {
                    btns.addView(btn(L.t("Quitar", "Remove"), Pal.sub) { FastDl.remove(j, false) }, gap())
                    btns.addView(btn(L.t("Seguir", "Resume"), Pal.accent, true) { FastDl.start(a, j) })
                }
                j.st == FastDl.St.DONE -> {
                    btns.addView(a.iconBtn("more", Pal.sub) { doneMenu(j) }, gap())
                    btns.addView(btn(L.t("Verificar", "Verify"), Pal.text) { verify(j) }, gap())
                    btns.addView(btn(if (isApp) L.t("Instalar", "Install") else L.t("Abrir", "Open"), Pal.accent, true) {
                        val f = FastDl.locate(j) ?: run { a.toast(L.t("No encontré el archivo: lo borraron o lo movieron fuera de Descargas", "I couldn't find the file: it was deleted or moved out of Downloads")); return@btn }
                        if (isApp) PhoneInstall.install(a, f) else Open.smart(a, f)
                    })
                }
            }
        }
    }

    /** Más opciones de una descarga terminada */
    private fun doneMenu(j: FastDl.Job) {
        val f = FastDl.locate(j)
        val d = Dlg(a).title(j.name)
        if (f != null) {
            d.option("share", L.t("Compartir", "Share")) { Open.share(a, listOf(f)) }
            d.option("folder", L.t("Ver en su carpeta", "Show in its folder")) { a.push(FilesScreen(a, Mode.Folder(f.parentFile!!))) }
        }
        d.option("refresh", L.t("Bajar otra vez", "Download again")) { FastDl.add(a, j.url, j.cookie, j.referer, j.ua, j.name) ; rebuild() }
        d.option("close", L.t("Quitar de la lista", "Remove from list")) { FastDl.remove(j, false) }
        if (f != null) d.option("trash", L.t("Borrar el archivo", "Delete the file"), Pal.danger) { FastDl.remove(j, true); a.toast(L.t("Archivo borrado", "File deleted")) }
        d.btn(L.t("Cerrar", "Close"), Pal.sub).show()
    }

    /** Verificar: comparar el código de la página (MD5, SHA-1 o SHA-256) con el del archivo */
    private fun verify(j: FastDl.Job) {
        val f = FastDl.locate(j) ?: run { a.toast(L.t("No encontré el archivo", "I couldn't find the file")); return }
        val inp = EditText(a).apply {
            hint = L.t("Pega el código de la página (opcional)", "Paste the page's code (optional)"); textSize = 14f; setTextColor(Pal.text); setHintTextColor(Pal.sub)
            background = round(Pal.card2, 14f); setPadding(14.dp, 12.dp, 14.dp, 12.dp); setSingleLine()
            val c = try { (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(a)?.toString()?.trim() } catch (_: Exception) { null }
            if (c != null && Regex("^[0-9a-fA-F]{32}$|^[0-9a-fA-F]{40}$|^[0-9a-fA-F]{64}$").matches(c)) setText(c)
        }
        val box = a.vbox()
        box.addView(a.label(L.t("Muchas páginas de descargas muestran un código (MD5, SHA-1 o SHA-256). Si es igual al del archivo, llegó completo y sin daños.",
            "Many download pages show a code (MD5, SHA-1 or SHA-256). If it matches the file's code, it arrived complete and undamaged."), 13.5f, Pal.sub).apply { setLineSpacing(0f, 1.2f) })
        box.addView(inp, lp(MATCH, WRAP).m(t = 12.dp))
        Dlg(a).title(L.t("Verificar el archivo", "Verify the file")).add(box).btn(L.t("Cancelar", "Cancel"), Pal.sub).btn(L.t("Verificar", "Verify")) {
            val want = inp.text.toString().trim().lowercase()
            var res: Triple<String, String, String>? = null
            Ops.run(a, L.t("Calculando el código", "Calculating the code"), { job ->
                job.total = f.length()
                val md = listOf("MD5", "SHA-1", "SHA-256").map { java.security.MessageDigest.getInstance(it) }
                f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val r = s.read(b); if (r < 0) break; md.forEach { it.update(b, 0, r) }; job.done += r } }
                val hex = md.map { m -> m.digest().joinToString("") { "%02x".format(it) } }
                res = Triple(hex[0], hex[1], hex[2])
            }) { e ->
                val r = res ?: return@run
                val col = a.vbox()
                val match = want.isNotEmpty() && (want == r.first || want == r.second || want == r.third)
                if (want.isNotEmpty()) col.addView(a.label(if (match) L.t("El código coincide: el archivo llegó bien.", "The code matches: the file arrived fine.")
                    else L.t("El código NO coincide. El archivo puede estar dañado o no es el mismo: bájalo otra vez.", "The code does NOT match. The file may be damaged or different: download it again."),
                    15f, if (match) Pal.ok else Pal.danger, true).apply { setLineSpacing(0f, 1.2f) }, lp(MATCH, WRAP).m(b = 12.dp))
                listOf("MD5" to r.first, "SHA-1" to r.second, "SHA-256" to r.third).forEach { (n, v) ->
                    col.addView(a.label(n, 12f, Pal.sub, true), lp(MATCH, WRAP).m(t = 6.dp))
                    col.addView(a.label(v, 12.5f, if (match && v == want) Pal.ok else Pal.text).apply { setTextIsSelectable(true); typeface = android.graphics.Typeface.MONOSPACE })
                }
                if (e == null) Dlg(a).title(L.t("Códigos del archivo", "File codes")).scrollable(col)
                    .btn(L.t("Copiar SHA-256", "Copy SHA-256"), Pal.sub, close = false) { (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("sha256", r.third)); a.toast(L.t("Copiado", "Copied")) }
                    .btn("OK").show()
            }
        }.show()
    }

    /** Elegir a qué hora empieza: en 1 hora, esta noche o la hora que quieras */
    private fun pickTime(done: (Long) -> Unit) {
        val now = java.util.Calendar.getInstance()
        val night = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 2); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); if (timeInMillis <= now.timeInMillis) add(java.util.Calendar.DAY_OF_YEAR, 1) }
        Dlg(a).title(L.t("¿Cuándo empieza?", "When does it start?"))
            .option("clock", L.t("En 1 hora", "In 1 hour")) { done(System.currentTimeMillis() + 3_600_000) }
            .option("moon", L.t("Esta noche (2:00 a. m.)", "Tonight (2:00 AM)")) { done(night.timeInMillis) }
            .option("edit", L.t("Elegir la hora", "Pick the time")) {
                android.app.TimePickerDialog(a, { _, hh, mm ->
                    val c = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, hh); set(java.util.Calendar.MINUTE, mm); set(java.util.Calendar.SECOND, 0); if (timeInMillis <= System.currentTimeMillis()) add(java.util.Calendar.DAY_OF_YEAR, 1) }
                    done(c.timeInMillis)
                }, now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE), false).show()
            }
            .btn(L.t("Cancelar", "Cancel"), Pal.sub).show()
        if (!Timers.canExact(a)) Snack.show(view, L.t("Para que empiece a la hora exacta, permite \"Alarmas y recordatorios\"", "To start at the exact time, allow \"Alarms & reminders\""), L.t("Permitir", "Allow")) { Timers.askExact(a) {} }
    }

    init {
        view.setBackgroundColor(Pal.bg)
        FastDl.load()
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Descarga rápida", "Fast download"), 20f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("more") { menu(it) })
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { setPadding(16.dp, 4.dp, 16.dp, 40.dp) }
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        // pegar un enlace
        val box = a.vbox().apply { background = round(Pal.card, 22f); setPadding(16.dp, 14.dp, 16.dp, 16.dp) }
        box.addView(a.label(L.t("Pega el enlace del archivo", "Paste the file's link"), 14.5f, Pal.text, true))
        val row = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        field = EditText(a).apply {
            hint = L.t("https://... (puedes pegar varios)", "https://... (you can paste several)"); textSize = 15f; setTextColor(Pal.text); setHintTextColor(Pal.sub); maxLines = 4; background = round(Pal.card2, 16f)
            setPadding(14.dp, 12.dp, 14.dp, 12.dp); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        row.addView(field, lp(0, WRAP, 1f))
        row.addView(a.iconBtn("paste", Pal.accent) { clip()?.let { field.setText(it); field.setSelection(it.length) } ?: a.toast(L.t("No hay un enlace copiado", "No link copied")) }, lp(WRAP, WRAP).m(l = 4.dp))
        box.addView(row, lp(MATCH, WRAP).m(t = 10.dp))
        val goBtn = a.hbox().apply {
            gravity = Gravity.CENTER; setPadding(14.dp, 13.dp, 14.dp, 13.dp); background = ripple(round(Pal.accent, 18f), 18f)
            addView(android.widget.ImageView(a).apply { setImageDrawable(Ic("download", Color.WHITE)) }, lp(20.dp, 20.dp).m(r = 8.dp))
            addView(a.label(L.t("Descargar", "Download"), 15.5f, Color.WHITE, true))
            setOnClickListener { go() }; press()
        }
        val goRow = a.hbox()
        goRow.addView(goBtn, lp(0, WRAP, 1f))
        goRow.addView(a.hbox().apply {
            gravity = Gravity.CENTER; setPadding(14.dp, 13.dp, 14.dp, 13.dp); background = ripple(round(Pal.card2, 18f), 18f)
            addView(android.widget.ImageView(a).apply { setImageDrawable(Ic("clock", Pal.text)) }, lp(18.dp, 18.dp).m(r = 6.dp))
            addView(a.label(L.t("Más tarde", "Later"), 14.5f, Pal.text, true))
            setOnClickListener { val us = FastDl.findUrls(field.text); if (us.isEmpty()) a.toast(L.t("Primero pega un enlace", "Paste a link first")) else pickTime { t -> go(t) } }; press()
        }, lp(WRAP, WRAP).m(l = 8.dp))
        box.addView(goRow, lp(MATCH, WRAP).m(t = 12.dp))
        // conexiones
        val cr = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        cr.addView(a.label(L.t("Conexiones", "Connections"), 13.5f, Pal.sub), lp(0, WRAP, 1f))
        val chips = ArrayList<TextView>()
        fun paint() = chips.forEachIndexed { i, t -> val on = FastDl.CONNS[i] == FastDl.conns; t.setTextColor(if (on) Color.WHITE else Pal.text); t.background = round(if (on) Pal.accent else Pal.card2, 14f) }
        FastDl.CONNS.forEach { n ->
            val t = a.label(if (n == 0) "Auto" else "$n", 13.5f, Pal.text, true).apply { gravity = Gravity.CENTER; setPadding(11.dp, 7.dp, 11.dp, 7.dp); setOnClickListener { FastDl.conns = n; paint(); if (n == 0) Snack.show(view, L.t("Auto: empieza con 4 y va subiendo mientras la velocidad mejore (hasta 32)", "Auto: starts with 4 and goes up while the speed improves (up to 32)")) }; press() }
            chips += t; cr.addView(t, lp(WRAP, WRAP).m(l = 5.dp))
        }
        paint()
        box.addView(cr, lp(MATCH, WRAP).m(t = 14.dp))
        col.addView(box, lp(MATCH, WRAP))

        // enlace copiado
        clipRow.visibility = View.GONE
        col.addView(clipRow, lp(MATCH, WRAP).m(t = 12.dp))

        col.addView(a.label(L.t("En Chrome: mantén presionado el enlace de descarga > Compartir > Descarga rápida. O cópialo y pégalo aquí.",
            "In Chrome: long-press the download link > Share > Fast download. Or copy it and paste it here."), 12.5f, Pal.sub).apply { setPadding(6.dp, 12.dp, 6.dp, 4.dp); setLineSpacing(0f, 1.2f) }, lp(MATCH, WRAP))
        // navegador: todo lo que descargues ahí va solo a Descarga rápida
        val web = a.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(16.dp, 14.dp, 16.dp, 14.dp); background = ripple(round(Pal.card, 20f), 20f)
            addView(FrameLayout(a).apply { background = round(0x223D7BFF, 12f); addView(android.widget.ImageView(a).apply { setImageDrawable(Ic("search", Pal.accent)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER)) }, lp(38.dp, 38.dp).m(r = 12.dp))
            val t = a.vbox(); t.addView(a.label(L.t("Buscar en internet", "Search the internet"), 15f, Pal.text, true))
            t.addView(a.label(L.t("Abre páginas aquí: lo que descargues se baja rápido", "Open pages here: what you download goes fast"), 12.5f, Pal.sub))
            addView(t, lp(0, WRAP, 1f))
            addView(android.widget.ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(18.dp, 18.dp))
            setOnClickListener { a.push(FastDlBrowser(a, null)) }; press()
        }
        col.addView(web, lp(MATCH, WRAP).m(t = 10.dp))
        // Chrome
        val ch = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(16.dp, 12.dp, 12.dp, 12.dp); background = round(Pal.card, 20f) }
        val ct = a.vbox(); ct.addView(a.label(L.t("Avisarme cuando Chrome descargue algo", "Tell me when Chrome downloads something"), 14.5f, Pal.text, true))
        ct.addView(a.label(L.t("Te ofrece bajarlo aquí más rápido", "Offers to download it faster here"), 12.5f, Pal.sub))
        ch.addView(ct, lp(0, WRAP, 1f))
        ch.addView(android.widget.Switch(a).apply { isChecked = FastDl.catchOn; setOnCheckedChangeListener { _, v ->
            FastDl.catchOn = v; TempMedia.stop(a); TempMedia.start(a)
            if (v && Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 81)
        } })
        col.addView(ch, lp(MATCH, WRAP).m(t = 10.dp))
        col.addView(list, lp(MATCH, WRAP).m(t = 14.dp))
        rebuild()
        FastDl.onChange = { refresh() }
        h.post(loop)
    }

    private fun clip(): String? = try {
        val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        FastDl.findUrl(cm.primaryClip?.getItemAt(0)?.coerceToText(a))
    } catch (_: Exception) { null }

    private fun go(at: Long = 0) {
        val us = FastDl.findUrls(field.text)
        if (us.isEmpty()) { a.toast(L.t("Escribe o pega un enlace que empiece con http", "Type or paste a link starting with http")); return }
        field.setText("")
        (a.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
        us.forEach { FastDl.add(a, it, at = at) }
        if (us.size > 1) Snack.show(view, L.t("Se agregaron ${us.size} descargas: se bajan una tras otra", "${us.size} downloads added: they go one after another"))
        else if (at > 0) Snack.show(view, L.t("Empieza sola ", "Starts by itself ") + FastDl.fmtAt(at))
        rebuild()
    }

    private fun showClip() {
        val u = clip()
        clipRow.removeAllViews()
        if (field.text.isNotEmpty()) { clipRow.visibility = View.GONE; return }
        if (u == null || u == lastSeenClip || FastDl.jobs.any { it.url == u }) { clipRow.visibility = View.GONE; return }
        clipRow.background = round(Pal.accentSoft, 18f); clipRow.setPadding(14.dp, 10.dp, 8.dp, 10.dp); clipRow.gravity = Gravity.CENTER_VERTICAL
        val t = a.vbox()
        t.addView(a.label(L.t("¿Descargar el enlace copiado?", "Download the copied link?"), 14f, Pal.text, true))
        t.addView(a.label(u, 12f, Pal.sub, lines = 1).apply { ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
        clipRow.addView(t, lp(0, WRAP, 1f))
        clipRow.addView(a.label(L.t("No", "No"), 14f, Pal.sub, true).apply { setPadding(12.dp, 8.dp, 12.dp, 8.dp); setOnClickListener { lastSeenClip = u; Prefs.sp.edit().putString("fdl_clip", u).apply(); clipRow.visibility = View.GONE } })
        clipRow.addView(a.label(L.t("Descargar", "Download"), 14f, Color.WHITE, true).apply { setPadding(14.dp, 8.dp, 14.dp, 8.dp); background = round(Pal.accent, 14f)
            setOnClickListener { lastSeenClip = u; Prefs.sp.edit().putString("fdl_clip", u).apply(); clipRow.visibility = View.GONE; FastDl.add(a, u); rebuild() } })
        clipRow.visibility = View.VISIBLE; clipRow.popIn(0, 10f)
    }

    private fun refresh() {
        val ids = synchronized(FastDl) { FastDl.jobs.map { it.id } }
        if (ids.toSet() != cards.keys) rebuild()
    }

    private fun rebuild() {
        list.removeAllViews()
        val js = synchronized(FastDl) { FastDl.jobs.toList() }
        val keep = js.map { it.id }.toSet()
        cards.keys.retainAll(keep)
        if (js.isEmpty()) {
            list.addView(a.label(L.t("Aquí salen tus descargas. Cada una se baja en muchos pedazos a la vez y, si se corta el internet, sigue donde iba.",
                "Your downloads show up here. Each one downloads in many pieces at once and, if the internet drops, continues where it left off."), 14f, Pal.sub).apply {
                gravity = Gravity.CENTER; setPadding(20.dp, 30.dp, 20.dp, 30.dp); setLineSpacing(0f, 1.25f) }, lp(MATCH, WRAP))
            return
        }
        js.forEachIndexed { i, j ->
            val c = cards.getOrPut(j.id) { Card(j).also { it.root.popIn(i * 40L, 14f) } }
            (c.root.parent as? android.view.ViewGroup)?.removeView(c.root)
            list.addView(c.root, lp(MATCH, WRAP).m(b = 12.dp))
            c.update()
        }
    }

    private fun menu(v: View) {
        Dlg(a).title(L.t("Descarga rápida", "Fast download"))
            .option("check", L.t("Quitar las terminadas de la lista", "Remove finished from the list")) { FastDl.clearDone() }
            .option("folder", L.t("Abrir Descargas", "Open Downloads")) { a.push(FilesScreen(a, Mode.Folder(Sorter.downloads))) }
            .btn(L.t("Cerrar", "Close"), Pal.sub).show()
    }

    override fun resume() { showClip(); rebuild() }
    override fun back(): Boolean { closed(); return false }
    override fun closed() { h.removeCallbacks(loop); if (FastDl.onChange != null) FastDl.onChange = null }
}

/** La página de descarga abierta dentro de Best Files: tocas su botón de descargar y la descarga rápida atrapa el enlace real */
/** job = null: navegador normal; todo lo que descargues va a Descarga rápida y te quedas en la página */
class FastDlBrowser(a: MainActivity, private val job: FastDl.Job?) : Screen(a) {
    override val view = FrameLayout(a)
    private val web = android.webkit.WebView(a)
    private val sub = a.label("", 12.5f, Pal.sub, lines = 1)
    private val prog = View(a).apply { setBackgroundColor(Pal.accent); pivotX = 0f; scaleX = 0f }
    private var caught = false
    private val browse = job == null
    private var lastCaught = ""; private var lastAt = 0L
    private val addr = EditText(a).apply {
        textSize = 14.5f; setTextColor(Pal.text); setHintTextColor(Pal.sub); setSingleLine(); background = round(Pal.card2, 16f)
        hint = L.t("Busca o escribe una página", "Search or type a page"); setPadding(14.dp, 9.dp, 14.dp, 9.dp)
        inputType = InputType.TYPE_TEXT_VARIATION_URI; imeOptions = EditorInfo.IME_ACTION_GO; setSelectAllOnFocus(true)
        setOnEditorActionListener { _, _, _ -> openTyped(); true }
    }
    private fun openTyped() {
        val t = addr.text.toString().trim(); if (t.isEmpty()) return
        val u = when { t.startsWith("http://") || t.startsWith("https://") -> t; !t.contains(' ') && t.contains('.') -> "https://$t"; else -> "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t, "UTF-8") }
        (a.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(addr.windowToken, 0)
        addr.clearFocus(); web.loadUrl(u)
    }

    init {
        view.setBackgroundColor(Pal.bg)
        val col = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 10.dp, 6.dp); minimumHeight = 60.dp; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(a.iconBtn("close") { close() })
        if (browse) {
            bar.addView(addr, lp(0, WRAP, 1f).m(l = 2.dp, r = 2.dp))
            bar.addView(a.iconBtn("back", Pal.text, 40, 10) { if (web.canGoBack()) web.goBack() })
            bar.addView(a.iconBtn("download", Pal.accent, 40, 10) { close() })
        } else {
            val tt = a.vbox()
            tt.addView(a.label(L.t("Toca el botón de descargar", "Tap the download button"), 17f, Pal.text, true, 1))
            tt.addView(sub)
            bar.addView(tt, lp(0, WRAP, 1f).m(l = 4.dp))
            bar.addView(a.iconBtn("refresh") { web.reload() })
        }
        col.addView(bar, lp(MATCH, WRAP))
        col.addView(prog, lp(MATCH, 3.dp))
        col.addView(web, lp(MATCH, 0, 1f))
        view.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; loadWithOverviewMode = true; useWideViewPort = true
            setSupportMultipleWindows(true); javaScriptCanOpenWindowsAutomatically = false; builtInZoomControls = true; displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
        }
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(v: android.webkit.WebView, r: android.webkit.WebResourceRequest): Boolean {
                val u = r.url.toString()
                return !(u.startsWith("http://") || u.startsWith("https://"))   // intent:, market:... no se abren
            }
            override fun onPageStarted(v: android.webkit.WebView, url: String?, f: android.graphics.Bitmap?) {
                sub.text = try { URL(url).host } catch (_: Exception) { url ?: "" }
                if (browse && !addr.hasFocus()) addr.setText(url ?: "")
                if (browse && url != null) Prefs.sp.edit().putString("fdl_last_page", url).apply()
            }
        }
        web.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(v: android.webkit.WebView, p: Int) { prog.animate().scaleX(p / 100f).setDuration(150).start(); prog.alpha = if (p >= 100) 0f else 1f }
            // ventanas nuevas: solo si tocaste algo (los anuncios que se abren solos se bloquean)
            override fun onCreateWindow(v: android.webkit.WebView, dialog: Boolean, gesture: Boolean, msg: android.os.Message): Boolean {
                if (!gesture) return false
                val tmp = android.webkit.WebView(a)
                tmp.webViewClient = object : android.webkit.WebViewClient() {
                    override fun shouldOverrideUrlLoading(t: android.webkit.WebView, r: android.webkit.WebResourceRequest): Boolean {
                        val u = r.url.toString(); if (u.startsWith("http")) web.loadUrl(u); t.destroy(); return true
                    }
                }
                tmp.setDownloadListener { u, ua, cd, mime, len -> caught(u, ua, cd, mime, len); tmp.destroy() }
                (msg.obj as android.webkit.WebView.WebViewTransport).webView = tmp; msg.sendToTarget()
                return true
            }
        }
        web.setDownloadListener { u, ua, cd, mime, len -> caught(u, ua, cd, mime, len) }
        if (job != null) web.loadUrl(job.url) else web.loadUrl(Prefs.sp.getString("fdl_last_page", null) ?: "https://www.google.com")
        if (job != null && !Prefs.sp.getBoolean("fdl_pagetip", false)) {
            Prefs.sp.edit().putBoolean("fdl_pagetip", true).apply()
            Snack.show(view, L.t("Este enlace era la página. Toca su botón de descargar y Best Files lo baja rápido.", "This link was the page. Tap its download button and Best Files downloads it fast."))
        }
    }

    private fun caught(url: String, ua: String?, disp: String?, mime: String?, len: Long) {
        if (caught) return
        if (!url.startsWith("http")) { a.toast(L.t("Esta página arma el archivo de otra forma. Bájalo con Chrome.", "This page builds the file another way. Download it with Chrome.")); return }
        if (browse) {
            // navegador: se agrega a la fila y te quedas en la página
            if (url == lastCaught && System.currentTimeMillis() - lastAt < 4000) return
            lastCaught = url; lastAt = System.currentTimeMillis()
            val ck0 = android.webkit.CookieManager.getInstance().getCookie(url) ?: ""
            val nm = FastDl.guessName(url, disp, mime).takeIf { it != L.t("descarga", "download") } ?: android.webkit.URLUtil.guessFileName(url, disp, mime)
            Handler(Looper.getMainLooper()).post {
                FastDl.add(a, url, cookie = ck0, referer = web.url ?: "", ua = ua ?: web.settings.userAgentString, name = nm, size = len)
                Snack.show(view, L.t("Bajando rápido: ", "Downloading fast: ") + nm, L.t("Ver", "See")) { close() }
            }
            return
        }
        caught = true
        val job = job ?: return
        val ck = android.webkit.CookieManager.getInstance().getCookie(url) ?: ""
        val name = android.webkit.URLUtil.guessFileName(url, disp, mime)
        Handler(Looper.getMainLooper()).post {
            FastDl.remove(job, false)
            FastDl.add(a, url, cookie = ck, referer = web.url ?: job.url, ua = ua ?: web.settings.userAgentString, name = FastDl.guessName(url, disp, mime).takeIf { it != L.t("descarga", "download") } ?: name, size = len)
            a.toast(L.t("Descargando ", "Downloading ") + name)
            close()
        }
    }

    private var closing = false
    private fun close() { closing = true; a.onBackPressed() }
    override fun back(): Boolean {
        if (!caught && !closing && web.canGoBack()) { web.goBack(); return true }
        android.webkit.CookieManager.getInstance().flush()
        try { web.stopLoading(); web.destroy() } catch (_: Exception) {}
        return false
    }
}

/** Despierta las descargas programadas (y las vuelve a programar al prender el teléfono) */
class FastDlAlarm : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Prefs.init(c.applicationContext); L.update()
        if (i.action == "fdl_at") FastDl.due(c) else FastDl.schedule(c)
    }
}

/** Botón en Ajustes rápidos: baja lo que tengas copiado sin abrir la app */
class FastDlTile : BaseTile() {
    override val label get() = L.t("Descarga rápida", "Fast download")
    override fun onClick() {
        val i = Intent(this, FastDlClipActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7320, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
    }
}

/** Ventana invisible: Android solo deja leer lo copiado a la app que está enfrente */
class FastDlClipActivity : Activity() {
    private var done = false
    override fun onCreate(b: Bundle?) { super.onCreate(b); Prefs.init(applicationContext); L.update() }
    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (!has || done) return
        done = true
        val text = try { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(this) } catch (_: Exception) { null }
        val urls = FastDl.findUrls(text)
        if (urls.isEmpty()) {
            android.widget.Toast.makeText(this, L.t("No tienes un enlace copiado", "You don't have a link copied"), android.widget.Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, MainActivity::class.java).putExtra("fastdl", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } else {
            FastDl.load()
            val fresh = urls.filter { u -> FastDl.jobs.none { it.url == u && it.st != FastDl.St.DONE } }
            fresh.forEach { FastDl.add(applicationContext, it) }
            android.widget.Toast.makeText(this, if (fresh.isEmpty()) L.t("Ese enlace ya se está bajando", "That link is already downloading")
                else if (fresh.size == 1) L.t("Bajando rápido el enlace copiado", "Fast-downloading the copied link") else L.t("Bajando ${fresh.size} enlaces", "Downloading ${fresh.size} links"), android.widget.Toast.LENGTH_SHORT).show()
        }
        finish(); overridePendingTransition(0, 0)
    }
}

/** Mira las descargas que empieza Chrome (u otra app) y ofrece bajarlas aquí más rápido */
object FastDlCatch {
    private val shown = HashMap<Long, Int>()
    fun check(c: Context, seen: MutableSet<Long>) {
        if (Build.VERSION.SDK_INT < 29 || !FastDl.catchOn) return
        FastDl.load()
        val uri = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val proj = arrayOf(android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.DISPLAY_NAME, android.provider.MediaStore.DownloadColumns.DOWNLOAD_URI,
            android.provider.MediaStore.DownloadColumns.REFERER_URI, android.provider.MediaStore.MediaColumns.OWNER_PACKAGE_NAME, android.provider.MediaStore.MediaColumns.IS_PENDING)
        val args = Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, android.provider.MediaStore.MediaColumns.DATE_ADDED + " >= ?")
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf((System.currentTimeMillis() / 1000 - 600).toString()))
            if (Build.VERSION.SDK_INT >= 30) putInt(android.provider.MediaStore.QUERY_ARG_MATCH_PENDING, android.provider.MediaStore.MATCH_INCLUDE)
        }
        @Suppress("DEPRECATION")
        val q = if (Build.VERSION.SDK_INT >= 30) uri else android.provider.MediaStore.setIncludePending(uri)
        val pendingNow = HashSet<Long>()
        c.contentResolver.query(q, proj, args, null)?.use { cur ->
            while (cur.moveToNext()) {
                val id = cur.getLong(0); val name = cur.getString(1) ?: continue
                val url = cur.getString(2) ?: continue; val ref = cur.getString(3) ?: ""
                val owner = cur.getString(4) ?: ""; val pending = cur.getInt(5) == 1
                if (!pending) continue
                pendingNow += id
                if (id in seen || owner == c.packageName || !(url.startsWith("http://") || url.startsWith("https://"))) continue
                seen += id
                if (FastDl.jobs.any { it.url == url && it.st != FastDl.St.DONE }) continue
                notify(c, id, name, url, ref, owner)
            }
        }
        // las que ya terminaron en Chrome: se quita el aviso
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shown.keys.filter { it !in pendingNow }.forEach { nm.cancel(shown.remove(it)!!) }
    }

    private fun notify(c: Context, id: Long, name: String, url: String, ref: String, owner: String) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("fdl_catch", L.t("Descargas de Chrome", "Chrome downloads"), NotificationManager.IMPORTANCE_HIGH))
        val nid = 7500 + (id and 0xFF).toInt()
        val app = try { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(owner, 0)).toString() } catch (_: Exception) { "Chrome" }
        val go = PendingIntent.getActivity(c, nid, Intent(c, FastDlShareActivity::class.java).putExtra(Intent.EXTRA_TEXT, url).putExtra("referer", ref).putExtra("name", name).putExtra("noti", nid)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, "fdl_catch") else @Suppress("DEPRECATION") Notification.Builder(c))
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(L.t("$app está bajando ", "$app is downloading ") + name)
            .setContentText(L.t("¿Bajarlo aquí con muchas conexiones? Luego cancela la de $app.", "Download it here with many connections? Then cancel the one in $app."))
            .setStyle(Notification.BigTextStyle().bigText(L.t("¿Bajarlo aquí con muchas conexiones? Suele ir más rápido. Luego cancela la descarga de $app para no bajarlo dos veces.", "Download it here with many connections? It's usually faster. Then cancel the download in $app so it isn't downloaded twice.")))
            .setAutoCancel(true).setContentIntent(go)
            .addAction(Notification.Action.Builder(null, L.t("Bajar rápido", "Download fast"), go).build())
            .build()
        try { nm.notify(nid, n); shown[id] = nid } catch (_: Exception) {}
    }
}
