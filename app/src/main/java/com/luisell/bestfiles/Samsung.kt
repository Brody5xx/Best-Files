package com.luisell.bestfiles

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.Base64
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * TV Samsung (Tizen) por Wi-Fi, como el control de SmartThings.
 * La primera vez la TV pregunta "¿Permitir?" y hay que aceptar con el control de la TV.
 * Si la barra de sonido está conectada por HDMI (ARC), el volumen de la TV la controla también.
 */
object Samsung {
    class Tv(val host: String, val name: String, val mac: String)
    class App(val id: String, val name: String)

    @Volatile var state = 0          // 0 = desconectada, 1 = conectando, 2 = esperando que aceptes en la TV, 3 = conectada
    val listeners = ArrayList<() -> Unit>()
    private fun changed() = Ops.main.post { listeners.toList().forEach { it() } }
    var apps: List<App> = emptyList(); private set

    private var ws: WebSocket? = null
    private val pending = ArrayList<String>()
    private val ex = Executors.newSingleThreadExecutor()

    val linked get() = Prefs.sp.getString("sam_host", null) != null
    val tv: Tv? get() = Prefs.sp.getString("sam_host", null)?.let { Tv(it, Prefs.sp.getString("sam_name", null) ?: "Samsung TV", Prefs.sp.getString("sam_mac", "") ?: "") }

    /** El volumen del control de la otra TV (Android) va por la Samsung (barra de sonido) */
    var volHere: Boolean
        get() = linked && Prefs.sp.getBoolean("sam_vol", true)
        set(v) { Prefs.sp.edit().putBoolean("sam_vol", v).apply() }

    private val client by lazy {
        // la TV usa un certificado propio, por eso se acepta (solo para la TV)
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }
        OkHttpClient.Builder().sslSocketFactory(ssl.socketFactory, tm).hostnameVerifier { _, _ -> true }
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()
    }

    /** Pregunta a un equipo si es una TV Samsung; devuelve su información o null */
    fun info(host: String): Tv? = try {
        val c = OkHttpClient.Builder().connectTimeout(1500, TimeUnit.MILLISECONDS).readTimeout(2500, TimeUnit.MILLISECONDS).build()
        c.newCall(Request.Builder().url("http://$host:8001/api/v2/").build()).execute().use { r ->
            val j = JSONObject(r.body?.string() ?: "")
            val d = j.optJSONObject("device") ?: JSONObject()
            val type = d.optString("type") + j.optString("type")
            if (!type.contains("Samsung", true) && !j.optString("name").contains("Samsung", true) && d.optString("modelName").isEmpty()) null
            else Tv(host, d.optString("name").ifEmpty { j.optString("name") }.ifEmpty { "Samsung TV" }.replace("[TV] ", ""), d.optString("wifiMac"))
        }
    } catch (_: Exception) { null }

    fun powerState(host: String): String? = try {
        val c = OkHttpClient.Builder().connectTimeout(1200, TimeUnit.MILLISECONDS).readTimeout(2000, TimeUnit.MILLISECONDS).build()
        c.newCall(Request.Builder().url("http://$host:8001/api/v2/").build()).execute().use { r -> JSONObject(r.body?.string() ?: "").optJSONObject("device")?.optString("PowerState")?.ifEmpty { "on" } ?: "on" }
    } catch (_: Exception) { null }

    /** Busca TVs Samsung en el mismo Wi-Fi */
    fun scan(onFound: (Tv) -> Unit) {
        val ip = WebServer.ip() ?: return
        val base = ip.substringBeforeLast('.')
        val pool = Executors.newFixedThreadPool(48)
        for (i in 1..254) {
            val h = "$base.$i"; if (h == ip) continue
            pool.execute {
                try { Socket().use { s -> s.connect(InetSocketAddress(h, 8001), 450) }; info(h)?.let(onFound) } catch (_: Exception) {}
            }
        }
        pool.shutdown(); pool.awaitTermination(25, TimeUnit.SECONDS)
    }

    fun link(t: Tv) {
        disconnect()
        Prefs.sp.edit().putString("sam_host", t.host).putString("sam_name", t.name).putString("sam_mac", t.mac).remove("sam_token").apply()
        connect()
    }

    fun unlink() { disconnect(); Prefs.sp.edit().remove("sam_host").remove("sam_name").remove("sam_mac").remove("sam_token").apply(); changed() }

    @Synchronized fun connect(secure: Boolean = true) {
        val t = tv ?: return
        if (state == 1 || state == 3 || state == 2) return
        state = 1; changed()
        val name = Base64.encodeToString("Best Files".toByteArray(), Base64.NO_WRAP)
        val token = Prefs.sp.getString("sam_token", null)
        val url = if (secure) "wss://${t.host}:8002/api/v2/channels/samsung.remote.control?name=$name" + (token?.let { "&token=$it" } ?: "")
            else "ws://${t.host}:8001/api/v2/channels/samsung.remote.control?name=$name"
        ws = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { if (state == 1) { state = 2; changed() } }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val j = try { JSONObject(text) } catch (_: Exception) { return }
                when (j.optString("event")) {
                    "ms.channel.connect" -> {
                        j.optJSONObject("data")?.optString("token")?.takeIf { it.isNotEmpty() }?.let { Prefs.sp.edit().putString("sam_token", it).apply() }
                        state = 3; changed()
                        synchronized(pending) { pending.forEach { webSocket.send(it) }; pending.clear() }
                        loadApps()
                    }
                    "ms.channel.unauthorized" -> { Prefs.sp.edit().remove("sam_token").apply(); state = 0; changed(); webSocket.close(1000, null) }
                    "ed.installedApp.get" -> {
                        val arr = j.optJSONObject("data")?.optJSONArray("data") ?: return
                        apps = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { App(it.optString("appId"), it.optString("name")) } }
                            .filter { it.id.isNotEmpty() && it.name.isNotEmpty() }.sortedBy { it.name.lowercase() }
                        changed()
                    }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val wasConnecting = state == 1
                state = 0; ws = null; changed()
                // TVs más viejas (2016-2017) no tienen la conexión segura
                if (secure && wasConnecting) Ops.main.postDelayed({ connect(false) }, 300)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { state = 0; ws = null; changed() }
        })
    }

    fun disconnect() { try { ws?.close(1000, null) } catch (_: Exception) {}; ws = null; state = 0 }

    private fun send(json: String) {
        if (state == 3 && ws?.send(json) == true) return
        synchronized(pending) { if (pending.size < 20) pending.add(json) }
        connect()
    }

    fun key(k: String, cmd: String = "Click") = send(JSONObject().put("method", "ms.remote.control").put("params",
        JSONObject().put("Cmd", cmd).put("DataOfCmd", k).put("Option", "false").put("TypeOfRemote", "SendRemoteKey")).toString())

    fun text(t: String) = send(JSONObject().put("method", "ms.remote.control").put("params",
        JSONObject().put("Cmd", Base64.encodeToString(t.toByteArray(), Base64.NO_WRAP)).put("DataOfCmd", "base64").put("TypeOfRemote", "SendInputString")).toString())

    private fun loadApps() = ws?.send(JSONObject().put("method", "ms.channel.emit").put("params",
        JSONObject().put("event", "ed.installedApp.get").put("to", "host")).toString())

    fun openApp(id: String) = send(JSONObject().put("method", "ms.channel.emit").put("params",
        JSONObject().put("event", "ed.apps.launch").put("to", "host").put("data", JSONObject().put("appId", id).put("action_type", "DEEP_LINK"))).toString())

    /** Prender o apagar. Si está apagada la despierta por Wi-Fi (Wake-on-LAN). */
    fun power(done: (Boolean) -> Unit) = ex.execute {
        val t = tv ?: return@execute
        val st = powerState(t.host)
        if (st == "on") { key("KEY_POWER"); Ops.main.post { done(false) } }
        else {
            wake(t)
            Ops.main.post { done(true) }
            // cuando prenda, se reconecta sola
            for (i in 0 until 15) { Thread.sleep(1000); if (powerState(t.host) == "on") { connect(); break } }
        }
    }

    private fun wake(t: Tv) {
        val mac = t.mac.split(':', '-').mapNotNull { it.toIntOrNull(16)?.toByte() }
        if (mac.size != 6) { key("KEY_POWER"); return }
        val pkt = ByteArray(102); for (i in 0 until 6) pkt[i] = 0xFF.toByte()
        for (r in 1..16) for (i in 0 until 6) pkt[r * 6 + i] = mac[i]
        try {
            DatagramSocket().use { s ->
                s.broadcast = true
                val targets = listOf("255.255.255.255", t.host.substringBeforeLast('.') + ".255", t.host)
                repeat(3) { for (h in targets) for (port in listOf(9, 7)) try { s.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName(h), port)) } catch (_: Exception) {} }
            }
        } catch (_: Exception) {}
    }
}

// =================== PANTALLA DEL CONTROL SAMSUNG ===================
class SamsungScreen(a: MainActivity) : Screen(a), VolumeKeys {
    private val night = Night.enter(a)
    override val view = FrameLayout(a)
    private val status = a.label("", 13f, Pal.sub, lines = 2)
    private val appsRow = a.hbox()
    private val listener = { refresh() }

    init {
        view.setBackgroundColor(Pal.bg)
        a.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox()
        tc.addView(a.label(Samsung.tv?.name ?: "Samsung TV", 20f, Pal.text, true, 1), lp(MATCH, WRAP))
        tc.addView(status, lp(MATCH, WRAP).m(t = 2.dp))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("clock") { a.push(TimersScreen(a)) })
        bar.addView(a.iconBtn("mic", Pal.accent) { Voice.listen(a) { view } })
        bar.addView(a.iconBtn("more") { v -> PopMenu.show(v, listOf(
            PopMenu.Item("refresh", L.t("Volver a conectar", "Reconnect")) { Samsung.disconnect(); Samsung.connect() },
            PopMenu.Item("trash", L.t("Quitar esta TV", "Remove this TV")) { Samsung.unlink(); a.pop() },
        )) })
        bar.addView(FrameLayout(a).apply {
            addView(ImageView(a).apply { setImageDrawable(Ic("power", Pal.danger, 2.2f)) }, FrameLayout.LayoutParams(26.dp, 26.dp, Gravity.CENTER))
            background = ripple(null, 24f)
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); Samsung.power { waking -> Snack.show(view, if (waking) L.t("Prendiendo la TV...", "Turning the TV on...") else L.t("Apagando la TV", "Turning the TV off")) } }
        }, lp(52.dp, 52.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { setPadding(16.dp, 4.dp, 16.dp, 40.dp); gravity = Gravity.CENTER_HORIZONTAL }
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        // cambiar de control
        Remotes.bar(a, Remotes.SAM) { view }?.let { col.addView(it, lp(MATCH, WRAP).m(t = 2.dp, b = 12.dp)) }
        // escenas
        col.addView(Scenes.row(a, { view }), lp(MATCH, WRAP).m(b = 12.dp))
        // apps de la TV
        col.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(appsRow) }, lp(MATCH, WRAP).m(b = 14.dp))

        // fila de arriba
        val r1 = a.hbox().apply { gravity = Gravity.CENTER }
        for ((ic, k, t) in listOf(Triple("back", "KEY_RETURN", L.t("Atrás", "Back")), Triple("home", "KEY_HOME", L.t("Inicio", "Home")), Triple("list", "KEY_MENU", L.t("Menú", "Menu")), Triple("hdmi", "KEY_SOURCE", L.t("Fuente", "Source"))))
            r1.addView(btn(ic, k, 60, label = t), lp(WRAP, WRAP).m(l = 8.dp, r = 8.dp))
        col.addView(r1, lp(MATCH, WRAP))

        // cruceta
        val pad = FrameLayout(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Pal.card) }; elevation = 6f.dp }
        fun arrow(k: String, g: Int, rot: Float) = FrameLayout(a).apply {
            background = ripple(null, 40f)
            addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.text, 2.4f)); rotation = rot }, FrameLayout.LayoutParams(30.dp, 30.dp, Gravity.CENTER))
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Samsung.key(k) }
            setOnLongClickListener { x -> val r = object : Runnable { override fun run() { if (x.isPressed) { Samsung.key(k); x.postDelayed(this, 150) } } }; r.run(); true }
            press(0.9f); layoutParams = FrameLayout.LayoutParams(78.dp, 78.dp, g)
        }
        pad.addView(arrow("KEY_UP", Gravity.TOP or Gravity.CENTER_HORIZONTAL, -90f))
        pad.addView(arrow("KEY_DOWN", Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 90f))
        pad.addView(arrow("KEY_LEFT", Gravity.START or Gravity.CENTER_VERTICAL, 180f))
        pad.addView(arrow("KEY_RIGHT", Gravity.END or Gravity.CENTER_VERTICAL, 0f))
        pad.addView(a.label("OK", 20f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = ripple(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Pal.accent) }, 50f); elevation = 4f.dp
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Samsung.key("KEY_ENTER") }; press(0.9f)
        }, FrameLayout.LayoutParams(96.dp, 96.dp, Gravity.CENTER))
        col.addView(pad, lp(270.dp, 270.dp).m(t = 22.dp))

        // volumen (barra de sonido) y canales
        col.addView(a.label(if (Soundbar.linked) L.t("Volumen de la barra de sonido", "Soundbar volume") else L.t("Volumen de la TV", "TV volume"), 13f, Pal.sub, true).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 26.dp))
        val r2 = a.hbox().apply { gravity = Gravity.CENTER }
        for ((ic, k) in listOf("voldown" to "KEY_VOLDOWN", "mute" to "KEY_MUTE", "volup" to "KEY_VOLUP")) r2.addView(btn(ic, k, 58, repeat = k != "KEY_MUTE"), lp(WRAP, WRAP).m(l = 12.dp, r = 12.dp))
        col.addView(r2, lp(MATCH, WRAP).m(t = 10.dp))
        val r3 = a.hbox().apply { gravity = Gravity.CENTER }
        for ((ic, k, t) in listOf(Triple("prev", "KEY_REWIND", null), Triple("play", "KEY_PLAY", null), Triple("pause", "KEY_PAUSE", null), Triple("next", "KEY_FF", null)))
            r3.addView(btn(ic, k, 54, label = t), lp(WRAP, WRAP).m(l = 8.dp, r = 8.dp))
        col.addView(r3, lp(MATCH, WRAP).m(t = 16.dp))
        val r4 = a.hbox().apply { gravity = Gravity.CENTER }
        for ((ic, k, t) in listOf(Triple("chev", "KEY_CHUP", L.t("Canal +", "Ch +")), Triple("chev", "KEY_CHDOWN", L.t("Canal -", "Ch -")), Triple("info", "KEY_INFO", "Info"), Triple("close", "KEY_EXIT", L.t("Salir", "Exit"))))
            r4.addView(btn(ic, k, 54, label = t, rot = if (k == "KEY_CHUP") -90f else if (k == "KEY_CHDOWN") 90f else 0f), lp(WRAP, WRAP).m(l = 8.dp, r = 8.dp))
        col.addView(r4, lp(MATCH, WRAP).m(t = 14.dp))

        // escribir
        val kb = a.hbox().apply { background = round(Pal.card, 18f); setPadding(14.dp, 0, 6.dp, 0) }
        val et = a.inputField("", L.t("Escribe y toca enviar (cuando la TV muestre su teclado)", "Type and tap send (when the TV shows its keyboard)")).apply { background = null; setPadding(4.dp, 15.dp, 8.dp, 15.dp); typeface = android.graphics.Typeface.DEFAULT }
        kb.addView(et, lp(0, WRAP, 1f))
        kb.addView(a.iconBtn("check", Pal.accent) { val t = et.text.toString(); if (t.isNotEmpty()) { Samsung.text(t); et.setText("") } })
        col.addView(kb, lp(MATCH, WRAP).m(t = 26.dp))

        for (i in 0 until col.childCount) col.getChildAt(i).popIn(50L * i, 18f)
        Samsung.listeners.add(listener)
        refresh()
        Samsung.connect()
    }

    private fun btn(icon: String, k: String, size: Int, repeat: Boolean = false, label: String? = null, rot: Float = 0f): View {
        val box = a.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val v = FrameLayout(a).apply { background = ripple(round(Pal.card, size / 2f), size / 2f); elevation = 2f.dp }
        v.addView(ImageView(a).apply { setImageDrawable(Ic(icon, Pal.text, 2f)); rotation = rot }, FrameLayout.LayoutParams((size * 0.42f).toInt().dp, (size * 0.42f).toInt().dp, Gravity.CENTER))
        v.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); send(k) }
        if (repeat) v.setOnLongClickListener { x -> val r = object : Runnable { override fun run() { if (x.isPressed) { send(k); x.postDelayed(this, 180) } } }; r.run(); true }
        v.press(0.9f)
        box.addView(v, lp(size.dp, size.dp))
        if (label != null) box.addView(a.label(label, 11.5f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).m(t = 5.dp))
        return box
    }

    /** El volumen va a la barra si está agregada; lo demás a la TV */
    private fun send(k: String) {
        if (Soundbar.linked) when (k) { "KEY_VOLUP" -> { Soundbar.volUp(); return }; "KEY_VOLDOWN" -> { Soundbar.volDown(); return }; "KEY_MUTE" -> { Soundbar.mute(); return } }
        Samsung.key(k)
    }

    private fun refresh() {
        status.text = when (Samsung.state) {
            3 -> L.t("Conectada", "Connected")
            2 -> L.t("Acepta en la TV con su control: Permitir", "Accept on the TV with its remote: Allow")
            1 -> L.t("Conectando...", "Connecting...")
            else -> L.t("Sin conexión. ¿La TV está prendida?", "Not connected. Is the TV on?")
        }
        status.setTextColor(if (Samsung.state == 3) 0xFF22B07D.toInt() else if (Samsung.state == 2) 0xFFF97316.toInt() else Pal.sub)
        if (appsRow.childCount != Samsung.apps.size) {
            appsRow.removeAllViews()
            for (ap in Samsung.apps) appsRow.addView(a.label(ap.name, 13.5f, Pal.text, true, 1).apply {
                gravity = Gravity.CENTER; setPadding(16.dp, 10.dp, 16.dp, 10.dp); background = ripple(round(Pal.card, 16f), 16f)
                setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Samsung.openApp(ap.id) }; press(0.94f)
            }, lp(WRAP, WRAP).m(r = 8.dp))
        }
    }

    override fun back(): Boolean { Samsung.listeners.remove(listener); a.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); return false }
    override fun closed() { Samsung.listeners.remove(listener); Night.exit(a, night) }

    companion object {
        /** Busca la TV Samsung y la guarda */
        fun find(a: MainActivity, onLinked: () -> Unit) {
            val list = a.vbox()
            val msg = a.label(L.t("Buscando en tu Wi-Fi... (la TV debe estar prendida)", "Searching your Wi-Fi... (the TV must be on)"), 14f, Pal.sub)
            val d = Dlg(a).title(L.t("Buscar TV Samsung", "Find Samsung TV"))
            d.add(msg); d.add(list)
            val found = HashSet<String>()
            var dlg: Dlg? = null
            fun pick(t: Samsung.Tv) { dlg?.dismiss(); Samsung.link(t); onLinked(); a.push(SamsungScreen(a)) }
            d.btn(L.t("Escribir la IP", "Type the IP"), Pal.sub) {
                a.askName(L.t("IP de la TV Samsung", "Samsung TV IP"), (WebServer.ip() ?: "192.168.1.1").substringBeforeLast('.') + ".", L.t("Conectar", "Connect"), false) { ip ->
                    Ops.io.execute { val t = Samsung.info(ip.trim()); Ops.main.post { if (t == null) a.toast(L.t("No respondió una TV Samsung en esa IP", "No Samsung TV answered at that IP")) else pick(t) } }
                }
            }
            d.btn(L.t("Cerrar", "Close"), Pal.sub)
            dlg = d.show()
            Ops.io.execute {
                Samsung.scan { t -> Ops.main.post {
                    if (!found.add(t.host)) return@post
                    list.addView(a.hbox().apply {
                        background = ripple(round(Pal.bg, 14f), 14f); setPadding(14.dp, 12.dp, 14.dp, 12.dp)
                        addView(ImageView(a).apply { setImageDrawable(Ic("tv", Pal.accent)) }, lp(26.dp, 26.dp).m(r = 12.dp))
                        val c = a.vbox(); c.addView(a.label(t.name, 15f, Pal.text, true, 1)); c.addView(a.label(t.host, 12.5f, Pal.sub)); addView(c, lp(0, WRAP, 1f))
                        setOnClickListener { pick(t) }
                    }, lp(MATCH, WRAP).m(t = 8.dp))
                } }
                Ops.main.post { msg.text = if (found.isEmpty()) L.t("No encontré ninguna. Revisa que la TV esté prendida y en el mismo Wi-Fi, o escribe su IP.", "None found. Check the TV is on and on the same Wi-Fi, or type its IP.") else L.t("Toca tu TV:", "Tap your TV:") }
            }
        }
    }
}
