package com.luisell.bestfiles

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.animation.AlphaAnimation
import android.view.animation.AnimationSet
import android.view.animation.DecelerateInterpolator
import android.view.animation.LayoutAnimationController
import android.view.animation.OvershootInterpolator
import android.view.animation.TranslateAnimation
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPSClient
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Properties
import java.util.concurrent.TimeUnit

// ---------- Conexiones guardadas ----------
class Conn(
    val id: String, val type: String, val name: String, val host: String, val port: Int,
    val user: String, val pass: String, val path: String, val domain: String,
) {
    fun json() = JSONObject().put("id", id).put("type", type).put("name", name).put("host", host).put("port", port)
        .put("user", user).put("pass", pass).put("path", path).put("domain", domain)
    val typeLabel get() = when (type) { "smb" -> "LAN"; "ftp" -> "FTP"; "ftps" -> "FTPS"; "adb" -> "TV"; else -> "WebDAV" }
    val icon get() = when (type) { "smb" -> "lan"; "webdav" -> "cloud"; "adb" -> "tv"; else -> "server" }
    val color get() = when (type) { "smb" -> 0xFF3D7BFF.toInt(); "webdav" -> 0xFF0EA5E9.toInt(); else -> 0xFF10B981.toInt() }
    companion object {
        fun from(o: JSONObject) = Conn(o.getString("id"), o.getString("type"), o.optString("name"), o.optString("host"), o.optInt("port"),
            o.optString("user"), o.optString("pass"), o.optString("path", "/"), o.optString("domain"))
    }
}

object Conns {
    fun list(): List<Conn> = try { JSONArray(Prefs.sp.getString("conns", "[]")).let { a -> (0 until a.length()).map { Conn.from(a.getJSONObject(it)) } } } catch (_: Exception) { emptyList() }
    fun save(c: Conn) { val l = list().filter { it.id != c.id } + c; store(l) }
    fun remove(c: Conn) = store(list().filter { it.id != c.id })
    private fun store(l: List<Conn>) { val a = JSONArray(); l.forEach { a.put(it.json()) }; Prefs.sp.edit().putString("conns", a.toString()).apply() }
}

// ---------- Archivos remotos ----------
class RItem(val name: String, val path: String, val isDir: Boolean, val size: Long, val modified: Long)

interface RemoteFs {
    fun list(path: String): List<RItem>
    fun read(path: String): InputStream
    fun write(dir: String, name: String, size: Long, input: InputStream, job: Job)
    fun mkdir(dir: String, name: String)
    fun delete(item: RItem)
    fun rename(item: RItem, newName: String)
    fun close()
}

fun parentOf(p: String): String {
    val t = p.trimEnd('/')
    val i = t.lastIndexOf('/')
    return if (i <= 0) "/" else t.substring(0, i + 1)
}

private fun pump(i: InputStream, o: OutputStream, job: Job) {
    val buf = ByteArray(128 * 1024)
    while (true) { job.check(); val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); job.done += n }
}

/** LAN: carpetas compartidas de Windows, Mac, Linux o discos de red (SMB) */
class SmbFs(val c: Conn) : RemoteFs {
    private val ctx: jcifs.CIFSContext
    init {
        val p = Properties().apply {
            setProperty("jcifs.smb.client.minVersion", "SMB1")
            setProperty("jcifs.smb.client.maxVersion", "SMB311")
            setProperty("jcifs.smb.client.responseTimeout", "20000")
            setProperty("jcifs.smb.client.soTimeout", "35000")
            setProperty("jcifs.smb.client.connTimeout", "8000")
            setProperty("jcifs.resolveOrder", "DNS,BCAST")
        }
        val base = jcifs.context.BaseContext(jcifs.config.PropertyConfiguration(p))
        ctx = if (c.user.isBlank()) base.withGuestCrendentials()
        else base.withCredentials(jcifs.smb.NtlmPasswordAuthenticator(c.domain.ifBlank { null }, c.user, c.pass))
    }
    private fun url(path: String) = "smb://${c.host}${if (c.port > 0 && c.port != 445) ":${c.port}" else ""}$path"
    private fun f(path: String) = jcifs.smb.SmbFile(url(path), ctx)

    override fun list(path: String): List<RItem> {
        val d = f(if (path.endsWith("/")) path else "$path/")
        return d.listFiles().mapNotNull { x ->
            val n = x.name.trimEnd('/')
            if (path == "/" && n.endsWith("$")) return@mapNotNull null
            val dir = x.name.endsWith("/")
            RItem(n, path.trimEnd('/') + "/" + n + (if (dir) "/" else ""), dir, if (dir) 0 else try { x.length() } catch (_: Exception) { 0 }, try { x.lastModified() } catch (_: Exception) { 0 })
        }
    }
    override fun read(path: String): InputStream = f(path).inputStream
    override fun write(dir: String, name: String, size: Long, input: InputStream, job: Job) { f(dir + name).openOutputStream().use { pump(input, it, job) } }
    override fun mkdir(dir: String, name: String) = f("$dir$name/").mkdir()
    override fun delete(item: RItem) = f(item.path).delete()
    override fun rename(item: RItem, newName: String) = f(item.path).renameTo(f(parentOf(item.path) + newName + if (item.isDir) "/" else ""))
    override fun close() { try { ctx.close() } catch (_: Exception) {} }
}

/** FTP / FTPS */
class FtpFs(val c: Conn) : RemoteFs {
    private val ftp: FTPClient = if (c.type == "ftps") FTPSClient(false) else FTPClient()
    init {
        ftp.controlEncoding = "UTF-8"
        ftp.connectTimeout = 10000
        ftp.setDefaultTimeout(20000)
        ftp.connect(c.host, if (c.port > 0) c.port else 21)
        if (!ftp.login(c.user.ifBlank { "anonymous" }, c.pass.ifBlank { if (c.user.isBlank()) "guest@" else "" })) { ftp.disconnect(); throw IOException(L.t("Usuario o contraseña incorrectos", "Wrong user or password")) }
        if (ftp is FTPSClient) { ftp.execPBSZ(0); ftp.execPROT("P") }
        ftp.enterLocalPassiveMode()
        ftp.setFileType(FTP.BINARY_FILE_TYPE)
        ftp.soTimeout = 30000
    }
    @Synchronized override fun list(path: String): List<RItem> =
        ftp.listFiles(path).filter { it.name != "." && it.name != ".." }.map {
            val dir = it.isDirectory
            RItem(it.name, path.trimEnd('/') + "/" + it.name + (if (dir) "/" else ""), dir, it.size, it.timestamp?.timeInMillis ?: 0)
        }
    @Synchronized override fun read(path: String): InputStream {
        val s = ftp.retrieveFileStream(path) ?: throw IOException(ftp.replyString)
        return object : java.io.FilterInputStream(s) {
            override fun close() { super.close(); ftp.completePendingCommand() }
        }
    }
    @Synchronized override fun write(dir: String, name: String, size: Long, input: InputStream, job: Job) {
        val o = ftp.storeFileStream(dir + name) ?: throw IOException(ftp.replyString)
        o.use { pump(input, it, job) }
        ftp.completePendingCommand()
    }
    @Synchronized override fun mkdir(dir: String, name: String) { if (!ftp.makeDirectory(dir + name)) throw IOException(ftp.replyString) }
    @Synchronized override fun delete(item: RItem) {
        if (item.isDir) { for (x in list(item.path)) delete(x); ftp.removeDirectory(item.path.trimEnd('/')) }
        else if (!ftp.deleteFile(item.path)) throw IOException(ftp.replyString)
    }
    @Synchronized override fun rename(item: RItem, newName: String) { if (!ftp.rename(item.path.trimEnd('/'), parentOf(item.path) + newName)) throw IOException(ftp.replyString) }
    override fun close() { try { ftp.logout(); ftp.disconnect() } catch (_: Exception) {} }
}

/** WebDAV (Nextcloud, ownCloud, Koofr, pCloud, discos NAS...) */
class DavFs(val c: Conn) : RemoteFs {
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).build()
    private val base: URI = URI(c.host.trimEnd('/') + "/")
    private val auth = if (c.user.isNotBlank()) Credentials.basic(c.user, c.pass) else null
    private fun url(path: String) = base.resolve(path.trimStart('/').split('/').joinToString("/") { Uri.encode(it) }).toString()
    private fun req(path: String) = Request.Builder().url(url(path)).apply { auth?.let { header("Authorization", it) } }
    private fun run(r: Request): okhttp3.Response {
        val res = http.newCall(r).execute()
        if (res.code == 401) { res.close(); throw IOException(L.t("Usuario o contraseña incorrectos", "Wrong user or password")) }
        if (!res.isSuccessful && res.code != 207) { val m = "HTTP ${res.code}"; res.close(); throw IOException(m) }
        return res
    }
    private val dateFmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)

    override fun list(path: String): List<RItem> {
        val body = "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>"
        val res = run(req(path).header("Depth", "1").method("PROPFIND", body.toRequestBody("application/xml".toMediaType())).build())
        val xml = res.body?.string() ?: ""
        val p = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        p.setInput(xml.reader())
        val out = ArrayList<RItem>()
        var href = ""; var dir = false; var size = 0L; var mod = 0L; var tag = ""
        val selfPath = URI(url(path)).path.trimEnd('/')
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> { tag = p.name; if (tag == "response") { href = ""; dir = false; size = 0; mod = 0 }; if (tag == "collection") dir = true }
                XmlPullParser.TEXT -> when (tag) {
                    "href" -> href += p.text.trim()
                    "getcontentlength" -> size = p.text.trim().toLongOrNull() ?: 0
                    "getlastmodified" -> mod = try { dateFmt.parse(p.text.trim())?.time ?: 0 } catch (_: Exception) { 0 }
                }
                XmlPullParser.END_TAG -> {
                    if (p.name == "response") {
                        val hp = URLDecoder.decode(URI(base.resolve(href).toString()).rawPath.replace("+", "%2B"), "UTF-8").trimEnd('/')
                        val selfDec = URLDecoder.decode(selfPath.replace("+", "%2B"), "UTF-8")
                        if (hp != selfDec && hp.isNotEmpty()) {
                            val n = hp.substringAfterLast('/')
                            out.add(RItem(n, path.trimEnd('/') + "/" + n + (if (dir) "/" else ""), dir, size, mod))
                        }
                    }
                    tag = ""
                }
            }
        }
        return out
    }
    override fun read(path: String): InputStream = run(req(path).get().build()).body!!.byteStream()
    override fun write(dir: String, name: String, size: Long, input: InputStream, job: Job) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) { pump(input, sink.outputStream(), job) }
        }
        run(req(dir + name).put(body).build()).close()
    }
    override fun mkdir(dir: String, name: String) = run(req("$dir$name/").method("MKCOL", null).build()).close()
    override fun delete(item: RItem) = run(req(item.path).delete().build()).close()
    override fun rename(item: RItem, newName: String) =
        run(req(item.path).method("MOVE", null).header("Destination", url(parentOf(item.path) + newName + if (item.isDir) "/" else "")).build()).close()
    override fun close() {}
}

fun openFs(c: Conn): RemoteFs = when (c.type) { "smb" -> SmbFs(c); "webdav" -> DavFs(c); "adb" -> AdbFs(); else -> FtpFs(c) }

// =================== PANTALLA: lista de conexiones ===================
class NetScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val list = a.vbox()

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Red", "Network"), 20f, Pal.text, true), lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("help") { a.push(GuideScreen(a, "net")) })
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { setPadding(16.dp, 4.dp, 16.dp, 120.dp) }
        col.addView(list, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        val add = a.label(L.t("Agregar conexión", "Add connection"), 16f, android.graphics.Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(20.dp, 16.dp, 20.dp, 16.dp)
            background = ripple(round(Pal.accent, 20f), 20f); elevation = 8f.dp
            setOnClickListener { editDialog(null, null) }; press()
        }
        view.addView(add, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(16.dp, 0, 16.dp, 20.dp) })
        add.popIn(200, 40f)
        load()
    }

    private fun load() {
        list.removeAllViews()
        val cs = Conns.list()
        // tarjetas para agregar rápido
        val row = a.hbox()
        listOf(Triple("smb", "LAN", L.t("PC o disco en tu red", "PC or drive on your network")),
            Triple("ftp", "FTP", L.t("Servidor FTP", "FTP server")),
            Triple("webdav", "WebDAV", L.t("Nube o NAS", "Cloud or NAS"))).forEachIndexed { i, (t, n, s) ->
            val tmp = Conn("", t, "", "", 0, "", "", "/", "")
            val v = a.vbox().apply { background = ripple(round(Pal.card, 20f), 20f); setPadding(14.dp, 14.dp, 10.dp, 14.dp); setOnClickListener { editDialog(null, t) } }.press()
            val ic = FrameLayout(a).apply { background = round(tmp.color and 0x00FFFFFF or 0x24000000, 14f) }
            ic.addView(ImageView(a).apply { setImageDrawable(Ic(tmp.icon, tmp.color)) }, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
            v.addView(ic, lp(42.dp, 42.dp))
            v.addView(a.label(n, 14.5f, Pal.text, true, 1), lp(MATCH, WRAP).m(t = 12.dp))
            v.addView(a.label(s, 11.5f, Pal.sub, lines = 2), lp(MATCH, WRAP).m(t = 4.dp))
            row.addView(v, lp(0, MATCH, 1f).m(if (i == 0) 0 else 5.dp, 0, if (i == 2) 0 else 5.dp, 0))
        }
        list.addView(row, lp(MATCH, WRAP).m(t = 6.dp))
        list.addView(a.label(L.t("Mis conexiones", "My connections"), 17f, Pal.text, true), lp(MATCH, WRAP).m(4.dp, 22.dp, 0, 10.dp))
        if (cs.isEmpty()) {
            list.addView(a.label(L.t("Todavía no tienes conexiones. Toca LAN, FTP o WebDAV arriba para agregar una. Si no sabes cuál usar, toca el signo de pregunta.",
                "No connections yet. Tap LAN, FTP or WebDAV above to add one. If you're not sure which, tap the question mark."), 14f, Pal.sub).apply {
                background = round(Pal.card, 20f); setPadding(18.dp, 16.dp, 18.dp, 16.dp); setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp)
            }, lp(MATCH, WRAP))
        } else {
            val card = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
            for (c in cs) {
                val r = a.hbox().apply { setPadding(12.dp, 12.dp, 4.dp, 12.dp); background = ripple(null, 16f); setOnClickListener { a.push(RemoteBrowser(a, c)) } }
                val ic = FrameLayout(a).apply { background = round(c.color and 0x00FFFFFF or 0x24000000, 12f) }
                ic.addView(ImageView(a).apply { setImageDrawable(Ic(c.icon, c.color)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
                r.addView(ic, lp(40.dp, 40.dp).m(r = 14.dp))
                val t = a.vbox()
                t.addView(a.label(c.name, 15.5f, Pal.text, lines = 1), lp(MATCH, WRAP))
                t.addView(a.label("${c.typeLabel}  ·  ${c.host}", 12.5f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 3.dp))
                r.addView(t, lp(0, WRAP, 1f))
                r.addView(a.iconBtn("more", Pal.sub) { v ->
                    PopMenu.show(v, listOf(
                        PopMenu.Item("edit", L.t("Editar", "Edit")) { editDialog(c, c.type) },
                        PopMenu.Item("trash", L.t("Borrar conexión", "Delete connection"), Pal.danger) { Conns.remove(c); load() },
                    ))
                })
                card.addView(r, lp(MATCH, WRAP))
            }
            list.addView(card, lp(MATCH, WRAP))
        }
        for (i in 0 until list.childCount) list.getChildAt(i).popIn(40L * i, 14f)
    }

    private fun editDialog(old: Conn?, type0: String?) {
        var type = old?.type ?: type0 ?: "smb"
        val d = Dlg(a)
        d.title(if (old == null) L.t("Nueva conexión", "New connection") else L.t("Editar conexión", "Edit connection"))
        val chips = a.hbox().apply { background = round(Pal.card2, 16f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        val name = a.inputField(old?.name ?: "", L.t("Nombre (ej. Mi PC)", "Name (e.g. My PC)"))
        val host = a.inputField(old?.host ?: "", "")
        val port = a.inputField(old?.port?.takeIf { it > 0 }?.toString() ?: "", L.t("Puerto (opcional)", "Port (optional)")).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val user = a.inputField(old?.user ?: "", L.t("Usuario (vacío = invitado)", "User (empty = guest)"))
        val pass = a.inputField(old?.pass ?: "", L.t("Contraseña", "Password")).apply { inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val path = a.inputField(old?.path?.takeIf { it != "/" } ?: "", L.t("Carpeta inicial (opcional)", "Start folder (optional)"))
        val help = a.label("", 12.5f, Pal.sub).apply { setLineSpacing(0f, 1.15f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }
        val ftps = a.checkRow(L.t("Conexión segura (FTPS)", "Secure connection (FTPS)"), old?.type == "ftps")
        fun paint() {
            for (i in 0 until chips.childCount) {
                val t = chips.getChildAt(i) as android.widget.TextView
                val on = (t.tag as String) == type || (type == "ftps" && t.tag == "ftp")
                t.setTextColor(if (on) android.graphics.Color.WHITE else Pal.text)
                t.background = ripple(if (on) round(Pal.accent, 12f) else null, 12f)
            }
            host.hint = if (type == "webdav") "https://ejemplo.com/dav/" else L.t("IP o nombre (ej. 192.168.1.20)", "IP or name (e.g. 192.168.1.20)")
            ftps.visibility = if (type == "ftp" || type == "ftps") View.VISIBLE else View.GONE
            path.visibility = if (type == "webdav") View.GONE else View.VISIBLE
            help.text = when (type) {
                "smb" -> L.t("Para entrar a carpetas compartidas de una PC (Windows, Mac) o de un disco de red, en el mismo Wi-Fi. Usuario y contraseña: los de esa PC.",
                    "To open shared folders on a PC (Windows, Mac) or a network drive on the same Wi-Fi. User and password: the ones of that PC.")
                "webdav" -> L.t("Pega la dirección WebDAV que te da tu nube (Nextcloud, Koofr, pCloud, NAS...).", "Paste the WebDAV address from your cloud (Nextcloud, Koofr, pCloud, NAS...).")
                else -> L.t("Escribe la dirección del servidor FTP. Si no tiene usuario, déjalo vacío.", "Type the FTP server address. If it has no user, leave it empty.")
            }
        }
        listOf("smb" to "LAN", "ftp" to "FTP", "webdav" to "WebDAV").forEach { (t, n) ->
            chips.addView(a.label(n, 14f, Pal.text, true).apply {
                tag = t; gravity = Gravity.CENTER; setPadding(6.dp, 10.dp, 6.dp, 10.dp)
                setOnClickListener { type = t; paint() }
            }, lp(0, WRAP, 1f))
        }
        val form = a.vbox()
        form.addView(chips, lp(MATCH, WRAP))
        form.addView(help, lp(MATCH, WRAP).m(t = 10.dp, b = 4.dp))
        for (v in listOf(name, host, port, user, pass, path)) form.addView(v, lp(MATCH, WRAP).m(t = 10.dp))
        form.addView(ftps, lp(MATCH, WRAP).m(t = 6.dp))
        d.scrollable(form)
        paint()
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Guardar", "Save"), close = false) {
            val h = host.text.toString().trim()
            if (h.isEmpty()) { host.error = L.t("Falta la dirección", "Address missing"); return@btn }
            if (type == "webdav" && !h.startsWith("http")) { host.error = L.t("Debe empezar con https://", "Must start with https://"); return@btn }
            val t = if (type == "ftp" || type == "ftps") (if (ftps.isChecked) "ftps" else "ftp") else type
            var p = path.text.toString().trim().ifEmpty { "/" }
            if (!p.startsWith("/")) p = "/$p"; if (!p.endsWith("/")) p = "$p/"
            val c = Conn(old?.id ?: System.currentTimeMillis().toString(), t, name.text.toString().trim().ifEmpty { h.substringAfter("://").substringBefore('/') }, h,
                port.text.toString().toIntOrNull() ?: 0, user.text.toString().trim(), pass.text.toString(), p, "")
            Conns.save(c); d.dismiss(); load()
            a.push(RemoteBrowser(a, c))
        }
        d.show()
    }

    override fun resume() { load() }
}

// =================== PANTALLA: navegar archivos remotos ===================
class RemoteBrowser(a: MainActivity, val c: Conn) : Screen(a) {
    override val view = FrameLayout(a)
    private var fs: RemoteFs? = null
    private var dir = c.path
    private val title = a.label(c.name, 20f, Pal.text, true, 1)
    private val sub = a.label("", 12.5f, Pal.sub, lines = 1)
    private val rv = RecyclerView(a)
    private val loading = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
    private val msg = a.label("", 15f, Pal.sub).apply { gravity = Gravity.CENTER; setPadding(30.dp, 0, 30.dp, 0); visibility = View.GONE }
    private val ritems = HashMap<String, RItem>()
    private val adapter = FileAdapter({ it, p -> click(it, p) }, { it, p -> long(it, p) })
    private val selBar = a.hbox().apply { background = round(Pal.card, 24f); elevation = 12f.dp; setPadding(6.dp, 6.dp, 6.dp, 6.dp); visibility = View.GONE }
    private val fab = ImageView(a)
    private val pasteBar = a.hbox().apply { background = round(Pal.card, 24f); elevation = 12f.dp; setPadding(16.dp, 8.dp, 8.dp, 8.dp); visibility = View.GONE }
    private var gen = 0

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox(); tc.addView(title, lp(MATCH, WRAP)); tc.addView(sub, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("more") { v ->
            PopMenu.show(v, listOf(
                PopMenu.Item("newfolder", L.t("Carpeta nueva", "New folder")) { newFolder() },
                PopMenu.Item("restore", L.t("Actualizar", "Refresh")) { load(dir) },
            ))
        })
        outer.addView(bar, lp(MATCH, WRAP))
        val content = FrameLayout(a)
        content.addView(rv, FrameLayout.LayoutParams(MATCH, MATCH))
        content.addView(loading, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        content.addView(msg, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
        outer.addView(content, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        rv.layoutManager = LinearLayoutManager(a)
        rv.adapter = adapter
        rv.clipToPadding = false; rv.setPadding(8.dp, 0, 8.dp, 110.dp)
        val set = AnimationSet(true).apply { addAnimation(AlphaAnimation(0f, 1f)); addAnimation(TranslateAnimation(0f, 0f, 18f.dp, 0f)); duration = 300; interpolator = DecelerateInterpolator(2f) }
        rv.layoutAnimation = LayoutAnimationController(set, 0.05f)

        fun act(icon: String, t: String, color: Int = Pal.text, f: () -> Unit) {
            val v = a.vbox().apply { gravity = Gravity.CENTER; setPadding(2.dp, 8.dp, 2.dp, 8.dp); background = ripple(null, 18f); setOnClickListener { f() } }.press(0.9f)
            v.addView(ImageView(a).apply { setImageDrawable(Ic(icon, color)) }, lp(22.dp, 22.dp))
            v.addView(a.label(t, 11.5f, color, lines = 1), lp(WRAP, WRAP).m(t = 5.dp))
            selBar.addView(v, lp(0, WRAP, 1f))
        }
        act("download", L.t("Descargar", "Download")) { downloadSel() }
        act("edit", L.t("Renombrar", "Rename")) { renameSel() }
        act("trash", L.t("Borrar", "Delete"), Pal.danger) { deleteSel() }
        act("close", L.t("Cancelar", "Cancel")) { exitSel() }
        view.addView(selBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(12.dp, 0, 12.dp, 14.dp) })

        val pt = a.label("", 14.5f, Pal.text, true, 2)
        pasteBar.addView(ImageView(a).apply { setImageDrawable(Ic("paste", Pal.accent)) }, lp(22.dp, 22.dp).m(r = 12.dp))
        pasteBar.addView(pt, lp(0, WRAP, 1f))
        pasteBar.addView(a.label(L.t("Subir aquí", "Upload here"), 14.5f, android.graphics.Color.WHITE, true).apply {
            setPadding(16.dp, 12.dp, 16.dp, 12.dp); background = ripple(round(Pal.accent, 16f), 16f); setOnClickListener { pasteClip() }; press()
        })
        view.addView(pasteBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(12.dp, 0, 12.dp, 14.dp) })
        pasteBar.tag = pt

        fab.setImageDrawable(Ic("upload", android.graphics.Color.WHITE, 2f))
        fab.setPadding(16.dp, 16.dp, 16.dp, 16.dp)
        fab.background = ripple(round(Pal.accent, 20f), 20f); fab.elevation = 8f.dp
        fab.setOnClickListener { a.pickFiles { uris -> upload(uris) } }
        fab.press(0.88f)
        view.addView(fab, FrameLayout.LayoutParams(58.dp, 58.dp, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, 20.dp, 22.dp) })
        fab.visibility = View.GONE

        connect()
    }

    private fun connect() {
        loading.visibility = View.VISIBLE; msg.visibility = View.GONE
        sub.text = L.t("Conectando...", "Connecting...")
        Ops.io.execute {
            try {
                val f = openFs(c)
                Ops.main.post { fs = f; load(dir) }
            } catch (e: Throwable) {
                Ops.main.post { fail(e) }
            }
        }
    }

    private fun fail(e: Throwable) {
        loading.visibility = View.GONE
        sub.text = L.t("Sin conexión", "Not connected")
        msg.visibility = View.VISIBLE
        msg.text = L.t("No se pudo conectar.\n\n", "Couldn't connect.\n\n") + (e.message ?: e.javaClass.simpleName) +
            L.t("\n\nRevisa la dirección, el usuario y que estés en el mismo Wi-Fi.", "\n\nCheck the address, the user and that you're on the same Wi-Fi.")
        msg.setOnClickListener { connect() }
    }

    private fun load(path: String, anim: Boolean = true) {
        val f = fs ?: return
        val g = ++gen
        loading.visibility = View.VISIBLE; msg.visibility = View.GONE
        Ops.io.execute {
            try {
                val l = f.list(path).filter { Prefs.hidden || !it.name.startsWith(".") }
                    .sortedWith(compareBy<RItem> { !it.isDir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                Ops.main.post {
                    if (g != gen) return@post
                    loading.visibility = View.GONE
                    dir = path
                    ritems.clear()
                    val items = l.map { r -> val f = File(r.path); ritems[f.absolutePath] = r; FItem(f, r.name, r.isDir, r.size, r.modified) }
                    adapter.setItems(items)
                    sub.text = "${c.typeLabel}  ·  " + (if (dir == "/") "/" else dir.trimEnd('/').substringAfterLast('/'))
                    if (items.isEmpty()) { msg.visibility = View.VISIBLE; msg.text = L.t("Carpeta vacía", "Empty folder"); msg.setOnClickListener(null) }
                    if (anim) rv.scheduleLayoutAnimation()
                    updateBars()
                }
            } catch (e: Throwable) { Ops.main.post { if (g == gen) fail(e) } }
        }
    }

    private fun updateBars() {
        val selecting = adapter.selecting
        val clip = a.clip
        val canWrite = !(c.type == "smb" && dir == "/")
        pasteBar.visibility = if (!selecting && clip != null && canWrite) View.VISIBLE else View.GONE
        (pasteBar.tag as android.widget.TextView).text = L.t("Subir ", "Upload ") + fmtItems(clip?.size ?: 0).lowercase()
        val showFab = !selecting && clip == null && canWrite && fs != null
        if (showFab && fab.visibility != View.VISIBLE) { fab.visibility = View.VISIBLE; fab.scaleX = 0f; fab.scaleY = 0f; fab.animate().scaleX(1f).scaleY(1f).setDuration(350).setInterpolator(OvershootInterpolator(2f)).start() }
        if (!showFab) fab.visibility = View.GONE
    }

    private fun click(it: FItem, p: Int) {
        if (adapter.selecting) { toggle(it, p); return }
        val r = ritems[it.path] ?: return
        if (r.isDir) { load(r.path); return }
        // bajar a la memoria temporal y abrir
        val tmp = File(a.cacheDir, "remoto").apply { mkdirs() }
        val out = File(tmp, r.name)
        Ops.run(a, L.t("Abriendo", "Opening"), { job ->
            job.total = r.size
            fs!!.read(r.path).use { i -> FileOutputStream(out).use { o -> pump(i, o, job) } }
        }) { err ->
            if (err != null) { if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: "")); return@run }
            when (kindOf(out.name, false)) {
                Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.TEXT -> ViewerActivity.open(a, out)
                else -> Open.with(a, out)
            }
        }
    }

    private fun long(it: FItem, p: Int) {
        rv.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        toggle(it, p)
    }

    private fun toggle(it: FItem, p: Int) {
        if (!adapter.selecting) {
            adapter.selecting = true
            adapter.notifyItemRangeChanged(0, adapter.items.size, "sel")
            selBar.visibility = View.VISIBLE; selBar.translationY = 120f.dp
            selBar.animate().translationY(0f).setDuration(300).setInterpolator(OvershootInterpolator(1.2f)).start()
        }
        if (!adapter.selected.remove(it.path)) adapter.selected.add(it.path)
        adapter.notifyItemChanged(p, "sel")
        if (adapter.selected.isEmpty()) exitSel() else { title.text = if (L.es) "${adapter.selected.size} seleccionados" else "${adapter.selected.size} selected" }
        updateBars()
    }

    private fun exitSel() {
        adapter.selecting = false; adapter.selected.clear()
        adapter.notifyItemRangeChanged(0, adapter.items.size, "sel")
        selBar.visibility = View.GONE; title.text = c.name
        updateBars()
    }

    private fun sel() = adapter.selected.mapNotNull { ritems[it] }

    private fun downloadSel() {
        val s = sel(); if (s.isEmpty()) return
        val dest = File(Storage.root, "Download").apply { mkdirs() }
        val out = ArrayList<File>()
        exitSel()
        Ops.run(a, L.t("Descargando", "Downloading"), { job ->
            fun get(r: RItem, into: File) {
                job.check()
                if (r.isDir) { val d = Ops.unique(into, r.name); d.mkdirs(); for (x in fs!!.list(r.path)) get(x, d); if (into == dest) out.add(d) }
                else {
                    job.current = r.name
                    val f = Ops.unique(into, r.name)
                    try { fs!!.read(r.path).use { i -> FileOutputStream(f).use { o -> pump(i, o, job) } } } catch (e: Throwable) { f.delete(); throw e }
                    if (r.modified > 0) f.setLastModified(r.modified)
                    if (into == dest) out.add(f)
                }
            }
            job.total = s.sumOf { it.size }
            for (r in s) get(r, dest)
        }) { err ->
            Ops.scan(a, out)
            if (err == null) Snack.show(view, L.t("Guardado en Descargas", "Saved to Downloads"), L.t("Ver", "View")) { a.push(FilesScreen(a, Mode.Folder(dest))) }
            else if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
        }
    }

    private fun renameSel() {
        val s = sel(); if (s.size != 1) { a.toast(L.t("Elige solo un elemento", "Pick just one item")); return }
        val r = s[0]
        a.askName(L.t("Renombrar", "Rename"), r.name, L.t("Guardar", "Save"), !r.isDir) { n ->
            exitSel()
            Ops.run(a, L.t("Renombrando", "Renaming"), { fs!!.rename(r, n) }) { err -> if (err != null) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: "")); load(dir, false) }
        }
    }

    private fun deleteSel() {
        val s = sel(); if (s.isEmpty()) return
        Dlg(a).title(L.t("¿Borrar ${fmtItems(s.size).lowercase()}?", "Delete ${fmtItems(s.size)}?"))
            .message(L.t("Se borrará en el otro equipo y no se puede recuperar.", "It will be deleted on the other device and can't be recovered."))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Borrar", "Delete"), Pal.danger) {
                exitSel()
                Ops.run(a, L.t("Borrando", "Deleting"), { job -> for (r in s) { job.check(); job.current = r.name; fs!!.delete(r) } }) { err ->
                    if (err != null && err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
                    load(dir, false)
                }
            }.show()
    }

    private fun newFolder() {
        if (c.type == "smb" && dir == "/") { a.toast(L.t("Entra primero a una carpeta compartida", "Open a shared folder first")); return }
        a.askName(L.t("Carpeta nueva", "New folder"), L.t("Carpeta nueva", "New folder"), L.t("Crear", "Create"), false) { n ->
            Ops.run(a, L.t("Creando", "Creating"), { fs!!.mkdir(dir, n) }) { err -> if (err != null) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: "")); load(dir, false) }
        }
    }

    /** Sube lo copiado en Best Files (archivos y carpetas) */
    private fun pasteClip() {
        val files = a.clip ?: return
        Ops.run(a, L.t("Subiendo", "Uploading"), { job ->
            job.total = files.sumOf { Ops.sizeOf(it) }
            fun put(f: File, into: String) {
                job.check()
                if (f.isDirectory) { try { fs!!.mkdir(into, f.name) } catch (_: Exception) {}; for (x in f.listFiles() ?: emptyArray()) put(x, "$into${f.name}/") }
                else { job.current = f.name; FileInputStream(f).use { fs!!.write(into, f.name, f.length(), it, job) } }
            }
            for (f in files) put(f, dir)
        }) { err ->
            a.clip = null
            if (err == null) Snack.show(view, L.t("Subido", "Uploaded")) else if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
            load(dir, false)
        }
    }

    /** Sube archivos elegidos con el selector del teléfono */
    private fun upload(uris: List<Uri>) {
        if (uris.isEmpty()) return
        Ops.run(a, L.t("Subiendo", "Uploading"), { job ->
            val info = uris.map { u ->
                var name = "archivo"; var size = -1L
                a.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cur ->
                    if (cur.moveToFirst()) { name = cur.getString(0) ?: name; size = if (cur.isNull(1)) -1 else cur.getLong(1) }
                }
                Triple(u, name, size)
            }
            job.total = info.sumOf { maxOf(it.third, 0L) }
            for ((u, n, s) in info) {
                job.current = n
                a.contentResolver.openInputStream(u)?.use { fs!!.write(dir, n, s, it, job) }
            }
        }) { err ->
            if (err == null) Snack.show(view, L.t("Subido", "Uploaded")) else if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
            load(dir, false)
        }
    }

    override fun back(): Boolean {
        if (adapter.selecting) { exitSel(); return true }
        val start = c.path
        if (fs != null && dir != "/" && (dir != start || c.type == "adb") && (dir.length > start.length || c.type == "adb")) { load(parentOf(dir)); return true }
        Ops.io.execute { fs?.close() }
        return false
    }

    override fun resume() { updateBars() }
}

@Suppress("unused") private val keepGrid = GridLayoutManager::class
@Suppress("unused") private fun LinearLayout.n() {}
@Suppress("unused") private fun Context.n() {}
@Suppress("unused") private fun IOException.n() {}
