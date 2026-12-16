package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File

fun qrBitmap(text: String, size: Int = 600): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { if (m.get(it % size, it / size)) Color.BLACK else Color.WHITE }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

/** Pasar archivos a otro teléfono (o recibirlos) por Wi-Fi con un código QR. El otro teléfono no necesita la app.
 *  Sin Wi-Fi: este teléfono crea su propia red (sin internet y sin gastar datos) y el otro se conecta escaneando un código. */
class ShareScreen(a: MainActivity, private val files: List<File>?) : Screen(a) {
    override val view = FrameLayout(a)
    private var server: WebServer? = null
    private val sending = files != null
    private val recvDir = File(Storage.root, "Download/Best Files Recibidos")
    private val got = a.vbox()
    private val col = a.vbox().apply { setPadding(18.dp, 4.dp, 18.dp, 40.dp); gravity = Gravity.CENTER_HORIZONTAL }
    private var hotspot: android.net.wifi.WifiManager.LocalOnlyHotspotReservation? = null

    init {
        view.setBackgroundColor(Pal.bg)
        a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(if (sending) L.t("Enviar a otro teléfono", "Send to another phone") else L.t("Recibir de otro teléfono", "Receive from another phone"), 20f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        val ip = WebServer.ip()
        if (ip == null) {
            col.addView(a.label(L.t("No estás conectado a un Wi-Fi. No pasa nada: este teléfono puede crear su propia red para pasar los archivos. No usa internet ni gasta datos.",
                "You're not on Wi-Fi. No problem: this phone can create its own network to pass the files. It doesn't use internet or data."), 15.5f, Pal.text).apply {
                background = round(Pal.card, 20f); setPadding(20.dp, 20.dp, 20.dp, 24.dp); setLineSpacing(0f, 1.25f)
            }, lp(MATCH, WRAP).m(t = 20.dp))
            col.addView(offlineButton(true), lp(MATCH, WRAP).m(t = 14.dp))
        } else {
            showQr(ip, null)
            col.addView(a.label(L.t("¿El otro teléfono no está en tu Wi-Fi?", "Is the other phone not on your Wi-Fi?"), 13.5f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 22.dp))
            col.addView(offlineButton(false), lp(MATCH, WRAP).m(t = 6.dp))
        }
    }

    private fun offlineButton(main: Boolean) = a.hbox().apply {
        gravity = Gravity.CENTER; setPadding(16.dp, 14.dp, 16.dp, 14.dp)
        background = ripple(round(if (main) Pal.accent else Pal.card, 20f), 20f)
        addView(ImageView(a).apply { setImageDrawable(Ic("wifi", if (main) Color.WHITE else Pal.accent)) }, lp(20.dp, 20.dp).m(r = 8.dp))
        addView(a.label(L.t("Crear una red sin internet", "Create a network without internet"), 15.5f, if (main) Color.WHITE else Pal.accent, true))
        setOnClickListener { startOffline() }; press()
    }

    // ---------- red propia (sin internet) ----------
    private fun startOffline() {
        val need = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.NEARBY_WIFI_DEVICES else android.Manifest.permission.ACCESS_FINE_LOCATION
        if (a.checkSelfPermission(need) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Dlg(a).title(L.t("Permiso para crear la red", "Permission to create the network"))
                .message(L.t("Android pide un permiso para que la app pueda crear la red Wi-Fi. No se usa para saber dónde estás.", "Android asks for a permission so the app can create the Wi-Fi network. It isn't used to know where you are."))
                .btn(L.t("Cancelar", "Cancel"), Pal.sub).btn(L.t("Seguir", "Continue")) { a.requestPermissions(arrayOf(need), 93); waitPermission(need, 0) }.show()
            return
        }
        val wm = a.applicationContext.getSystemService(android.content.Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        val prog = ProgressDlg(a, L.t("Creando la red...", "Creating the network...")) {}.also { it.show() }
        try {
            @Suppress("MissingPermission")
            wm.startLocalOnlyHotspot(object : android.net.wifi.WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(r: android.net.wifi.WifiManager.LocalOnlyHotspotReservation) {
                    hotspot = r
                    val (ssid, pass) = netInfo(r)
                    // la dirección de la red nueva tarda un momento en aparecer
                    Ops.io.execute {
                        var ip: String? = null
                        repeat(20) { if (ip == null) { ip = hotspotIp(); if (ip == null) Thread.sleep(300) } }
                        Ops.main.post {
                            prog.dismiss()
                            if (ip == null) { a.toast(L.t("No se pudo preparar la red", "Couldn't prepare the network")); r.close(); hotspot = null; return@post }
                            server?.stop(); server = null; col.removeAllViews(); got.removeAllViews()
                            showQr(ip!!, ssid to pass)
                        }
                    }
                }
                override fun onFailed(reason: Int) {
                    prog.dismiss()
                    Dlg(a).title(L.t("No se pudo crear la red", "Couldn't create the network"))
                        .message(when (reason) {
                            ERROR_INCOMPATIBLE_MODE -> L.t("Apaga el \"Punto de acceso\" (hotspot) del teléfono e intenta otra vez.", "Turn off the phone's hotspot and try again.")
                            ERROR_TETHERING_DISALLOWED -> L.t("Tu teléfono no permite crear redes ahora mismo.", "Your phone doesn't allow creating networks right now.")
                            else -> L.t("Revisa que el Wi-Fi y la ubicación estén encendidos e intenta otra vez. Si no funciona, activa el \"Punto de acceso\" (hotspot) a mano y conecta el otro teléfono a esa red.", "Make sure Wi-Fi and location are on and try again. If it still fails, turn on the hotspot manually and connect the other phone to it.")
                        }).btn("OK").show()
                }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (e: Exception) {
            prog.dismiss()
            a.toast(L.t("Enciende el Wi-Fi y la ubicación e intenta otra vez", "Turn on Wi-Fi and location and try again"))
        }
    }

    private fun waitPermission(p: String, tries: Int) {
        if (tries > 60) return
        view.postDelayed({ if (a.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED) startOffline() else waitPermission(p, tries + 1) }, 500)
    }

    /** Nombre y contraseña de la red que se creó */
    private fun netInfo(r: android.net.wifi.WifiManager.LocalOnlyHotspotReservation): Pair<String, String> = try {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val c = r.softApConfiguration
            val ssid = if (android.os.Build.VERSION.SDK_INT >= 33) c.wifiSsid?.toString()?.trim('"') ?: "" else @Suppress("DEPRECATION") (c.ssid ?: "")
            ssid to (c.passphrase ?: "")
        } else @Suppress("DEPRECATION") (r.wifiConfiguration?.SSID ?: "") to (r.wifiConfiguration?.preSharedKey ?: "")
    } catch (_: Exception) { "" to "" }

    /** Dirección del teléfono dentro de la red que creó */
    private fun hotspotIp(): String? = try {
        java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && (it.name.startsWith("ap") || it.name.startsWith("swlan") || it.name.startsWith("softap") || it.name.startsWith("wlan1") || it.name.startsWith("wigig")) }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (_: Exception) { null }

    /** Código QR para unirse a una red Wi-Fi (la cámara de cualquier teléfono lo entiende) */
    private fun wifiQr(ssid: String, pass: String): String {
        fun esc(x: String) = x.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
        return "WIFI:T:WPA;S:${esc(ssid)};P:${esc(pass)};;"
    }

    private fun qrCard(text: String, caption: String, sub: String?): View {
        val card = a.vbox().apply { background = round(Color.WHITE, 26f); setPadding(22.dp, 18.dp, 22.dp, 18.dp); gravity = Gravity.CENTER_HORIZONTAL; elevation = 6f.dp }
        card.addView(a.label(caption, 15f, 0xFF111111.toInt(), true).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(b = 10.dp))
        val qr = ImageView(a).apply { setImageBitmap(qrBitmap(text)) }
        card.addView(qr, lp(220.dp, 220.dp))
        if (sub != null) card.addView(a.label(sub, 12.5f, 0xFF6B7280.toInt()).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }, lp(MATCH, WRAP).m(t = 10.dp))
        qr.scaleX = 0.6f; qr.scaleY = 0.6f; qr.alpha = 0f
        qr.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(500).setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
        return card
    }

    /** Muestra el (o los) código QR y los pasos. net = red propia (nombre, contraseña) o null si es el Wi-Fi de siempre */
    private fun showQr(ip: String, net: Pair<String, String>?) {
        val s = WebServer(a)
        if (sending) s.shareFiles = files else { recvDir.mkdirs(); s.receiveDir = recvDir; s.onReceived = { f -> Ops.main.post { addGot(f) } } }
        if (!s.start()) { a.toast(L.t("No se pudo empezar", "Couldn't start")); return }
        server = s
        val url = "http://$ip:${s.port}/?k=${s.token}"
        if (net != null) {
            col.addView(a.label(L.t("Red sin internet lista", "Network without internet ready"), 17f, Pal.text, true).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 6.dp, b = 10.dp))
            col.addView(qrCard(wifiQr(net.first, net.second), L.t("Paso 1: conectarse a la red", "Step 1: join the network"), L.t("Red: ", "Network: ") + net.first + "\n" + L.t("Contraseña: ", "Password: ") + net.second), lp(MATCH, WRAP))
            col.addView(qrCard(url, L.t("Paso 2: abrir la página", "Step 2: open the page"), url), lp(MATCH, WRAP).m(t = 14.dp))
        } else col.addView(qrCard(url, if (sending) L.t("Escanea para descargar", "Scan to download") else L.t("Escanea para enviar", "Scan to send"), url), lp(MATCH, WRAP).m(t = 10.dp))
        val steps = if (net != null) listOf(
            L.t("En el otro teléfono abre la cámara y apunta al código del Paso 1. Toca \"Conectarse\". (Si no sale, busca la red en Ajustes > Wi-Fi y escribe la contraseña.)", "On the other phone open the camera, point at the Step 1 code and tap \"Connect\". (If not, find the network in Settings > Wi-Fi and type the password.)"),
            L.t("Si el teléfono avisa que la red no tiene internet, toca \"Mantener conexión\" o \"Sí\".", "If the phone says the network has no internet, tap \"Stay connected\" or \"Yes\"."),
            L.t("Luego apunta al código del Paso 2 y toca el enlace.", "Then point at the Step 2 code and tap the link."),
            if (sending) L.t("Se abre una página: toca Descargar. El otro teléfono no necesita Best Files.", "A page opens: tap Download. The other phone doesn't need Best Files.")
            else L.t("Se abre una página: elige los archivos y toca Enviar. Llegan a Descargas > Best Files Recibidos.", "A page opens: pick the files and tap Send. They arrive in Downloads > Best Files Recibidos."),
            L.t("Deja esta pantalla abierta hasta que termine. Al salir, la red se apaga sola.", "Keep this screen open until it finishes. When you leave, the network turns off by itself."),
        ) else listOf(
            L.t("Los dos teléfonos en el mismo Wi-Fi.", "Both phones on the same Wi-Fi."),
            L.t("En el otro teléfono abre la cámara y apunta a este código. Toca el enlace que aparece.", "On the other phone open the camera and point it at this code. Tap the link that appears."),
            if (sending) L.t("Se abre una página: toca Descargar. El otro teléfono no necesita Best Files.", "A page opens: tap Download. The other phone doesn't need Best Files.")
            else L.t("Se abre una página: elige los archivos y toca Enviar. Llegan a Descargas > Best Files Recibidos.", "A page opens: pick the files and tap Send. They arrive in Downloads > Best Files Recibidos."),
            L.t("Deja esta pantalla abierta hasta que termine.", "Keep this screen open until it finishes."),
        )
        steps.forEachIndexed { i, st ->
            val r = a.hbox().apply { gravity = Gravity.TOP }
            r.addView(a.label("${i + 1}", 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = round(Pal.accent, 12f) }, lp(24.dp, 24.dp).m(r = 12.dp))
            r.addView(a.label(st, 14.5f, Pal.text).apply { setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }, lp(0, WRAP, 1f))
            col.addView(r, lp(MATCH, WRAP).m(t = if (i == 0) 22.dp else 10.dp))
        }
        col.addView(a.label(if (sending) L.t("Enviando", "Sending") + ": " + fmtItems(files!!.size).lowercase() + "  ·  " + fmtSize(files.sumOf { Ops.sizeOf(it) }) else L.t("Recibidos", "Received"), 16f, Pal.text, true), lp(MATCH, WRAP).m(t = 24.dp, b = 8.dp))
        got.background = round(Pal.card, 20f); got.setPadding(4.dp, 4.dp, 4.dp, 4.dp)
        (got.parent as? android.view.ViewGroup)?.removeView(got)
        col.addView(got, lp(MATCH, WRAP))
        if (sending) files!!.forEach { addGot(it, false) }
        else got.addView(a.label(L.t("Esperando archivos...", "Waiting for files..."), 14f, Pal.sub).apply { setPadding(14.dp, 14.dp, 14.dp, 14.dp); tag = "wait" })
    }

    private fun addGot(f: File, anim: Boolean = true) {
        got.findViewWithTag<View>("wait")?.let { got.removeView(it) }
        val k = kindOf(f.name, f.isDirectory)
        val r = a.hbox().apply { setPadding(12.dp, 10.dp, 12.dp, 10.dp); background = ripple(null, 14f) }
        val ic = FrameLayout(a).apply { background = round(k.color and 0x00FFFFFF or 0x24000000, 11f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic(if (k == Kind.FOLDER) "folderfill" else k.icon, k.color)) }, FrameLayout.LayoutParams(18.dp, 18.dp, Gravity.CENTER))
        r.addView(ic, lp(34.dp, 34.dp).m(r = 12.dp))
        r.addView(a.label(f.name, 14.5f, Pal.text, lines = 1), lp(0, WRAP, 1f))
        if (!sending) {
            r.addView(ImageView(a).apply { setImageDrawable(Ic("check", Pal.ok, 2.4f)) }, lp(20.dp, 20.dp))
            r.setOnClickListener { if (f.exists()) when (k) { Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.TEXT -> ViewerActivity.open(a, f); else -> Open.with(a, f) } }
            Ops.scan(a, listOf(f))
        }
        got.addView(r, if (sending) got.childCount else 0)
        if (anim) r.popIn(0, 10f)
    }

    override fun back(): Boolean {
        server?.stop(); server = null
        try { hotspot?.close() } catch (_: Exception) {}
        hotspot = null
        a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        return false
    }
    override fun closed() { back() }
}
