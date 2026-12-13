package com.luisell.bestfiles

import android.app.Activity
import android.content.Context
import android.net.wifi.WifiManager
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Ver fotos, videos y música en la TV (Smart TV con DLNA / UPnP en el mismo Wi-Fi) */
object Cast {
    class Tv(val name: String, val control: String)

    private val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
    var server: WebServer? = null
    var current: Tv? = null
    internal var testIp: String? = null

    /** Busca televisores en el Wi-Fi (tarda unos 3 segundos) */
    fun discover(ctx: Context): List<Tv> {
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("bestfiles-tv").apply { setReferenceCounted(false); acquire() }
        val locations = LinkedHashSet<String>()
        try {
            DatagramSocket().use { sock ->
                sock.soTimeout = 800
                val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\n" +
                    "ST: urn:schemas-upnp-org:service:AVTransport:1\r\n\r\n").toByteArray()
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) { sock.send(DatagramPacket(msg, msg.size, group, 1900)) }
                val end = System.currentTimeMillis() + 3200
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < end) {
                    try {
                        val p = DatagramPacket(buf, buf.size); sock.receive(p)
                        val txt = String(p.data, 0, p.length)
                        txt.lines().firstOrNull { it.lowercase().startsWith("location:") }?.let { locations.add(it.substringAfter(':').trim()) }
                    } catch (_: java.net.SocketTimeoutException) {}
                }
            }
        } catch (_: Exception) {} finally { lock.release() }
        return locations.mapNotNull { describe(it) }.distinctBy { it.control }
    }

    private fun describe(location: String): Tv? = try {
        val xml = http.newCall(Request.Builder().url(location).build()).execute().use { it.body?.string() ?: "" }
        val p = XmlPullParserFactory.newInstance().newPullParser(); p.setInput(xml.reader())
        var name = ""; var tag = ""; var base = ""; var type = ""; var control: String? = null
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> { tag = p.name; if (tag == "service") type = "" }
                XmlPullParser.TEXT -> when (tag) {
                    "friendlyName" -> if (name.isEmpty()) name = p.text.trim()
                    "URLBase" -> base = p.text.trim()
                    "serviceType" -> type = p.text.trim()
                    "controlURL" -> if (type.contains("AVTransport") && control == null) control = p.text.trim()
                }
                XmlPullParser.END_TAG -> tag = ""
            }
        }
        control?.let { Tv(name.ifEmpty { "TV" }, URI(base.ifEmpty { location }).resolve(it).toString()) }
    } catch (_: Exception) { null }

    private fun soap(tv: Tv, action: String, args: String) {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$action xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\"><InstanceID>0</InstanceID>$args</u:$action></s:Body></s:Envelope>"
        val r = Request.Builder().url(tv.control)
            .header("SOAPACTION", "\"urn:schemas-upnp-org:service:AVTransport:1#$action\"")
            .post(body.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType())).build()
        http.newCall(r).execute().use { if (!it.isSuccessful) throw java.io.IOException("TV: HTTP ${it.code}") }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** Envía un archivo a la TV */
    fun play(ctx: Context, tv: Tv, f: File) {
        val ip = testIp ?: WebServer.ip() ?: throw java.io.IOException(L.t("Conéctate al Wi-Fi", "Connect to Wi-Fi"))
        val s = server ?: WebServer(ctx).also { if (!it.start()) throw java.io.IOException("server"); server = it }
        val url = "http://$ip:${s.port}/c/${s.token}" + f.absolutePath.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val mime = mimeOf(f.name).let { if (it == "*/*") "application/octet-stream" else it }
        val cls = when (kindOf(f.name, false)) { Kind.IMAGE -> "object.item.imageItem.photo"; Kind.AUDIO -> "object.item.audioItem.musicTrack"; else -> "object.item.videoItem" }
        val didl = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"1\" parentID=\"0\" restricted=\"1\"><dc:title>${esc(f.name)}</dc:title><upnp:class>$cls</upnp:class>" +
            "<res protocolInfo=\"http-get:*:$mime:*\" size=\"${f.length()}\">${esc(url)}</res></item></DIDL-Lite>"
        try { soap(tv, "Stop", "") } catch (_: Exception) {}
        soap(tv, "SetAVTransportURI", "<CurrentURI>${esc(url)}</CurrentURI><CurrentURIMetaData>${esc(didl)}</CurrentURIMetaData>")
        soap(tv, "Play", "<Speed>1</Speed>")
        current = tv
    }

    fun pause() { current?.let { soap(it, "Pause", "") } }
    fun resume() { current?.let { soap(it, "Play", "<Speed>1</Speed>") } }
    fun stop() {
        try { current?.let { soap(it, "Stop", "") } } catch (_: Exception) {}
        current = null
        server?.stop(); server = null
    }

    /** Ventana: buscar TV y enviar el archivo */
    fun show(a: Activity, f: File) {
        val k = kindOf(f.name, false)
        if (k != Kind.IMAGE && k != Kind.VIDEO && k != Kind.AUDIO) { a.toast(L.t("Solo fotos, videos y música", "Only photos, videos and music")); return }
        val list = a.vbox()
        val status = a.label(L.t("Buscando televisores en tu Wi-Fi...", "Looking for TVs on your Wi-Fi..."), 14.5f, Pal.sub)
        val spin = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
        val top = a.hbox(); top.addView(spin, lp(26.dp, 26.dp).m(r = 12.dp)); top.addView(status, lp(0, WRAP, 1f))
        val d = Dlg(a).title(L.t("Ver en la TV", "Show on TV")).add(top).add(list, lp(MATCH, WRAP).m(t = 8.dp))
        d.btn(L.t("Cerrar", "Close"), Pal.sub)
        d.show()
        Ops.io.execute {
            val tvs = discover(a)
            Ops.main.post {
                spin.visibility = View.GONE
                if (tvs.isEmpty()) {
                    status.text = L.t("No se encontró ninguna TV. Revisa que la TV esté encendida, en el mismo Wi-Fi y que tenga activado \"compartir pantalla\" o DLNA.",
                        "No TV found. Make sure the TV is on, on the same Wi-Fi and has DLNA or media sharing enabled.")
                    return@post
                }
                status.text = L.t("Elige tu TV:", "Choose your TV:")
                for (tv in tvs) {
                    val r = a.hbox().apply { setPadding(12.dp, 13.dp, 12.dp, 13.dp); background = ripple(null, 14f) }
                    r.addView(ImageView(a).apply { setImageDrawable(Ic("tv", Pal.accent)) }, lp(22.dp, 22.dp).m(r = 14.dp))
                    r.addView(a.label(tv.name, 15.5f, Pal.text), lp(0, WRAP, 1f))
                    r.setOnClickListener { d.dismiss(); send(a, tv, f) }
                    list.addView(r, lp(MATCH, WRAP))
                    r.popIn(0, 8f)
                }
            }
        }
    }

    private fun send(a: Activity, tv: Tv, f: File) {
        Ops.run(a, L.t("Enviando a la TV", "Sending to TV"), { play(a, tv, f) }) { err ->
            if (err != null) { a.toast(L.t("La TV no aceptó el archivo: ", "The TV didn't accept the file: ") + (err.message ?: "")); return@run }
            controls(a, tv, f)
        }
    }

    private fun controls(a: Activity, tv: Tv, f: File) {
        var paused = false
        val d = Dlg(a)
        d.title(L.t("En la TV", "On TV")).message("${tv.name}\n${f.name}")
        val row = a.hbox().apply { gravity = Gravity.CENTER }
        val pp = ImageView(a).apply {
            setImageDrawable(Ic("pause", android.graphics.Color.WHITE)); setPadding(18.dp, 18.dp, 18.dp, 18.dp)
            background = ripple(round(Pal.accent, 32f), 32f)
        }.press(0.88f)
        pp.setOnClickListener {
            Ops.io.execute { try { if (paused) resume() else pause() } catch (_: Exception) {} }
            paused = !paused; pp.setImageDrawable(Ic(if (paused) "play" else "pause", android.graphics.Color.WHITE))
        }
        row.addView(pp, lp(64.dp, 64.dp))
        d.add(row, lp(MATCH, WRAP).m(t = 10.dp, b = 4.dp))
        d.add(a.label(L.t("Deja Best Files abierto mientras ves en la TV.", "Keep Best Files open while watching on TV."), 12.5f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 8.dp))
        d.btn(L.t("Detener", "Stop"), Pal.danger) { Ops.io.execute { stop() } }
        d.btn(L.t("Ocultar", "Hide"))
        d.show()
    }
}

@Suppress("unused") private fun FrameLayout.n() {}
@Suppress("unused") private fun LinearLayout.n() {}
