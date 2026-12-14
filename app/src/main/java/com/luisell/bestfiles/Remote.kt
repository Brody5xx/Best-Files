package com.luisell.bestfiles

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Pequeño servidor web: ver, bajar y subir archivos del teléfono desde la PC (mismo Wi-Fi) */
class WebServer(val ctx: Context) {
    val token: String = (1..6).map { "abcdefghjkmnpqrstuvwxyz23456789"[SecureRandom().nextInt(31)] }.joinToString("")
    var port = 0
    /** Modo "enviar a otro teléfono": solo se ven estos archivos */
    var shareFiles: List<File>? = null
    /** Modo "recibir de otro teléfono": solo se puede subir a esta carpeta */
    var receiveDir: File? = null
    var onReceived: ((File) -> Unit)? = null
    private var ss: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()
    @Volatile private var running = false

    fun start(): Boolean {
        for (p in listOf(8080, 8181, 8282, 8888, 9090)) {
            try { ss = ServerSocket(p); port = p; break } catch (_: Exception) {}
        }
        val s = ss ?: return false
        running = true
        Thread {
            while (running) {
                try { val c = s.accept(); pool.execute { handle(c) } } catch (_: Exception) { if (!running) break }
            }
        }.start()
        return true
    }

    fun stop() { running = false; try { ss?.close() } catch (_: Exception) {}; pool.shutdownNow() }

    companion object {
        fun ip(): String? {
            try {
                var best: String? = null
                for (ni in NetworkInterface.getNetworkInterfaces()) {
                    if (!ni.isUp || ni.isLoopback) continue
                    for (a in ni.inetAddresses) if (a is Inet4Address && a.isSiteLocalAddress) {
                        if (ni.name.startsWith("wlan") || ni.name.startsWith("ap") || ni.name.startsWith("swlan")) return a.hostAddress
                        if (best == null) best = a.hostAddress
                    }
                }
                return best
            } catch (_: Exception) { return null }
        }
    }

    private fun readLine(i: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = i.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > 16000) return null
        }
    }

    private fun roots() = listOf(Storage.root) + Storage.others(ctx)
    private fun allowed(f: File): Boolean { val c = f.canonicalPath; return roots().any { c == it.canonicalPath || c.startsWith(it.canonicalPath + "/") } }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun handle(sock: Socket) {
        sock.use { s ->
            try {
                s.soTimeout = 30000
                val inp = BufferedInputStream(s.getInputStream(), 64 * 1024)
                val out = BufferedOutputStream(s.getOutputStream(), 64 * 1024)
                val req = readLine(inp) ?: return
                val parts = req.split(" ")
                if (parts.size < 2) return
                val method = parts[0]; val full = parts[1]
                val headers = HashMap<String, String>()
                while (true) { val l = readLine(inp) ?: break; if (l.isEmpty()) break; val i = l.indexOf(':'); if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim() }
                val path = full.substringBefore('?')
                val q = HashMap<String, String>()
                full.substringAfter('?', "").split('&').forEach { kv -> val i = kv.indexOf('='); if (i > 0) q[kv.substring(0, i)] = URLDecoder.decode(kv.substring(i + 1), "UTF-8") }
                val castPath = if (path.startsWith("/c/$token/")) URLDecoder.decode(path.removePrefix("/c/$token").replace("+", "%2B"), "UTF-8") else null
                val cookieOk = (headers["cookie"] ?: "").contains("bf=$token") || castPath != null
                if (q["k"] != token && !cookieOk) { text(out, 403, L.t("Acceso denegado. Usa la dirección completa que aparece en la app.", "Access denied. Use the full address shown in the app.")); return }
                val setCookie = if (!cookieOk) "Set-Cookie: bf=$token; Path=/; HttpOnly\r\n" else ""
                shareFiles?.let { files ->
                    when (path) {
                        "/f" -> files.getOrNull(q["i"]?.toIntOrNull() ?: -1)?.let { send(out, it, headers["range"], q["dl"] == "1", setCookie, method == "HEAD") } ?: text(out, 404, "No")
                        "/all" -> zipList(out, files)
                        else -> sharePage(out, files, setCookie)
                    }
                    return
                }
                receiveDir?.let { rd ->
                    if (method == "POST" && path == "/up") { upload(inp, headers, rd); redirect(out, "/?ok=1", setCookie) }
                    else receivePage(out, setCookie, q["ok"] == "1")
                    return
                }
                val target = File(castPath ?: q["p"] ?: Storage.root.absolutePath)
                if (!allowed(target)) { text(out, 404, "No"); return }
                when {
                    method == "POST" && path == "/up" -> { upload(inp, headers, target); redirect(out, "/?p=" + enc(target.absolutePath), setCookie) }
                    path == "/zip" && target.isDirectory -> zip(out, target)
                    target.isDirectory -> page(out, target, setCookie)
                    target.isFile -> send(out, target, headers["range"], q["dl"] == "1", setCookie, method == "HEAD")
                    else -> text(out, 404, L.t("No encontrado", "Not found"))
                }
            } catch (_: Exception) {}
        }
    }

    private fun text(o: OutputStream, code: Int, msg: String) {
        val b = msg.toByteArray()
        o.write("HTTP/1.1 $code OK\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); o.write(b); o.flush()
    }

    private fun redirect(o: OutputStream, to: String, cookie: String) {
        o.write("HTTP/1.1 303 See Other\r\nLocation: $to\r\n${cookie}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); o.flush()
    }

    private fun send(o: OutputStream, f: File, range: String?, dl: Boolean, cookie: String, head: Boolean = false) {
        val len = f.length()
        var start = 0L; var end = len - 1; var partial = false
        if (range != null && range.startsWith("bytes=")) {
            val r = range.removePrefix("bytes=").split('-')
            start = r[0].toLongOrNull() ?: 0L
            end = r.getOrNull(1)?.toLongOrNull() ?: (len - 1)
            if (end >= len) end = len - 1
            partial = true
        }
        val count = (end - start + 1).coerceAtLeast(0)
        val disp = (if (dl) "attachment" else "inline") + "; filename*=UTF-8''" + enc(f.name).replace("+", "%20")
        val h = StringBuilder()
        h.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        h.append("Content-Type: ${mimeOf(f.name).let { if (it == "*/*") "application/octet-stream" else it }}\r\n")
        h.append("Content-Length: $count\r\nAccept-Ranges: bytes\r\nContent-Disposition: $disp\r\n").append(cookie)
        if (partial) h.append("Content-Range: bytes $start-$end/$len\r\n")
        h.append("transferMode.dlna.org: ").append(if (kindOf(f.name, false) == Kind.IMAGE) "Interactive" else "Streaming").append("\r\n")
        h.append("contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\n")
        h.append("Connection: close\r\n\r\n")
        o.write(h.toString().toByteArray())
        if (head) { o.flush(); return }
        FileInputStream(f).use { i ->
            i.skip(start)
            val buf = ByteArray(128 * 1024); var left = count
            while (left > 0) { val n = i.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) break; o.write(buf, 0, n); left -= n }
        }
        o.flush()
    }

    private fun zip(o: OutputStream, d: File) {
        o.write(("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Disposition: attachment; filename*=UTF-8''" +
            enc(d.name + ".zip").replace("+", "%20") + "\r\nConnection: close\r\n\r\n").toByteArray())
        val zo = ZipOutputStream(o)
        fun add(f: File, p: String) {
            if (f.isDirectory) { for (c in f.listFiles() ?: emptyArray()) add(c, "$p/${c.name}") }
            else { zo.putNextEntry(ZipEntry(p)); FileInputStream(f).use { it.copyTo(zo, 128 * 1024) }; zo.closeEntry() }
        }
        add(d, d.name); zo.finish(); o.flush()
    }

    /** Recibe archivos subidos desde la PC (formulario multipart) */
    private fun upload(inp: InputStream, headers: Map<String, String>, dir: File) {
        val ct = headers["content-type"] ?: return
        val boundary = ct.substringAfter("boundary=", "").trim('"')
        if (boundary.isEmpty() || !dir.isDirectory) return
        val delim = "\r\n--$boundary".toByteArray()
        val fail = IntArray(delim.size)
        run { var k = 0; for (i in 1 until delim.size) { while (k > 0 && delim[i] != delim[k]) k = fail[k - 1]; if (delim[i] == delim[k]) k++; fail[i] = k } }
        readLine(inp) // primera línea: --boundary
        while (true) {
            var name: String? = null
            while (true) {
                val l = readLine(inp) ?: return
                if (l.isEmpty()) break
                if (l.lowercase().startsWith("content-disposition")) name = Regex("filename=\"([^\"]*)\"").find(l)?.groupValues?.get(1)
            }
            val fname = name?.substringAfterLast('/')?.substringAfterLast('\\')
            val target = if (!fname.isNullOrBlank()) Ops.unique(dir, fname) else null
            val sink: OutputStream = if (target != null) BufferedOutputStream(FileOutputStream(target), 256 * 1024) else object : OutputStream() { override fun write(b: Int) {} }
            var found = false
            sink.use { os ->
                var j = 0
                while (true) {
                    val b = inp.read(); if (b < 0) break
                    val by = b.toByte()
                    while (j > 0 && by != delim[j]) { val keep = j - fail[j - 1]; os.write(delim, 0, keep); j = fail[j - 1] }
                    if (by == delim[j]) { j++; if (j == delim.size) { found = true; break } } else os.write(b)
                }
            }
            if (target != null) onReceived?.invoke(target)
            if (!found) return
            val a = inp.read(); val b = inp.read()
            if (a == '-'.code && b == '-'.code) return
        }
    }

    private fun html(o: OutputStream, body: String, cookie: String) {
        val b = ("<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Best Files</title><style>" +
            "body{margin:0;font-family:system-ui,Roboto,sans-serif;background:#F4F6FA;color:#15181E}.top{background:linear-gradient(135deg,#4C8DFF,#6A3DF5);color:#fff;padding:26px 22px}" +
            ".top h1{margin:0;font-size:24px}.top p{margin:6px 0 0;opacity:.9}.wrap{max-width:640px;margin:18px auto;padding:0 14px}.card{background:#fff;border-radius:18px;padding:8px;box-shadow:0 2px 10px #0001}" +
            ".row{display:flex;align-items:center;gap:12px;padding:12px}.n{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.s{color:#6B7280;font-size:13px}" +
            ".btn{display:inline-block;background:#3D7BFF;color:#fff;border:0;border-radius:14px;padding:12px 18px;font-size:15px;text-decoration:none;cursor:pointer}" +
            ".big{display:block;text-align:center;margin:14px 0;padding:16px;font-size:17px}input[type=file]{width:100%;padding:18px 0;font-size:16px}.ok{background:#E7F8EF;color:#167A4B;border-radius:14px;padding:14px;margin-bottom:14px}" +
            "</style></head><body>$body</body></html>").toByteArray()
        o.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\n${cookie}Connection: close\r\n\r\n".toByteArray())
        o.write(b); o.flush()
    }

    private fun sharePage(o: OutputStream, files: List<File>, cookie: String) {
        val sb = StringBuilder("<div class='top'><h1>Best Files</h1><p>${L.t("Te enviaron", "Sent to you")}: ${fmtItems(files.size).lowercase()} · ${fmtSize(files.sumOf { it.length() })}</p></div><div class='wrap'>")
        if (files.size > 1) sb.append("<a class='btn big' href='/all'>${L.t("Descargar todo (ZIP)", "Download all (ZIP)")}</a>")
        sb.append("<div class='card'>")
        files.forEachIndexed { i, f ->
            sb.append("<div class='row'>$fileSvg<div class='n'>${esc(f.name)}<div class='s'>${fmtSize(f.length())}</div></div><a class='btn' href='/f?i=$i&dl=1'>${L.t("Descargar", "Download")}</a></div>")
        }
        sb.append("</div></div>")
        html(o, sb.toString(), cookie)
    }

    private fun receivePage(o: OutputStream, cookie: String, ok: Boolean) {
        val sb = StringBuilder("<div class='top'><h1>Best Files</h1><p>${L.t("Envía archivos a este teléfono", "Send files to this phone")}</p></div><div class='wrap'>")
        if (ok) sb.append("<div class='ok'>${L.t("Listo, los archivos llegaron. Puedes enviar más.", "Done, the files arrived. You can send more.")}</div>")
        sb.append("<div class='card' style='padding:18px'><form method='post' enctype='multipart/form-data' action='/up'>")
        sb.append("<input type='file' name='f' multiple required><button class='btn big' style='width:100%' type='submit'>${L.t("Enviar", "Send")}</button></form></div></div>")
        html(o, sb.toString(), cookie)
    }

    private fun zipList(o: OutputStream, files: List<File>) {
        o.write("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Disposition: attachment; filename=\"BestFiles.zip\"\r\nConnection: close\r\n\r\n".toByteArray())
        val zo = ZipOutputStream(o)
        fun add(f: File, p: String) {
            if (f.isDirectory) { for (c in f.listFiles() ?: emptyArray()) add(c, "$p/${c.name}") }
            else { zo.putNextEntry(ZipEntry(p)); FileInputStream(f).use { it.copyTo(zo, 128 * 1024) }; zo.closeEntry() }
        }
        for (f in files) add(f, f.name)
        zo.finish(); o.flush()
    }

    private val folderSvg = "<svg viewBox='0 0 24 24' width='26' height='26'><path fill='#F5A524' d='M3 6.5Q3 5 4.5 5h5l2 2h8Q21 7 21 8.5v9Q21 19 19.5 19h-15Q3 19 3 17.5z'/></svg>"
    private val fileSvg = "<svg viewBox='0 0 24 24' width='26' height='26'><path fill='none' stroke='#8B95A5' stroke-width='1.8' stroke-linejoin='round' d='M6.5 3H14l5 5v11.5q0 1.5-1.5 1.5h-11Q5 21 5 19.5v-15Q5 3 6.5 3zM14 3v5h5'/></svg>"

    private fun page(o: OutputStream, d: File, cookie: String) {
        val list = (d.listFiles() ?: emptyArray()).filter { Prefs.hidden || !it.name.startsWith(".") }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>Best Files</title><style>")
        sb.append("body{margin:0;font-family:system-ui,Segoe UI,Roboto,sans-serif;background:#F4F6FA;color:#15181E}")
        sb.append(".top{background:linear-gradient(135deg,#4C8DFF,#6A3DF5);color:#fff;padding:22px 28px}.top h1{margin:0;font-size:24px}.crumbs{margin-top:8px;opacity:.9}.crumbs a{color:#fff}")
        sb.append(".wrap{max-width:980px;margin:20px auto;padding:0 16px}.card{background:#fff;border-radius:18px;padding:8px;box-shadow:0 2px 10px #0001}")
        sb.append(".row{display:flex;align-items:center;gap:14px;padding:10px 12px;border-radius:12px;text-decoration:none;color:inherit}.row:hover{background:#EEF2FA}")
        sb.append(".n{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.s{color:#6B7280;font-size:13px;min-width:90px;text-align:right}.dl{color:#3D7BFF;font-size:13px;text-decoration:none;padding:4px 8px}")
        sb.append(".bar{display:flex;gap:10px;flex-wrap:wrap;margin-bottom:14px}.btn{background:#3D7BFF;color:#fff;border:0;border-radius:12px;padding:10px 16px;font-size:14px;cursor:pointer;text-decoration:none}.btn2{background:#fff;color:#3D7BFF;border:1px solid #D5DDF0}")
        sb.append("</style></head><body><div class='top'><h1>Best Files</h1><div class='crumbs'>")
        val root = Storage.rootOf(d, ctx)
        val chain = ArrayList<File>(); var f: File? = d
        while (f != null) { chain.add(0, f); if (f.absolutePath == root.absolutePath) break; f = f.parentFile }
        chain.forEachIndexed { i, c ->
            if (i > 0) sb.append(" / ")
            sb.append("<a href='/?p=${enc(c.absolutePath)}'>${esc(if (i == 0) Storage.label(c, ctx) else c.name)}</a>")
        }
        sb.append("</div></div><div class='wrap'><div class='bar'>")
        sb.append("<form method='post' enctype='multipart/form-data' action='/up?p=${enc(d.absolutePath)}' style='display:flex;gap:8px;align-items:center'>")
        sb.append("<input type='file' name='f' multiple required><button class='btn' type='submit'>${L.t("Subir aquí", "Upload here")}</button></form>")
        sb.append("<a class='btn btn2' href='/zip?p=${enc(d.absolutePath)}'>${L.t("Descargar carpeta (ZIP)", "Download folder (ZIP)")}</a></div><div class='card'>")
        if (d.absolutePath != root.absolutePath) d.parentFile?.let { sb.append("<a class='row' href='/?p=${enc(it.absolutePath)}'>$folderSvg<span class='n'>..</span></a>") }
        if (list.isEmpty()) sb.append("<div class='row'><span class='n' style='color:#6B7280'>${L.t("Carpeta vacía", "Empty folder")}</span></div>")
        for (c in list) {
            val href = "/?p=${enc(c.absolutePath)}"
            sb.append("<div class='row'><a class='row' style='flex:1;padding:0' href='$href'>${if (c.isDirectory) folderSvg else fileSvg}<span class='n'>${esc(c.name)}</span></a>")
            if (c.isFile) sb.append("<span class='s'>${fmtSize(c.length())}</span><a class='dl' href='$href&dl=1'>${L.t("Bajar", "Download")}</a>")
            sb.append("</div>")
        }
        sb.append("</div></div></body></html>")
        val b = sb.toString().toByteArray()
        o.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\n${cookie}Connection: close\r\n\r\n".toByteArray())
        o.write(b); o.flush()
    }
}

/** Pantalla "Acceso desde PC" */
class RemoteScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private var server: WebServer? = null
    private val urlT = a.label("", 21f, Pal.text, true).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }
    private val stateT = a.label("", 14f, Pal.sub).apply { gravity = Gravity.CENTER }
    private val btn = a.label("", 16f, Color.WHITE, true)
    private val ring = View(a)
    private var pulse: ObjectAnimator? = null

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Acceso desde PC", "PC access"), 20f, Pal.text, true), lp(0, WRAP, 1f).m(l = 4.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(22.dp, 10.dp, 22.dp, 30.dp) }
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        val icBox = FrameLayout(a)
        ring.background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Pal.accentSoft) }
        icBox.addView(ring, FrameLayout.LayoutParams(150.dp, 150.dp, Gravity.CENTER))
        val circle = FrameLayout(a).apply { background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Pal.accent) }; elevation = 8f.dp }
        circle.addView(ImageView(a).apply { setImageDrawable(Ic("pc", Color.WHITE)) }, FrameLayout.LayoutParams(46.dp, 46.dp, Gravity.CENTER))
        icBox.addView(circle, FrameLayout.LayoutParams(100.dp, 100.dp, Gravity.CENTER))
        col.addView(icBox, lp(170.dp, 170.dp).m(t = 10.dp))
        col.addView(stateT, lp(MATCH, WRAP).m(t = 10.dp))
        val card = a.vbox().apply { background = round(Pal.card, 22f); setPadding(18.dp, 20.dp, 18.dp, 14.dp); gravity = Gravity.CENTER_HORIZONTAL }
        card.addView(urlT, lp(MATCH, WRAP))
        card.addView(a.label(L.t("Copiar dirección", "Copy address"), 14.5f, Pal.accent, true).apply {
            setPadding(16.dp, 12.dp, 16.dp, 12.dp); background = ripple(null, 14f)
            setOnClickListener {
                (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", urlT.text))
                Snack.show(view, L.t("Dirección copiada", "Address copied"))
            }
        }, lp(WRAP, WRAP).m(t = 8.dp))
        col.addView(card, lp(MATCH, WRAP).m(t = 18.dp))
        val steps = listOf(
            L.t("Conecta la PC y el teléfono al mismo Wi-Fi.", "Connect the PC and the phone to the same Wi-Fi."),
            L.t("En la PC abre el navegador (Chrome, Edge...) y escribe la dirección de arriba.", "On the PC open a browser (Chrome, Edge...) and type the address above."),
            L.t("Ahí puedes ver, bajar y subir archivos. Deja esta pantalla abierta mientras lo usas.", "You can browse, download and upload files there. Keep this screen open while you use it."),
        )
        steps.forEachIndexed { i, s ->
            val r = a.hbox().apply { gravity = Gravity.TOP }
            r.addView(a.label("${i + 1}", 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = round(Pal.accent, 12f) }, lp(24.dp, 24.dp).m(r = 12.dp))
            r.addView(a.label(s, 14.5f, Pal.text).apply { setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }, lp(0, WRAP, 1f))
            col.addView(r, lp(MATCH, WRAP).m(t = if (i == 0) 22.dp else 12.dp))
        }
        btn.apply { gravity = Gravity.CENTER; setPadding(20.dp, 16.dp, 20.dp, 16.dp); setOnClickListener { if (server == null) start() else stop() }; press() }
        col.addView(btn, lp(MATCH, WRAP).m(t = 26.dp))
        for (i in 0 until col.childCount) col.getChildAt(i).popIn(50L * i, 16f)
        start()
    }

    private fun start() {
        val ip = WebServer.ip()
        if (ip == null) { show(false, L.t("Conéctate a una red Wi-Fi primero", "Connect to a Wi-Fi network first")); return }
        val s = WebServer(a)
        if (!s.start()) { show(false, L.t("No se pudo iniciar", "Couldn't start")); return }
        server = s
        urlT.text = "http://$ip:${s.port}/?k=${s.token}"
        a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        show(true, L.t("Activo  ·  la dirección cambia cada vez por seguridad", "Active  ·  the address changes every time for security"))
    }

    private fun stop() {
        server?.stop(); server = null
        a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        show(false, L.t("Detenido", "Stopped"))
    }

    private fun show(on: Boolean, state: String) {
        stateT.text = state
        btn.text = if (on) L.t("Detener", "Stop") else L.t("Iniciar", "Start")
        btn.background = ripple(round(if (on) Pal.danger else Pal.accent, 18f), 18f)
        if (!on) urlT.text = "—"
        pulse?.cancel()
        if (on) {
            pulse = ObjectAnimator.ofPropertyValuesHolder(ring,
                android.animation.PropertyValuesHolder.ofFloat("scaleX", 0.7f, 1.1f),
                android.animation.PropertyValuesHolder.ofFloat("scaleY", 0.7f, 1.1f),
                android.animation.PropertyValuesHolder.ofFloat("alpha", 1f, 0f)).apply { duration = 1600; repeatCount = ValueAnimator.INFINITE; start() }
        } else { ring.alpha = 0f }
    }

    override fun back(): Boolean { stop(); return false }
}
