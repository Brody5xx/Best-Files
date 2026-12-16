package com.luisell.bestfiles

import android.app.Activity
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import dadb.AdbKeyPair
import dadb.Dadb
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Conexión con la TV por depuración ADB (Android TV, Google TV, Fire TV) */
object Adb {
    class Device(val name: String, val host: String, val port: Int = 5555, val tls: Boolean = false)

    @Volatile var dadb: Dadb? = null
    @Volatile var device: Device? = null
    @Volatile var lastDevice: Device? = null
    val listeners = ArrayList<() -> Unit>()
    fun notifyUi() = Ops.main.post { listeners.toList().forEach { it() } }
    val ex = Executors.newSingleThreadExecutor()   // las órdenes van en fila, en orden
    val connected get() = dadb != null

    private fun keys(c: Context): AdbKeyPair {
        val priv = File(c.filesDir, "adbkey"); val pub = File(c.filesDir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        return AdbKeyPair.read(priv, pub)
    }

    /** Conecta. La primera vez la TV pregunta "¿Permitir depuración?" y hay que aceptar. */
    fun connect(c: Context, host: String, port: Int = 5555): Device {
        disconnect()
        val d = Dadb.create(host, port, keys(c), 8000, 0)
        val r = d.shell("echo ok")
        if (!r.allOutput.contains("ok")) { d.close(); throw IOException("TV") }
        return finish(d, host, port, false)
    }

    private fun finish(d: Dadb, host: String, port: Int, tls: Boolean): Device {
        val name = d.shell("settings get global device_name").output.trim().takeIf { it.isNotEmpty() && it != "null" }
            ?: d.shell("getprop ro.product.model").output.trim().ifEmpty { host }
        dadb = d
        val dev = Device(name, host, port, tls)
        device = dev; lastDevice = dev
        save(dev)
        return dev
    }

    /** Android 11+: empareja con el código de 6 números y conecta */
    fun pairAndConnect(c: Context, host: String, pairPort: Int, code: String, connectPort: Int?): Device {
        disconnect()
        val m = TlsManager(c)
        if (!m.pair(host, pairPort, code)) throw IOException(L.t("El código no funcionó. Pide uno nuevo en la TV.", "The code didn't work. Get a new one on the TV."))
        return connectTls(c, host, connectPort, m)
    }

    /** Conecta por la vía nueva (ya emparejado antes) */
    fun connectTls(c: Context, host: String, port: Int?, m0: TlsManager? = null): Device {
        disconnect()
        val m = m0 ?: TlsManager(c)
        m.setHostAddress(host)
        val ok = if (port != null && port > 0) m.connect(host, port) else m.autoConnect(c.applicationContext, 15000)
        if (!ok) throw IOException(L.t("No se encontró el puerto de conexión. Escríbelo (sale en Depuración inalámbrica: IP:puerto).", "Connection port not found. Type it (shown in Wireless debugging: IP:port)."))
        val d = TlsDadb(m)
        if (!d.shell("echo ok").allOutput.contains("ok")) { d.close(); throw IOException("TV") }
        return finish(d, host, port ?: 0, true)
    }

    fun disconnect() { Mouse.close(); try { dadb?.close() } catch (_: Exception) {}; dadb = null }

    fun require(): Dadb = dadb ?: throw IOException(L.t("No hay ninguna TV conectada", "No TV connected"))

    fun sh(cmd: String): String {
        val d = require()
        return try { d.shell(cmd).allOutput } catch (e: Exception) { disconnect(); throw IOException(L.t("Se perdió la conexión con la TV", "Lost connection to the TV")) }
    }

    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    // ----- dispositivos guardados -----
    fun saved(): List<Device> = try {
        JSONArray(Prefs.sp.getString("tvs", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> Device(o.getString("name"), o.getString("host"), o.optInt("port", 5555), o.optBoolean("tls")) } } }
    } catch (_: Exception) { emptyList() }

    private fun save(d: Device) {
        val l = listOf(d) + saved().filter { it.host != d.host }
        val a = JSONArray(); l.take(10).forEach { a.put(JSONObject().put("name", it.name).put("host", it.host).put("port", it.port).put("tls", it.tls)) }
        Prefs.sp.edit().putString("tvs", a.toString()).apply()
    }

    fun forget(d: Device) {
        val a = JSONArray(); saved().filter { it.host != d.host }.forEach { a.put(JSONObject().put("name", it.name).put("host", it.host).put("port", it.port).put("tls", it.tls)) }
        Prefs.sp.edit().putString("tvs", a.toString()).apply()
    }

    /** Busca equipos con el puerto 5555 abierto en el mismo Wi-Fi */
    fun scan(onFound: (String) -> Unit, stop: () -> Boolean) {
        val ip = WebServer.ip() ?: return
        val base = ip.substringBeforeLast('.')
        val pool = Executors.newFixedThreadPool(48)
        for (i in 1..254) {
            val h = "$base.$i"
            if (h == ip) continue
            pool.execute {
                if (stop()) return@execute
                try { Socket().use { s -> s.connect(InetSocketAddress(h, 5555), 450); onFound(h) } } catch (_: Exception) {}
            }
        }
        pool.shutdown()
        pool.awaitTermination(20, java.util.concurrent.TimeUnit.SECONDS)
    }

    fun key(code: Int) = ex.execute { try { sh("input keyevent $code") } catch (_: Exception) {} }

    fun text(t: String) = ex.execute {
        val esc = t.replace("\\", "\\\\").replace(" ", "%s").replace(Regex("([\"'`$&|;<>()*?!#~])"), "\\\\$1")
        try { sh("input text \"$esc\"") } catch (_: Exception) {}
    }

    // ----- instalar -----
    /** Instala APK, APKS y XAPK (varios a la vez) */
    fun install(c: Context, files: List<File>, job: Job): List<String> {
        val d = require()
        val errors = ArrayList<String>()
        for (f in files) {
            job.check(); job.current = f.name
            try {
                val ext = extOf(f.name)
                if (ext == "apk") d.install(f, "-r")
                else {
                    val tmp = File(c.cacheDir, "split").apply { deleteRecursively(); mkdirs() }
                    val out = Ops.unzip(f, tmp, Job())
                    val apks = out.walkTopDown().filter { it.isFile && it.name.endsWith(".apk") }.toList()
                    if (apks.isEmpty()) throw IOException(L.t("No tiene APK adentro", "No APK inside"))
                    if (apks.size == 1) d.install(apks[0], "-r") else d.installMultiple(apks, "-r")
                    // XAPK con datos OBB
                    out.walkTopDown().filter { it.isFile && it.name.endsWith(".obb") }.forEach { obb ->
                        val pkg = obb.parentFile?.name ?: return@forEach
                        sh("mkdir -p /sdcard/Android/obb/$pkg")
                        d.push(obb, "/sdcard/Android/obb/$pkg/${obb.name}", 420, obb.lastModified())
                    }
                    tmp.deleteRecursively()
                }
            } catch (e: Exception) { errors.add(f.name + ": " + (e.message ?: "error").take(120)) }
            job.done++
        }
        return errors
    }

    /** Envía archivos y carpetas a la TV */
    fun push(files: List<File>, remoteDir: String, job: Job) {
        val d = require()
        job.total = files.sumOf { Ops.sizeOf(it) }
        fun put(f: File, dir: String) {
            job.check()
            if (f.isDirectory) { sh("mkdir -p ${q(dir + f.name)}"); for (x in f.listFiles() ?: emptyArray()) put(x, dir + f.name + "/") }
            else {
                job.current = f.name
                val counting = object : FilterInputStream(FileInputStream(f)) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int { job.check(); val n = super.read(b, off, len); if (n > 0) job.done += n; return n }
                }
                counting.use { d.push(it.source(), dir + f.name, 420, f.lastModified()) }
            }
        }
        for (f in files) put(f, remoteDir)
    }

    fun screenshot(c: Context): File {
        val d = require()
        val dir = File(Storage.root, "Pictures/TV").apply { mkdirs() }
        val out = Ops.unique(dir, "TV_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".png")
        sh("screencap -p /sdcard/.bf_shot.png")
        d.pull(out, "/sdcard/.bf_shot.png")
        sh("rm -f /sdcard/.bf_shot.png")
        Ops.scan(c, listOf(out))
        return out
    }
}

/** Archivos de la TV (para verlos con la misma pantalla de "Red") */
class AdbFs : RemoteFs {
    private val d = Adb.require()
    override fun list(path: String): List<RItem> {
        val p = if (path.endsWith("/")) path else "$path/"
        val out = Adb.sh("cd ${Adb.q(p)} 2>/dev/null && stat -L -c '%F|%s|%Y|%n' * .* 2>/dev/null")
        return out.lines().mapNotNull { l ->
            val parts = l.split('|', limit = 4)
            if (parts.size < 4) return@mapNotNull null
            val n = parts[3]
            if (n == "." || n == ".." || n == "*" || n == ".*") return@mapNotNull null
            val dir = parts[0].startsWith("directory")
            RItem(n, p + n + (if (dir) "/" else ""), dir, parts[1].toLongOrNull() ?: 0, (parts[2].toLongOrNull() ?: 0) * 1000)
        }
    }
    override fun read(path: String): InputStream {
        val tmp = File.createTempFile("tv", ".tmp")
        d.pull(tmp, path)
        return object : FilterInputStream(FileInputStream(tmp)) { override fun close() { super.close(); tmp.delete() } }
    }
    override fun write(dir: String, name: String, size: Long, input: InputStream, job: Job) {
        val counting = object : FilterInputStream(input) {
            override fun read(b: ByteArray, off: Int, len: Int): Int { job.check(); val n = super.read(b, off, len); if (n > 0) job.done += n; return n }
        }
        d.push(counting.source(), dir + name, 420, System.currentTimeMillis())
    }
    override fun mkdir(dir: String, name: String) { Adb.sh("mkdir -p ${Adb.q(dir + name)}") }
    override fun delete(item: RItem) { Adb.sh("rm -rf ${Adb.q(item.path.trimEnd('/'))}") }
    override fun rename(item: RItem, newName: String) { Adb.sh("mv ${Adb.q(item.path.trimEnd('/'))} ${Adb.q(parentOf(item.path) + newName)}") }
    override fun close() {}
}

// =================== PANTALLA PRINCIPAL: Control de TV ===================
class TvScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 40.dp) }
    private var scanning = false

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Control de TV", "TV control"), 20f, Pal.text, true), lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("help") { a.push(GuideScreen(a, "tvctl")) })
        outer.addView(bar, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        build()
    }

    private fun build() {
        col.removeAllViews()
        col.addView(deviceCard(), lp(MATCH, WRAP).m(t = 4.dp))
        if (Adb.connected) tools() else finder()
        samsungSection()
        for (i in 0 until col.childCount) col.getChildAt(i).popIn(50L * i, 16f)
    }

    private fun deviceCard(): View {
        val dev = Adb.device ?: Adb.lastDevice ?: Adb.saved().firstOrNull()
        val card = a.vbox().apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Pal.accent, Pal.accent2)).apply { cornerRadius = 26f.dp }
            setPadding(20.dp, 20.dp, 20.dp, 20.dp); elevation = 6f.dp
        }
        val top = a.hbox()
        val ic = FrameLayout(a).apply { background = round(0x33FFFFFF, 40f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic("tv", Color.WHITE)) }, FrameLayout.LayoutParams(30.dp, 30.dp, Gravity.CENTER))
        top.addView(ic, lp(62.dp, 62.dp).m(r = 16.dp))
        val tc = a.vbox()
        tc.addView(a.label(if (Adb.connected) L.t("Conectado", "Connected") else if (dev != null) L.t("Último conectado", "Last connected") else L.t("Sin TV", "No TV"), 12.5f, 0xD9FFFFFF.toInt(), true), lp(MATCH, WRAP))
        tc.addView(a.label(dev?.name ?: L.t("Ninguna todavía", "None yet"), 21f, Color.WHITE, true, 1), lp(MATCH, WRAP).m(t = 4.dp))
        if (dev != null) tc.addView(a.label(dev.host, 13.5f, 0xD9FFFFFF.toInt()), lp(MATCH, WRAP).m(t = 3.dp))
        top.addView(tc, lp(0, WRAP, 1f))
        val dot = View(a).apply { background = round(if (Adb.connected) 0xFF4ADE80.toInt() else 0x80FFFFFF.toInt(), 6f) }
        top.addView(dot, lp(12.dp, 12.dp))
        if (Adb.connected) dot.animate().scaleX(1.4f).scaleY(1.4f).setDuration(600).withEndAction { dot.animate().scaleX(1f).scaleY(1f).setDuration(600).start() }.start()
        card.addView(top, lp(MATCH, WRAP))
        if (dev != null) {
            val b = a.label(if (Adb.connected) L.t("Desconectar", "Disconnect") else L.t("Conectar", "Connect"), 15f, if (Adb.connected) Color.WHITE else Pal.accent, true).apply {
                gravity = Gravity.CENTER; setPadding(16.dp, 13.dp, 16.dp, 13.dp)
                background = ripple(if (Adb.connected) round(0x33FFFFFF, 18f) else round(Color.WHITE, 18f), 18f)
                setOnClickListener { if (Adb.connected) { TvService.stop(a); Ops.io.execute { Adb.disconnect() }; Adb.device = null; build() } else connect(dev.host, dev.port, dev.tls) }
                press()
            }
            card.addView(b, lp(MATCH, WRAP).m(t = 18.dp))
        }
        return card
    }

    private fun section(t: String) = a.label(t, 17f, Pal.text, true).apply { layoutParams = lp(MATCH, WRAP).m(4.dp, 22.dp, 0, 10.dp) }

    private fun finder() {
        val saved = Adb.saved()
        if (saved.isNotEmpty()) {
            col.addView(section(L.t("Guardados", "Saved")))
            val card = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
            for (d in saved) card.addView(devRow(d.name, d.host + if (d.tls) L.t("  ·  con código", "  ·  paired") else "") { connect(d.host, d.port, d.tls) }.apply {
                setOnLongClickListener { Dlg(a).title(d.name).btn(L.t("Cancelar", "Cancel"), Pal.sub).btn(L.t("Olvidar", "Forget"), Pal.danger) { Adb.forget(d); build() }.show(); true }
            })
            col.addView(card, lp(MATCH, WRAP))
        }
        val h = a.hbox().apply { layoutParams = lp(MATCH, WRAP).m(4.dp, 22.dp, 0, 10.dp) }
        h.addView(a.label(L.t("En esta red", "On this network"), 17f, Pal.text, true), lp(0, WRAP, 1f))
        val spin = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
        h.addView(spin, lp(22.dp, 22.dp))
        col.addView(h)
        val found = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        val none = a.label(L.t("Buscando equipos con la depuración activada...", "Looking for devices with debugging on..."), 14f, Pal.sub).apply { setPadding(14.dp, 14.dp, 14.dp, 14.dp) }
        found.addView(none)
        col.addView(found, lp(MATCH, WRAP))
        col.addView(a.label(L.t("Agregar por IP", "Add by IP"), 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(16.dp, 14.dp, 16.dp, 14.dp)
            background = ripple(round(Pal.accent, 18f), 18f); setOnClickListener { askIp() }; press()
        }, lp(MATCH, WRAP).m(t = 14.dp))
        col.addView(a.label(L.t("Emparejar con código", "Pair with code"), 15f, Pal.accent, true).apply {
            gravity = Gravity.CENTER; setPadding(16.dp, 14.dp, 16.dp, 14.dp)
            background = ripple(round(Pal.accentSoft, 18f), 18f); setOnClickListener { pairDialog() }; press()
        }, lp(MATCH, WRAP).m(t = 10.dp))
        col.addView(a.label(L.t("¿No aparece tu TV? Primero activa la \"Depuración\" en la TV. Toca el signo ? arriba para ver cómo, paso a paso.",
            "Your TV doesn't show up? First turn on \"Debugging\" on the TV. Tap the ? above to see how, step by step."), 13.5f, Pal.sub).apply { setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }, lp(MATCH, WRAP).m(4.dp, 14.dp, 4.dp, 0))
        if (scanning) return
        scanning = true
        val hosts = HashSet<String>()
        Thread {
            Adb.scan({ host ->
                synchronized(hosts) { if (!hosts.add(host)) return@scan }
                Ops.main.post {
                    if (none.parent != null) found.removeView(none)
                    val r = devRow(saved.firstOrNull { it.host == host }?.name ?: host, if (saved.any { it.host == host }) host else L.t("Puerto 5555 abierto", "Port 5555 open")) { connect(host) }
                    found.addView(r); r.popIn(0, 8f)
                }
            }, { !view.isAttachedToWindow && view.parent == null })
            Ops.main.post {
                scanning = false; spin.visibility = View.GONE
                if (hosts.isEmpty()) none.text = L.t("No se encontró ninguna TV con la depuración activada.", "No TV with debugging on was found.")
            }
        }.start()
    }

    private fun devRow(t: String, s: String, onClick: () -> Unit): View {
        val r = a.hbox().apply { setPadding(12.dp, 12.dp, 12.dp, 12.dp); background = ripple(null, 16f); setOnClickListener { onClick() } }
        val ic = FrameLayout(a).apply { background = round(Pal.accentSoft, 12f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic("tv", Pal.accent)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
        r.addView(ic, lp(40.dp, 40.dp).m(r = 14.dp))
        val tc = a.vbox()
        tc.addView(a.label(t, 15.5f, Pal.text, lines = 1), lp(MATCH, WRAP))
        tc.addView(a.label(s, 12.5f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 3.dp))
        r.addView(tc, lp(0, WRAP, 1f))
        r.addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(18.dp, 18.dp))
        return r
    }

    private fun askIp() {
        val et = a.inputField("", L.t("IP de la TV (ej. 192.168.1.50)", "TV IP (e.g. 192.168.1.50)")).apply { inputType = android.text.InputType.TYPE_CLASS_PHONE }
        val d = Dlg(a).title(L.t("Agregar por IP", "Add by IP"))
            .message(L.t("La IP está en la TV en Ajustes > Red (o Acerca de > Red).", "The IP is on the TV in Settings > Network (or About > Network)."))
            .add(et, lp(MATCH, WRAP).m(t = 8.dp))
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Conectar", "Connect"), close = false) {
            val t = et.text.toString().trim()
            if (t.isEmpty()) return@btn
            d.dismiss()
            val host = t.substringBefore(':'); val port = t.substringAfter(':', "5555").toIntOrNull() ?: 5555
            connect(host, port)
        }
        d.show(); et.requestFocus()
    }

    private val uiListener: () -> Unit = { if (view.isAttachedToWindow) build() }
    init { Adb.listeners.add(uiListener) }

    private fun connected(dev: Adb.Device) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 6)
        TvService.start(a)
        build()
        Snack.show(view, L.t("Conectado a ", "Connected to ") + dev.name + L.t(". Se queda conectada aunque salgas de la app.", ". It stays connected even if you leave the app."))
    }

    override fun back(): Boolean { Adb.listeners.remove(uiListener); return false }

    private fun pairDialog() {
        val hp = a.inputField("", L.t("IP y puerto (ej. 192.168.1.50:37123)", "IP and port (e.g. 192.168.1.50:37123)")).apply { inputType = android.text.InputType.TYPE_CLASS_TEXT }
        val code = a.inputField("", L.t("Código de 6 números", "6-digit code")).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val cport = a.inputField("", L.t("Puerto de conexión (opcional)", "Connection port (optional)")).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val d = Dlg(a).title(L.t("Emparejar con código", "Pair with code"))
            .message(L.t("Para Google TV nuevas y Android 11 o más nuevo.\n\nEn la TV: Opciones de desarrollador > Depuración inalámbrica > Vincular dispositivo con código. Escribe aquí la IP:puerto y el código que salen en la TV.",
                "For newer Google TVs and Android 11+.\n\nOn the TV: Developer options > Wireless debugging > Pair device with pairing code. Type here the IP:port and code shown on the TV."))
            .add(hp, lp(MATCH, WRAP).m(t = 8.dp)).add(code, lp(MATCH, WRAP).m(t = 10.dp)).add(cport, lp(MATCH, WRAP).m(t = 10.dp))
            .add(a.label(L.t("El puerto de conexión sale en la pantalla principal de Depuración inalámbrica (IP:puerto). Si lo dejas vacío, la app lo busca sola.",
                "The connection port is on the main Wireless debugging screen (IP:port). If empty, the app looks for it."), 12f, Pal.sub), lp(MATCH, WRAP).m(t = 6.dp))
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Emparejar", "Pair"), close = false) {
            val t = hp.text.toString().trim()
            val host = t.substringBefore(':'); val pp = t.substringAfter(':', "").toIntOrNull()
            if (host.isEmpty() || pp == null) { hp.error = L.t("Escribe IP:puerto", "Type IP:port"); return@btn }
            if (code.text.length != 6) { code.error = L.t("Son 6 números", "It's 6 digits"); return@btn }
            d.dismiss()
            val cp = cport.text.toString().toIntOrNull()
            busy(L.t("Emparejando...", "Pairing..."), L.t("Espera unos segundos.", "Wait a few seconds.")) { Adb.pairAndConnect(a, host, pp, code.text.toString(), cp) }
        }
        d.show(); hp.requestFocus()
    }

    private fun busy(title: String, msg: String, work: () -> Adb.Device) {
        val wait = Dlg(a).title(title)
        wait.add(ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }, lp(MATCH, 40.dp).m(t = 4.dp, b = 8.dp))
        wait.message(msg)
        wait.d.setCancelable(false)
        wait.show()
        Ops.io.execute {
            try {
                val dev = work()
                Ops.main.post { wait.dismiss(); connected(dev) }
            } catch (e: Throwable) {
                Ops.main.post {
                    wait.dismiss()
                    Dlg(a).title(L.t("No se pudo conectar", "Couldn't connect")).message((e.message ?: e.javaClass.simpleName) +
                        L.t("\n\nRevisa que la TV esté en el mismo Wi-Fi y que la Depuración inalámbrica siga activada.", "\n\nCheck the TV is on the same Wi-Fi and Wireless debugging is still on."))
                        .btn(L.t("Cerrar", "Close")).show()
                }
            }
        }
    }

    private fun connect(host: String, port: Int = 5555, tls: Boolean = false) {
        if (tls) { busy(L.t("Conectando...", "Connecting..."), L.t("Conectando con la TV emparejada.", "Connecting to the paired TV.")) { Adb.connectTls(a, host, port.takeIf { it > 0 }) }; return }
        val wait = Dlg(a).title(L.t("Conectando...", "Connecting..."))
        val spin = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
        wait.add(spin, lp(MATCH, 40.dp).m(t = 4.dp, b = 8.dp))
        wait.message(L.t("Mira la TV: si sale \"¿Permitir la depuración?\", marca \"Permitir siempre\" y toca Aceptar.",
            "Look at the TV: if \"Allow debugging?\" appears, check \"Always allow\" and tap OK."))
        wait.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        wait.d.setCancelable(false)
        wait.show()
        Ops.io.execute {
            try {
                val dev = Adb.connect(a, host, port)
                Ops.main.post { wait.dismiss(); connected(dev) }
            } catch (e: Throwable) {
                Ops.main.post {
                    wait.dismiss()
                    Dlg(a).title(L.t("No se pudo conectar", "Couldn't connect"))
                        .message(L.t("1. Revisa que la TV esté encendida y en el mismo Wi-Fi.\n2. Revisa que la depuración (ADB / USB debugging) esté activada en la TV.\n3. Si salió un aviso en la TV, acéptalo y vuelve a intentar.\n\nDetalle: ",
                            "1. Check the TV is on and on the same Wi-Fi.\n2. Check debugging (ADB / USB debugging) is on in the TV.\n3. If a prompt appeared on the TV, accept it and try again.\n\nDetail: ") + (e.message ?: e.javaClass.simpleName))
                        .btn(L.t("Cerrar", "Close"), Pal.sub).btn(L.t("Reintentar", "Retry")) { connect(host, port) }.show()
                }
            }
        }
    }

    /** TV Samsung (sin Android) y barra de sonido */
    private fun samsungSection() {
        col.addView(section(L.t("TV Samsung y barra de sonido", "Samsung TV and soundbar")))
        val card = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        val t = Samsung.tv
        if (t != null) card.addView(devRow(t.name, L.t("Prender, apagar, fuente, volumen y apps", "Power, source, volume and apps")) { a.push(SamsungScreen(a)) })
        else card.addView(devRow(L.t("Agregar TV Samsung", "Add Samsung TV"), L.t("Para prender, apagar y cambiar HDMI", "To power on/off and switch HDMI")) { SamsungScreen.find(a) { build() } })
        val b = Soundbar.bar
        if (b != null) card.addView(devRow(b.name, L.t("Volumen, bajos, entrada y modo de sonido", "Volume, bass, input and sound mode")) { a.push(SoundbarScreen(a)) })
        else card.addView(devRow(L.t("Agregar barra de sonido", "Add soundbar"), L.t("Si la barra no está unida a la TV, se controla aparte por Wi-Fi", "If the soundbar isn't linked to the TV, it's controlled separately over Wi-Fi")) { SoundbarScreen.find(a) { build() } })
        col.addView(card, lp(MATCH, WRAP))
    }

    private fun tools() {
        val others = Adb.saved().filter { it.host != Adb.device?.host }
        if (others.isNotEmpty()) {
            col.addView(section(L.t("Otras TVs", "Other TVs")))
            val card = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
            for (d in others) card.addView(devRow(d.name, d.host + L.t("  ·  toca para cambiar", "  ·  tap to switch")) { connect(d.host, d.port, d.tls) })
            col.addView(card, lp(MATCH, WRAP))
        }
        col.addView(section(L.t("¿Qué quieres hacer?", "What do you want to do?")))
        val items = listOf(
            Triple("remote", L.t("Control remoto", "Remote"), L.t("Flechas, OK, volumen, teclado", "Arrows, OK, volume, keyboard")) to { a.push(RemoteCtlScreen(a)) },
            Triple("search", L.t("¿Dónde está el control?", "Where's the remote?"), L.t("Hacer sonar el control de la TV", "Make the TV remote ring")) to { FindRemote.start(a, view) },
            Triple("download", L.t("Instalar APK", "Install APK"), L.t("APK, APKS y XAPK", "APK, APKS and XAPK")) to { pickAndInstall() },
            Triple("folder", L.t("Archivos de la TV", "TV files"), L.t("Ver, sacar y borrar", "Browse, extract, delete")) to { a.push(RemoteBrowser(a, Conn("tv", "adb", Adb.device?.name ?: "TV", Adb.device?.host ?: "", 0, "", "", "/sdcard/", ""))) },
            Triple("apps", L.t("Apps de la TV", "TV apps"), L.t("Desinstalar, borrar datos...", "Uninstall, clear data...")) to { a.push(TvAppsScreen(a)) },
            Triple("upload", L.t("Enviar archivos", "Send files"), L.t("Del teléfono a la TV", "From phone to TV")) to { pickAndPush() },
            Triple("camera", L.t("Captura", "Screenshot"), L.t("Foto de la pantalla", "Photo of the screen")) to { shot() },
            Triple("record", L.t("Grabar pantalla", "Record screen"), L.t("Video de la TV (sin audio)", "TV video (no audio)")) to { record() },
            Triple("mirror", L.t("Ver pantalla", "View screen"), L.t("Ver y tocar la TV", "See and tap the TV")) to { a.push(MirrorScreen(a)) },
            Triple("broom", L.t("Limpiar la TV", "Clean the TV"), L.t("Borrar caché, más rápida", "Clear cache, faster")) to { TvExtra.clean(a, view) },
            Triple("copy", L.t("Copia de apps", "Apps backup"), L.t("Guardar y restaurar APKs", "Save and restore APKs")) to {
                Dlg(a).title(L.t("Copia de apps de la TV", "TV apps backup"))
                    .option("download", L.t("Guardar todas en el teléfono", "Save all to the phone")) {
                        Ops.io.execute {
                            val pk = try { Adb.sh("pm list packages -3").lines().mapNotNull { it.trim().removePrefix("package:").ifEmpty { null } } } catch (_: Exception) { emptyList() }
                            Ops.main.post { TvExtra.backup(a, pk, view) }
                        }
                    }
                    .option("restore", L.t("Restaurar una copia", "Restore a backup")) { TvExtra.restore(a, view) }
                    .btn(L.t("Cerrar", "Close"), Pal.sub).show()
            },
        )
        var row: LinearLayout? = null
        items.forEachIndexed { i, (t, go) ->
            if (i % 2 == 0) { row = a.hbox(); col.addView(row, lp(MATCH, WRAP)) }
            val v = a.vbox().apply { background = ripple(round(Pal.card, 20f), 20f); setPadding(14.dp, 14.dp, 10.dp, 14.dp); setOnClickListener { go() } }.press()
            val ic = FrameLayout(a).apply { background = round(Pal.accentSoft, 14f) }
            ic.addView(ImageView(a).apply { setImageDrawable(Ic(t.first, Pal.accent)) }, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
            v.addView(ic, lp(42.dp, 42.dp))
            v.addView(a.label(t.second, 14.5f, Pal.text, true, 1), lp(MATCH, WRAP).m(t = 12.dp))
            v.addView(a.label(t.third, 11.5f, Pal.sub, lines = 2), lp(MATCH, WRAP).m(t = 4.dp))
            row!!.addView(v, lp(0, MATCH, 1f).m(if (i % 2 == 0) 0 else 5.dp, 0, if (i % 2 == 1) 0 else 5.dp, 10.dp))
        }
    }

    private fun pickAndInstall() {
        Dlg(a).title(L.t("Instalar en la TV", "Install on TV"))
            .option("apk", L.t("Elegir APK del teléfono", "Pick an APK from the phone")) {
                a.pickFiles { uris -> installUris(uris) }
            }
            .option("folder", L.t("Buscar en mis APKs", "Browse my APKs")) { a.push(FilesScreen(a, Mode.Category(Cat.APKS))) }
            .btn(L.t("Cerrar", "Close"), Pal.sub).show()
    }

    private fun copyUris(uris: List<android.net.Uri>, job: Job): List<File> {
        val dir = File(a.cacheDir, "tvin").apply { deleteRecursively(); mkdirs() }
        return uris.map { u ->
            var name = "archivo"
            a.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
            val f = File(dir, name)
            a.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            job.check(); f
        }
    }

    private fun installUris(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        var errors: List<String> = emptyList()
        Ops.run(a, L.t("Instalando en la TV", "Installing on TV"), { job -> val f = copyUris(uris, job); job.total = f.size.toLong(); errors = Adb.install(a, f, job) }) { err ->
            installResult(a, view, err, errors, uris.size)
        }
    }

    private fun pickAndPush() = a.pickFiles { uris ->
        if (uris.isEmpty()) return@pickFiles
        Ops.run(a, L.t("Enviando a la TV", "Sending to TV"), { job -> Adb.push(copyUris(uris, job), "/sdcard/Download/", job) }) { err ->
            if (err == null) Snack.show(view, L.t("Enviado a Download de la TV", "Sent to the TV's Download folder"))
            else if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
        }
    }

    private fun shot() {
        var f: File? = null
        Ops.run(a, L.t("Tomando captura", "Taking screenshot"), { f = Adb.screenshot(a) }) { err ->
            val x = f
            if (err != null || x == null) { Snack.show(view, L.t("Error: ", "Error: ") + (err?.message ?: "")); return@run }
            ViewerActivity.open(a, x)
        }
    }

    private fun record() {
        val start = System.currentTimeMillis()
        val t = a.label("0:00", 34f, Pal.text, true).apply { gravity = Gravity.CENTER }
        val dot = View(a).apply { background = round(Pal.danger, 8f) }
        val box = a.hbox().apply { gravity = Gravity.CENTER }
        box.addView(dot, lp(16.dp, 16.dp).m(r = 12.dp)); box.addView(t)
        val d = Dlg(a).title(L.t("Grabando la TV", "Recording the TV")).add(box, lp(MATCH, WRAP).m(t = 8.dp, b = 8.dp))
            .message(L.t("Máximo 3 minutos. La grabación no lleva audio.", "Up to 3 minutes. The recording has no audio."))
        d.d.setCancelable(false)
        val tick = object : Runnable { override fun run() {
            val s = (System.currentTimeMillis() - start) / 1000; t.text = "%d:%02d".format(s / 60, s % 60)
            dot.alpha = if (s % 2 == 0L) 1f else 0.3f
            if (d.d.isShowing) t.postDelayed(this, 500)
        } }
        val worker = Thread { try { Adb.sh("screenrecord --time-limit 180 /sdcard/.bf_rec.mp4") } catch (_: Exception) {} }
        worker.start()
        d.btn(L.t("Detener y guardar", "Stop and save"), Pal.danger) {
            var out: File? = null
            Ops.run(a, L.t("Guardando video", "Saving video"), {
                try { Adb.require().shell("pkill -INT screenrecord") } catch (_: Exception) {}
                worker.join(8000); Thread.sleep(800)
                val dir = File(Storage.root, "Movies/TV").apply { mkdirs() }
                val f = Ops.unique(dir, "TV_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4")
                Adb.require().pull(f, "/sdcard/.bf_rec.mp4"); Adb.sh("rm -f /sdcard/.bf_rec.mp4")
                Ops.scan(a, listOf(f)); out = f
            }) { err -> val f = out; if (err == null && f != null) ViewerActivity.open(a, f) else Snack.show(view, L.t("Error: ", "Error: ") + (err?.message ?: "")) }
        }
        d.show(); tick.run()
    }

    override fun resume() { build() }

    companion object {
        fun installResult(a: Activity, root: android.view.ViewGroup, err: Throwable?, errors: List<String>, n: Int) {
            when {
                err != null && err !is Cancelled -> Snack.show(root, L.t("Error: ", "Error: ") + (err.message ?: ""))
                errors.isEmpty() && err == null -> Snack.show(root, L.t("Instalado en la TV: ", "Installed on TV: ") + n)
                errors.isNotEmpty() -> Dlg(a).title(L.t("Algunos no se instalaron", "Some weren't installed")).message(errors.joinToString("\n\n")).btn(L.t("Cerrar", "Close")).show()
            }
        }
    }
}

// =================== CONTROL REMOTO ===================
class RemoteCtlScreen(a: MainActivity) : Screen(a), VolumeKeys {
    private val night = Night.enter(a)
    override val view = FrameLayout(a)
    var status: StatusPanel? = null

    private fun btn(icon: String, code: Int, size: Int = 60, bg: Int = Pal.card, fg: Int = Pal.text, repeat: Boolean = false): View {
        val v = FrameLayout(a).apply { background = ripple(round(bg, size / 2f), size / 2f); elevation = 2f.dp }
        v.addView(ImageView(a).apply { setImageDrawable(Ic(icon, fg, 2f)) }, FrameLayout.LayoutParams((size * 0.42f).toInt().dp, (size * 0.42f).toInt().dp, Gravity.CENTER))
        v.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); keyOrVol(code) }
        if (repeat) v.setOnLongClickListener { x ->
            val r = object : Runnable { override fun run() { if (x.isPressed) { keyOrVol(code); x.postDelayed(this, 130) } } }
            r.run(); true
        }
        v.press(0.88f)
        v.layoutParams = lp(size.dp, size.dp)
        return v
    }

    init {
        view.setBackgroundColor(Pal.bg)
        a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val titleBox = a.hbox().apply { background = ripple(null, 14f); setPadding(6.dp, 6.dp, 6.dp, 6.dp); setOnClickListener { v -> switchTv(v) } }
        titleBox.addView(a.label(Adb.device?.name ?: L.t("Control remoto", "Remote"), 20f, Pal.text, true, 1), lp(WRAP, WRAP).m(r = 6.dp))
        if (Adb.saved().size > 1) titleBox.addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)); rotation = 90f }, lp(16.dp, 16.dp))
        bar.addView(titleBox, lp(0, WRAP, 1f))
        bar.addView(a.iconBtn("moon", if (night) 0xFFFBBF24.toInt() else Pal.text) { v -> Night.menu(a, v) { a.pop(); a.push(RemoteCtlScreen(a), false) } })
        bar.addView(a.iconBtn("clock") { a.push(TimersScreen(a)) })
        bar.addView(a.iconBtn("mic", Pal.accent) { Voice.listen(a) { view } })
        bar.addView(a.iconBtn("power", Pal.danger) { Adb.key(26) })
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(16.dp, 0, 16.dp, 30.dp) }
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        // fila de arriba
        val r1 = a.hbox().apply { gravity = Gravity.CENTER }
        r1.addView(btn("back", 4).apply { (layoutParams as LinearLayout.LayoutParams).setMargins(10.dp, 0, 10.dp, 0) })
        r1.addView(btn("home", 3).apply { (layoutParams as LinearLayout.LayoutParams).setMargins(10.dp, 0, 10.dp, 0) })
        r1.addView(btn("list", 82).apply { (layoutParams as LinearLayout.LayoutParams).setMargins(10.dp, 0, 10.dp, 0) })
        r1.addView(btn("settings", 176).apply { (layoutParams as LinearLayout.LayoutParams).setMargins(10.dp, 0, 10.dp, 0) })
        Remotes.bar(a, Remotes.BOX) { view }?.let { col.addView(it, lp(MATCH, WRAP).m(t = 2.dp, b = 12.dp)) }
        col.addView(TvExtra.launcherRow(a), lp(MATCH, WRAP).m(t = 4.dp, b = 14.dp))
        col.addView(Scenes.row(a, { view }, listOf(L.t("Buscar mi control", "Find my remote") to { FindRemote.start(a, view) })), lp(MATCH, WRAP).m(b = 12.dp))
        status = StatusPanel(a) { view }
        col.addView(status, lp(MATCH, WRAP).m(b = 14.dp))
        col.addView(r1, lp(MATCH, WRAP).m(t = 10.dp))

        // botones o panel táctil
        val modes = a.hbox().apply { background = round(Pal.card, 16f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        val padBox = FrameLayout(a)
        val touch = touchpad()
        val mouse = mousepad()
        // 0 = botones, 1 = panel táctil, 2 = ratón
        var mode = Prefs.sp.getInt("tvMode", if (Prefs.sp.getBoolean("tvTouch", false)) 1 else 0)
        if (mode == 2 && !Mouse.ready) mode = 1
        fun paintModes() {
            for (i in 0 until modes.childCount) (modes.getChildAt(i) as TextView).apply { val on = i == mode; setTextColor(if (on) Color.WHITE else Pal.text); background = ripple(if (on) round(Pal.accent, 12f) else null, 12f) }
            padBox.getChildAt(0)?.visibility = if (mode == 0) View.VISIBLE else View.GONE
            touch.visibility = if (mode == 1) View.VISIBLE else View.GONE
            mouse.visibility = if (mode == 2) View.VISIBLE else View.GONE
        }
        fun setMode(m: Int) {
            if (m == mode) return
            if (mode == 2) Mouse.hide()
            if (m == 2 && !Mouse.ready) {
                Ops.run(a, L.t("Preparando el ratón en la TV", "Setting up the mouse on the TV"), { job -> Mouse.prepare(a, job) }) { err ->
                    if (err != null) { Dlg(a).title(L.t("No se pudo activar el ratón", "Couldn't turn on the mouse")).message(err.message ?: "").btn(L.t("Entendido", "OK")).show(); return@run }
                    mode = 2; Prefs.sp.edit().putInt("tvMode", 2).apply(); paintModes()
                    Snack.show(view, L.t("Listo. Mira la flechita en la TV.", "Done. Look for the arrow on the TV."))
                }
                return
            }
            mode = m; Prefs.sp.edit().putInt("tvMode", m).apply(); paintModes()
            if (m == 2) Mouse.show()
        }
        listOf(L.t("Botones", "Buttons"), L.t("Panel táctil", "Touchpad"), L.t("Ratón", "Mouse")).forEachIndexed { i, t ->
            modes.addView(a.label(t, 14f, Pal.text, true).apply { gravity = Gravity.CENTER; setPadding(4.dp, 10.dp, 4.dp, 10.dp); setOnClickListener { setMode(i) } }, lp(0, WRAP, 1f))
        }
        col.addView(modes, lp(MATCH, WRAP).m(t = 20.dp))
        // cruceta
        val pad = FrameLayout(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Pal.card) }; elevation = 6f.dp }
        fun arrow(icon: String, code: Int, g: Int, rot: Float) = FrameLayout(a).apply {
            background = ripple(null, 40f)
            addView(ImageView(a).apply { setImageDrawable(Ic(icon, Pal.text, 2.4f)); rotation = rot }, FrameLayout.LayoutParams(30.dp, 30.dp, Gravity.CENTER))
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Adb.key(code) }
            setOnLongClickListener { x -> val r = object : Runnable { override fun run() { if (x.isPressed) { Adb.key(code); x.postDelayed(this, 120) } } }; r.run(); true }
            press(0.9f)
            layoutParams = FrameLayout.LayoutParams(78.dp, 78.dp, g)
        }
        pad.addView(arrow("chev", 19, Gravity.TOP or Gravity.CENTER_HORIZONTAL, -90f))
        pad.addView(arrow("chev", 20, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 90f))
        pad.addView(arrow("chev", 21, Gravity.START or Gravity.CENTER_VERTICAL, 180f))
        pad.addView(arrow("chev", 22, Gravity.END or Gravity.CENTER_VERTICAL, 0f))
        val ok = a.label("OK", 20f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = ripple(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Pal.accent) }, 50f); elevation = 4f.dp
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Adb.key(23) }; press(0.9f)
        }
        pad.addView(ok, FrameLayout.LayoutParams(96.dp, 96.dp, Gravity.CENTER))
        padBox.addView(pad, FrameLayout.LayoutParams(270.dp, 270.dp, Gravity.CENTER))
        padBox.addView(touch, FrameLayout.LayoutParams(MATCH, 300.dp))
        padBox.addView(mouse, FrameLayout.LayoutParams(MATCH, 340.dp))
        col.addView(padBox, lp(MATCH, WRAP).m(t = 18.dp))
        paintModes()

        // volumen y reproducción
        val r2 = a.hbox().apply { gravity = Gravity.CENTER }
        for ((ic, code) in listOf("voldown" to 25, "mute" to 164, "volup" to 24)) r2.addView(btn(ic, code, 58, repeat = code != 164).apply { (layoutParams as LinearLayout.LayoutParams).setMargins(12.dp, 0, 12.dp, 0) })
        if (Samsung.linked) Samsung.connect()
        col.addView(r2, lp(MATCH, WRAP).m(t = 28.dp))
        val r3 = a.hbox().apply { gravity = Gravity.CENTER }
        for ((ic, code) in listOf("prev" to 89, "play" to 85, "next" to 90)) r3.addView(btn(ic, code, 58).apply { (layoutParams as LinearLayout.LayoutParams).setMargins(12.dp, 0, 12.dp, 0) })
        col.addView(r3, lp(MATCH, WRAP).m(t = 16.dp))

        // teclado
        val kb = a.hbox().apply { background = round(Pal.card, 18f); setPadding(14.dp, 0, 6.dp, 0) }
        val et = a.inputField("", L.t("Escribe aquí y sale en la TV", "Type here and it shows on the TV")).apply {
            background = null; setPadding(4.dp, 15.dp, 8.dp, 15.dp)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
            typeface = android.graphics.Typeface.DEFAULT
        }
        // teclado en vivo: cada letra que escribes (o borras) se manda al momento
        var last = ""
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val now = s?.toString() ?: ""
                var p = 0; while (p < now.length && p < last.length && now[p] == last[p]) p++
                val dels = last.length - p; val adds = now.substring(p)
                if (dels > 0) Adb.ex.execute { try { Adb.sh("input keyevent " + List(dels) { "67" }.joinToString(" ")) } catch (_: Exception) {} }
                if (adds.isNotEmpty()) Adb.text(adds)
                last = now
            }
        })
        et.setOnEditorActionListener { _, _, _ -> Adb.key(66); true }
        kb.addView(et, lp(0, WRAP, 1f))
        kb.addView(a.iconBtn("backspace", Pal.sub) { if (et.text.isNotEmpty()) et.text.delete(et.text.length - 1, et.text.length) else Adb.key(67) })
        kb.addView(a.iconBtn("check", Pal.accent) { Adb.key(66) })
        col.addView(kb, lp(MATCH, WRAP).m(t = 28.dp))
        col.addView(a.label(L.t("Lo que escribes aparece en la TV al momento. La palomita es Enter (buscar).", "What you type appears on the TV right away. The check is Enter (search)."), 12.5f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 8.dp))
        for (i in 0 until col.childCount) col.getChildAt(i).popIn(50L * i, 18f)
    }

    /** Panel táctil: desliza = flechas, toque = OK, mantener = Atrás */
    private fun touchpad(): View {
        val box = FrameLayout(a).apply { background = round(Pal.card, 28f); elevation = 4f.dp }
        val hint = a.label(L.t("Desliza para moverte\nToca para OK  ·  Mantén para Atrás", "Swipe to move\nTap for OK  ·  Hold for Back"), 14f, Pal.sub).apply { gravity = Gravity.CENTER }
        box.addView(hint, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        val dot = View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Pal.accentSoft) }; alpha = 0f }
        box.addView(dot, FrameLayout.LayoutParams(70.dp, 70.dp))
        var sx = 0f; var sy = 0f; var ax = 0f; var ay = 0f; var t0 = 0L; var moved = false
        val step = 46f.dp
        val hold = Runnable { if (!moved) { box.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); Adb.key(4); moved = true } }
        box.setOnTouchListener { v, e ->
            dot.x = e.x - 35f.dp; dot.y = e.y - 35f.dp
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.parent?.requestDisallowInterceptTouchEvent(true); sx = e.x; sy = e.y; ax = 0f; ay = 0f; t0 = System.currentTimeMillis(); moved = false; dot.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120).start(); v.postDelayed(hold, 550) }
                MotionEvent.ACTION_MOVE -> {
                    ax += e.x - sx; ay += e.y - sy; sx = e.x; sy = e.y
                    if (Math.abs(ax) > 10f.dp || Math.abs(ay) > 10f.dp) { if (!moved) v.removeCallbacks(hold); moved = true }
                    while (Math.abs(ax) >= step || Math.abs(ay) >= step) {
                        if (Math.abs(ax) >= Math.abs(ay)) { Adb.key(if (ax > 0) 22 else 21); ax -= Math.signum(ax) * step }
                        else { Adb.key(if (ay > 0) 20 else 19); ay -= Math.signum(ay) * step }
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(hold)
                    if (!moved && System.currentTimeMillis() - t0 < 500 && e.actionMasked == MotionEvent.ACTION_UP) { v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Adb.key(23); dot.animate().scaleX(1.6f).scaleY(1.6f).alpha(0f).setDuration(250).start() }
                    else dot.animate().alpha(0f).setDuration(200).start()
                }
            }
            true
        }
        return box
    }

    /** El volumen va a la TV Samsung (y su barra de sonido) si así lo elegiste */
    private fun keyOrVol(code: Int) {
        when (code) { 24 -> Vol.up(); 25 -> Vol.down(); 164 -> Vol.mute(); else -> Adb.key(code) }
        if (code == 24 || code == 25 || code == 164 || code == 26) status?.soon()
    }

    /** Fila de la TV Samsung y la barra dentro del mismo control */
    private fun samsungRow(): View {
        val row = a.hbox().apply { background = round(Pal.card, 18f); setPadding(14.dp, 8.dp, 8.dp, 8.dp) }
        val tc = a.vbox()
        tc.addView(a.label(L.t("Volumen va a:", "Volume goes to:"), 12f, Pal.sub, lines = 1))
        val sw = a.label("", 14.5f, Pal.accent, true, 1).apply { background = ripple(null, 10f) }
        fun paint() { sw.text = Vol.short() + "  ›" }
        paint()
        sw.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Vol.next(); paint() }
        tc.addView(sw, lp(MATCH, WRAP).m(t = 2.dp))
        row.addView(tc, lp(0, WRAP, 1f))
        fun b(icon: String, color: Int, act: (View) -> Unit) = FrameLayout(a).apply {
            background = ripple(round(Pal.bg, 22f), 22f)
            addView(ImageView(a).apply { setImageDrawable(Ic(icon, color, 2f)) }, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); act(it) }; press(0.9f)
        }
        if (Samsung.linked) {
            row.addView(b("power", Pal.danger) { Samsung.power { w -> Snack.show(view, if (w) L.t("Prendiendo la TV Samsung...", "Turning the Samsung TV on...") else L.t("Apagando la TV Samsung", "Turning the Samsung TV off")) } }, lp(44.dp, 44.dp).m(l = 6.dp))
            row.addView(b("hdmi", Pal.text) { Samsung.key("KEY_SOURCE") }, lp(44.dp, 44.dp).m(l = 6.dp))
            row.addView(b("tv", Pal.accent) { a.push(SamsungScreen(a)) }, lp(44.dp, 44.dp).m(l = 6.dp))
        }
        if (Soundbar.linked) row.addView(b("audio", Pal.accent) { a.push(SoundbarScreen(a)) }, lp(44.dp, 44.dp).m(l = 6.dp))
        return row
    }

    /** Modo ratón: un dedo mueve el cursor, toque = clic, dos dedos = desplazar, mantener = clic largo */
    private fun mousepad(): View {
        val box = FrameLayout(a).apply { background = round(Pal.card, 28f); elevation = 4f.dp }
        val hint = a.label(L.t("Desliza un dedo para mover la flechita\nToca = clic  ·  Mantén = clic largo\nDos dedos = subir y bajar",
            "Slide one finger to move the arrow\nTap = click  ·  Hold = long click\nTwo fingers = scroll"), 14f, Pal.sub).apply { gravity = Gravity.CENTER; setLineSpacing(3f.dp, 1f); setPadding(0, 0, 0, 4.dp) }
        box.addView(hint, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        val dot = View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Pal.accentSoft) }; alpha = 0f }
        box.addView(dot, FrameLayout.LayoutParams(60.dp, 60.dp))
        val dens = a.resources.displayMetrics.density
        var lx = 0f; var ly = 0f; var lt = 0L; var t0 = 0L; var dist = 0f; var two = false; var done = false
        var scx = 0f; var scy = 0f
        val sendScroll = object : Runnable { override fun run() { if (scx != 0f || scy != 0f) { Mouse.scroll(scx, scy); scx = 0f; scy = 0f }; if (two) box.postDelayed(this, 170) } }
        val hold = Runnable { if (!done && !two && dist < 10f.dp) { done = true; box.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); Mouse.longClick(); dot.animate().scaleX(1.8f).scaleY(1.8f).alpha(0f).setDuration(400).start() } }
        fun avg(e: MotionEvent): Pair<Float, Float> { var x = 0f; var y = 0f; for (i in 0 until e.pointerCount) { x += e.getX(i); y += e.getY(i) }; return x / e.pointerCount to y / e.pointerCount }
        box.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    lx = e.x; ly = e.y; lt = System.currentTimeMillis(); t0 = lt; dist = 0f; two = false; done = false
                    dot.x = e.x - 30f.dp; dot.y = e.y - 30f.dp; dot.scaleX = 1f; dot.scaleY = 1f
                    dot.animate().alpha(1f).setDuration(100).start(); v.postDelayed(hold, 600); Mouse.show()
                }
                MotionEvent.ACTION_POINTER_DOWN -> { two = true; v.removeCallbacks(hold); val (x, y) = avg(e); lx = x; ly = y; v.postDelayed(sendScroll, 170) }
                MotionEvent.ACTION_POINTER_UP -> { val (x, y) = avg(e); lx = x; ly = y }
                MotionEvent.ACTION_MOVE -> {
                    val (x, y) = if (two) avg(e) else e.x to e.y
                    val dx = (x - lx) / dens; val dy = (y - ly) / dens
                    val now = System.currentTimeMillis(); val dt = (now - lt).coerceAtLeast(1)
                    dist += Math.hypot((x - lx).toDouble(), (y - ly).toDouble()).toFloat()
                    lx = x; ly = y; lt = now
                    if (two) { scx += dx * 3f; scy += dy * 3f }
                    else {
                        // más rápido el dedo = más lejos llega (como un ratón de verdad)
                        val speed = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat() / dt
                        val gain = 1.5f * (1f + (speed * 1.8f).coerceAtMost(2.5f))
                        Mouse.move(dx * gain, dy * gain)
                        dot.x = e.x - 30f.dp; dot.y = e.y - 30f.dp
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(hold)
                    if (two) { v.removeCallbacks(sendScroll); two = false; sendScroll.run() }
                    else if (!done && e.actionMasked == MotionEvent.ACTION_UP && dist < 10f.dp && System.currentTimeMillis() - t0 < 350) {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Mouse.click()
                        dot.animate().scaleX(1.6f).scaleY(1.6f).alpha(0f).setDuration(250).start()
                    } else dot.animate().alpha(0f).setDuration(200).start()
                }
            }
            true
        }
        return box
    }

    /** Cambiar a otra TV guardada */
    private fun switchTv(anchor: View) {
        val others = Adb.saved().filter { it.host != Adb.device?.host }
        if (others.isEmpty()) return
        PopMenu.show(anchor, others.map { d ->
            PopMenu.Item("tv", d.name) {
                var dev: Adb.Device? = null
                Ops.run(a, L.t("Cambiando a ", "Switching to ") + d.name, { dev = if (d.tls) Adb.connectTls(a, d.host, d.port.takeIf { it > 0 }) else Adb.connect(a, d.host, d.port) }) { err ->
                    if (err != null || dev == null) { Snack.show(view, L.t("No se pudo conectar a ", "Couldn't connect to ") + d.name); return@run }
                    TvService.start(a)
                    a.pop(); a.push(RemoteCtlScreen(a), false)
                }
            }
        })
    }

    override fun back(): Boolean { a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (Mouse.ready) Mouse.hide(); return false }
    override fun closed() = Night.exit(a, night)
}

// =================== APPS DE LA TV ===================
class TvAppsScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val list = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
    private val sub = a.label("", 12.5f, Pal.sub, lines = 1)
    private var system = false
    private val spin = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox(); tc.addView(a.label(L.t("Apps de la TV", "TV apps"), 20f, Pal.text, true), lp(MATCH, WRAP)); tc.addView(sub, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("sort") { SortPick.show(a, "tvapps", listOf(SortPick.NAME, SortPick.Opt("apk", "Nombre interno", "Package name"), SortPick.Opt("clock", "Fecha de instalación", "Install date", true))) { load() } })
        bar.addView(a.iconBtn("more") { v -> PopMenu.show(v, listOf(
            PopMenu.Item("download", L.t("Copia de seguridad de todas", "Back up all")) {
                Ops.io.execute {
                    val pk = try { Adb.sh("pm list packages -3").lines().mapNotNull { it.trim().removePrefix("package:").ifEmpty { null } } } catch (_: Exception) { emptyList() }
                    Ops.main.post { if (pk.isEmpty()) a.toast(L.t("No hay apps para guardar", "No apps to save")) else TvExtra.backup(a, pk, view) }
                }
            },
            PopMenu.Item("restore", L.t("Restaurar una copia", "Restore a backup")) { TvExtra.restore(a, view) },
            PopMenu.Item("settings", if (system) L.t("Ocultar apps del sistema", "Hide system apps") else L.t("Mostrar apps del sistema", "Show system apps")) { system = !system; load() },
        )) })
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 30.dp) }
        col.addView(spin, lp(MATCH, 40.dp).m(t = 20.dp))
        col.addView(list, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        load()
    }

    private val labels = HashMap<String, String>()
    private val views = HashMap<String, Triple<ImageView, ImageView, TextView>>()
    @Volatile private var iconGen = 0

    private fun nice(pkg: String) = labels[pkg]?.takeIf { it.isNotBlank() } ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }

    /** Trae los íconos y nombres reales uno por uno (se guardan para la próxima vez) */
    private fun loadIcons(pkgs: List<String>, disabled: Set<String>) {
        val g = ++iconGen
        Thread {
            for (p in pkgs) {
                if (g != iconGen || view.parent == null && !view.isAttachedToWindow) break
                val info = (TvIcons.quick(a, p)?.takeIf { it.icon != null }) ?: try { TvIcons.get(a, p) } catch (_: Exception) { null } ?: continue
                Ops.main.post {
                    if (info.label.isNotBlank()) labels[p] = info.label
                    val (small, big, name) = views[p] ?: return@post
                    if (info.label.isNotBlank()) name.text = info.label + if (p in disabled) L.t("  (deshabilitada)", "  (disabled)") else ""
                    info.icon?.let { b -> big.setImageBitmap(b); small.visibility = View.INVISIBLE; (big.parent as View).background = null; big.alpha = 0f; big.animate().alpha(if (p in disabled) 0.5f else 1f).setDuration(220).start() }
                }
            }
        }.start()
    }

    private fun load() {
        spin.visibility = View.VISIBLE; list.removeAllViews()
        Ops.io.execute {
            val r = try {
                val all = Adb.sh("pm list packages ${if (system) "" else "-3"}").lines().mapNotNull { it.trim().removePrefix("package:").ifEmpty { null } }
                val disabled = Adb.sh("pm list packages -d").lines().map { it.trim().removePrefix("package:") }.toSet()
                val inst = if (SortPick.by("tvapps") == 2) try {
                    // fecha de instalación de cada app (una sola consulta)
                    val m = HashMap<String, String>(); var cur: String? = null
                    Adb.sh("dumpsys package packages | grep -E '^  Package \\[|firstInstallTime'").lines().forEach { l ->
                        Regex("Package \\[([^\\]]+)\\]").find(l)?.let { cur = it.groupValues[1] }
                        if (l.contains("firstInstallTime=")) cur?.let { m[it] = l.substringAfter("firstInstallTime=").trim() }
                    }; m
                } catch (_: Exception) { emptyMap<String, String>() } else emptyMap()
                Result.success(SortPick.sort("tvapps", all, listOf(compareBy { nice(it).lowercase() }, compareBy { it }, compareBy { inst[it] ?: "" })) to disabled)
            } catch (e: Exception) { Result.failure(e) }
            Ops.main.post {
                spin.visibility = View.GONE
                r.onFailure { list.addView(a.label(it.message ?: "Error", 14f, Pal.sub).apply { setPadding(14.dp, 14.dp, 14.dp, 14.dp) }) }
                r.onSuccess { (pkgs, disabled) ->
                    sub.text = "${pkgs.size} apps"
                    pkgs.forEachIndexed { i, p ->
                        val row = a.hbox().apply { setPadding(12.dp, 12.dp, 12.dp, 12.dp); background = ripple(null, 16f); setOnClickListener { menu(p, p in disabled) } }
                        val ic = FrameLayout(a).apply { background = round(if (p in disabled) Pal.card2 else Pal.accentSoft, 12f) }
                        val small = ImageView(a).apply { setImageDrawable(Ic("apk", if (p in disabled) Pal.sub else Pal.accent)) }
                        val big = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_CENTER; clipToOutline = true; outlineProvider = RoundOutline(12f.dp) }
                        ic.addView(small, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
                        ic.addView(big, FrameLayout.LayoutParams(MATCH, MATCH))
                        row.addView(ic, lp(46.dp, 46.dp).m(r = 14.dp))
                        val tc = a.vbox()
                        val name = a.label(nice(p) + if (p in disabled) L.t("  (deshabilitada)", "  (disabled)") else "", 15.5f, if (p in disabled) Pal.sub else Pal.text, lines = 1)
                        tc.addView(name, lp(MATCH, WRAP))
                        views[p] = Triple(small, big, name)
                        if (p in disabled) big.alpha = 0.5f
                        tc.addView(a.label(p, 12f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 3.dp))
                        row.addView(tc, lp(0, WRAP, 1f))
                        list.addView(row, lp(MATCH, WRAP))
                        if (i < 15) row.popIn(25L * i, 8f)
                    }
                    loadIcons(pkgs, disabled)
                }
            }
        }
    }

    private fun run(title: String, cmd: String, reload: Boolean = true) {
        var out = ""
        Ops.run(a, title, { out = Adb.sh(cmd).trim() }) { err ->
            Snack.show(view, if (err != null) L.t("Error: ", "Error: ") + (err.message ?: "") else out.lines().lastOrNull()?.take(80)?.ifEmpty { L.t("Listo", "Done") } ?: L.t("Listo", "Done"))
            if (reload) load()
        }
    }

    private fun confirm(t: String, m: String, ok: () -> Unit) =
        Dlg(a).title(t).message(m).btn(L.t("Cancelar", "Cancel"), Pal.sub).btn(L.t("Sí, hacerlo", "Yes, do it"), Pal.danger) { ok() }.show()

    private fun menu(p: String, disabled: Boolean) {
        val q = Adb.q(p)
        Dlg(a).title(nice(p)).message(p)
            .option("open", L.t("Abrir en la TV", "Open on TV")) { run(L.t("Abriendo", "Opening"), "monkey -p $q -c android.intent.category.LEANBACK_LAUNCHER 1 || monkey -p $q 1", false) }
            .option("close", L.t("Forzar detención", "Force stop")) { run(L.t("Deteniendo", "Stopping"), "am force-stop $q", false) }
            .option("broom", L.t("Borrar datos", "Clear data")) { confirm(L.t("¿Borrar datos?", "Clear data?"), L.t("La app queda como recién instalada (se borran cuentas y ajustes).", "The app will be like freshly installed (accounts and settings are erased)."), { run(L.t("Borrando datos", "Clearing data"), "pm clear $q", false) }) }
            .option("hidden", if (disabled) L.t("Habilitar", "Enable") else L.t("Deshabilitar", "Disable")) { run(L.t("Cambiando", "Changing"), if (disabled) "pm enable $q" else "pm disable-user --user 0 $q") }
            .option("eye", L.t("Permisos", "Permissions")) { perms(p) }
            .option("download", L.t("Extraer APK al teléfono", "Extract APK to phone")) { extract(p) }
            .option("copy", L.t("Copia de seguridad (APK)", "Back up (APK)")) { TvExtra.backup(a, listOf(p), view) }
            .option("trash", L.t("Desinstalar", "Uninstall"), Pal.danger) { confirm(L.t("¿Desinstalar ${nice(p)}?", "Uninstall ${nice(p)}?"), p) { run(L.t("Desinstalando", "Uninstalling"), "pm uninstall $q || pm uninstall --user 0 $q") } }
            .show()
    }

    private fun extract(p: String) {
        var out: File? = null
        Ops.run(a, L.t("Sacando APK", "Extracting APK"), { job ->
            val paths = Adb.sh("pm path ${Adb.q(p)}").lines().mapNotNull { it.trim().removePrefix("package:").ifEmpty { null } }
            if (paths.isEmpty()) throw IOException(L.t("No se encontró el APK", "APK not found"))
            val dir = File(Storage.root, "Best Files/TV Apps").apply { mkdirs() }
            val f = Ops.unique(dir, "${nice(p)}_$p.apk")
            job.current = f.name
            Adb.require().pull(f, paths.first())
            Ops.scan(a, listOf(f)); out = f
        }) { err ->
            val f = out
            if (err != null || f == null) Snack.show(view, L.t("Error: ", "Error: ") + (err?.message ?: ""))
            else Snack.show(view, L.t("Guardado en Best Files/TV Apps", "Saved to Best Files/TV Apps"), L.t("Ver", "View")) { a.push(FilesScreen(a, Mode.Folder(f.parentFile!!))) }
        }
    }

    private fun perms(p: String) {
        val box = a.vbox()
        val d = Dlg(a).title(L.t("Permisos", "Permissions")).message(nice(p)).scrollable(box)
        d.btn(L.t("Cerrar", "Close"))
        val spin = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
        box.addView(spin, lp(MATCH, 40.dp))
        d.show()
        Ops.io.execute {
            val dump = try { Adb.sh("dumpsys package ${Adb.q(p)}") } catch (e: Exception) { "" }
            val perms = LinkedHashMap<String, Boolean>()
            var inRuntime = false
            for (l in dump.lines()) {
                val t = l.trim()
                if (t.startsWith("runtime permissions:")) { inRuntime = true; continue }
                if (inRuntime) {
                    val m = Regex("^([\\w.]+): granted=(true|false)").find(t)
                    if (m != null) perms[m.groupValues[1]] = m.groupValues[2] == "true" else if (t.isNotEmpty() && !t.contains("granted=")) inRuntime = false
                }
            }
            Ops.main.post {
                box.removeAllViews()
                if (perms.isEmpty()) box.addView(a.label(L.t("Esta app no tiene permisos que se puedan cambiar.", "This app has no changeable permissions."), 14f, Pal.sub))
                for ((perm, on) in perms) {
                    val cb = a.checkRow(perm.substringAfterLast('.').replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }, on)
                    cb.setOnCheckedChangeListener { _, c ->
                        Adb.ex.execute { try { Adb.sh("pm ${if (c) "grant" else "revoke"} ${Adb.q(p)} $perm") } catch (_: Exception) {} }
                    }
                    box.addView(cb, lp(MATCH, WRAP))
                }
            }
        }
    }

    override fun resume() {}
}

@Suppress("unused") private fun TextView.n() {}
