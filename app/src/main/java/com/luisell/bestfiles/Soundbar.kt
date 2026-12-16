package com.luisell.bestfiles

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Barra de sonido Samsung por Wi-Fi (separada de la TV).
 *  - Modelos nuevos (2024 en adelante): puerto 1516 (hay que activar "Control por IP" en SmartThings)
 *  - Modelos con Wi-Fi anteriores: puerto 55001 / 56001
 */
object Soundbar {
    class Bar(val host: String, val name: String, val type: Int, val port: Int)   // type 1 = nueva, 2 = anterior

    val linked get() = Prefs.sp.getString("bar_host", null) != null
    val bar: Bar? get() = Prefs.sp.getString("bar_host", null)?.let { Bar(it, Prefs.sp.getString("bar_name", null) ?: "Soundbar", Prefs.sp.getInt("bar_type", 1), Prefs.sp.getInt("bar_port", 1516)) }

    // entradas que entiende la barra (modelos nuevos)
    val inputs = listOf("HDMI_IN1" to "HDMI 1", "HDMI_IN2" to "HDMI 2", "E_ARC" to "eARC", "ARC" to "ARC (TV)", "D_IN" to L.t("Óptica", "Optical"), "BT" to "Bluetooth", "WIFI_IDLE" to "Wi-Fi")
    val modes = listOf("STANDARD" to L.t("Normal", "Standard"), "SURROUND" to "Surround", "MOVIE" to L.t("Película", "Movie"), "MUSIC" to L.t("Música", "Music"), "GAME" to L.t("Juego", "Game"), "CLEARVOICE" to L.t("Voz clara", "Clear voice"), "ADAPTIVE" to L.t("Adaptable", "Adaptive"))

    private val ex = Executors.newSingleThreadExecutor()   // la barra no acepta dos órdenes a la vez
    private var token: String? = null

    private val client by lazy {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }
        OkHttpClient.Builder().sslSocketFactory(ssl.socketFactory, tm).hostnameVerifier { _, _ -> true }
            .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
    }

    // ---------- modelos nuevos: JSON-RPC ----------
    private fun rpcRaw(host: String, method: String, params: JSONObject?): JSONObject {
        val body = JSONObject().put("jsonrpc", "2.0").put("method", method).put("id", 1).apply { if (params != null) put("params", params) }
        client.newCall(Request.Builder().url("https://$host:1516/").post(body.toString().toRequestBody("application/json".toMediaType())).build()).execute().use { r ->
            val j = JSONObject(r.body?.string() ?: "{}")
            j.optJSONObject("error")?.let { throw RpcError(it.optInt("code"), it.optString("message")) }
            return j.optJSONObject("result") ?: throw RpcError(j.optInt("code"), j.toString().take(100))
        }
    }
    class RpcError(val code: Int, msg: String) : Exception(msg)

    private fun rpc(host: String, method: String, params: JSONObject = JSONObject()): JSONObject {
        for (attempt in 0..1) {
            if (token == null) token = rpcRaw(host, "createAccessToken", null).optString("AccessToken")
            try { return rpcRaw(host, method, JSONObject(params.toString()).put("AccessToken", token)) }
            catch (e: RpcError) { if (e.code == -32601 || attempt == 1) throw e; token = null; Thread.sleep(400) }
        }
        throw RpcError(0, "")
    }

    // ---------- modelos anteriores: UIC ----------
    private fun uic(host: String, port: Int, cmd: String): String {
        val url = "http://$host:$port/UIC?cmd=" + URLEncoder.encode(cmd, "UTF-8").replace("+", "%20")
        client.newCall(Request.Builder().url(url).build()).execute().use { return it.body?.string() ?: "" }
    }
    private fun tag(x: String, t: String) = Regex("<$t>(?:<!\\[CDATA\\[)?(.*?)(?:]]>)?</$t>", RegexOption.DOT_MATCHES_ALL).find(x)?.groupValues?.get(1)

    // ---------- buscar ----------
    private fun open(h: String, port: Int) = try { Socket().use { it.connect(InetSocketAddress(h, port), 450) }; true } catch (_: Exception) { false }

    /** ¿Hay una barra en esta IP? */
    fun probe(h: String): Bar? {
        if (open(h, 1516)) try { token = null; rpcRaw(h, "createAccessToken", null); return Bar(h, L.t("Barra de sonido Samsung", "Samsung soundbar"), 1, 1516) } catch (_: Exception) {}
        for (port in listOf(55001, 56001)) if (open(h, port)) try {
            val r = uic(h, port, "<name>GetSpkName</name>")
            if (r.contains("<UIC>") || r.contains("spkname")) return Bar(h, tag(r, "spkname")?.ifEmpty { null } ?: "Samsung Soundbar", 2, port)
        } catch (_: Exception) {}
        return null
    }

    fun scan(onFound: (Bar) -> Unit) {
        val ip = WebServer.ip() ?: return
        val base = ip.substringBeforeLast('.')
        val pool = Executors.newFixedThreadPool(48)
        val tvHost = Samsung.tv?.host
        for (i in 1..254) {
            val h = "$base.$i"; if (h == ip || h == tvHost) continue
            pool.execute { if (open(h, 1516) || open(h, 55001) || open(h, 56001)) probe(h)?.let(onFound) }
        }
        pool.shutdown(); pool.awaitTermination(30, TimeUnit.SECONDS)
    }

    fun link(b: Bar) { token = null; Prefs.sp.edit().putString("bar_host", b.host).putString("bar_name", b.name).putInt("bar_type", b.type).putInt("bar_port", b.port).apply() }
    fun unlink() { token = null; Prefs.sp.edit().remove("bar_host").remove("bar_name").remove("bar_type").remove("bar_port").apply() }

    // ---------- órdenes (en fila, en segundo plano) ----------
    private fun run(onErr: ((String) -> Unit)? = null, f: (Bar) -> Unit) = ex.execute {
        val b = bar ?: return@execute
        try { f(b) } catch (e: Exception) { onErr?.let { cb -> Ops.main.post { cb(e.message ?: "error") } } }
    }

    private fun oldVolume(b: Bar) = tag(uic(b.host, b.port, "<name>GetVolume</name>"), "volume")?.trim()?.toIntOrNull() ?: 10
    private fun oldSetVolume(b: Bar, v: Int) = uic(b.host, b.port, "<name>SetVolume</name><p type=\"dec\" name=\"volume\" val=\"${v.coerceIn(0, 100)}\"/>")

    fun volUp(err: ((String) -> Unit)? = null) = run(err) { b -> if (b.type == 1) rpc(b.host, "remoteKeyControl", JSONObject().put("remoteKey", "VOL_UP")) else oldSetVolume(b, oldVolume(b) + 1) }
    fun volDown(err: ((String) -> Unit)? = null) = run(err) { b -> if (b.type == 1) rpc(b.host, "remoteKeyControl", JSONObject().put("remoteKey", "VOL_DOWN")) else oldSetVolume(b, oldVolume(b) - 1) }
    fun mute(err: ((String) -> Unit)? = null) = run(err) { b ->
        if (b.type == 1) rpc(b.host, "remoteKeyControl", JSONObject().put("remoteKey", "MUTE"))
        else { val m = tag(uic(b.host, b.port, "<name>GetMute</name>"), "mute") == "on"; uic(b.host, b.port, "<name>SetMute</name><p type=\"str\" name=\"mute\" val=\"${if (m) "off" else "on"}\"/>") }
    }
    fun setVolume(v: Int, err: ((String) -> Unit)? = null) = run(err) { b ->
        if (b.type == 1) {
            try { rpc(b.host, "volumeControl", JSONObject().put("volume", v.coerceIn(0, 100))) }
            catch (e: RpcError) {
                if (e.code != -32601) throw e
                var cur = rpc(b.host, "getVolume").optInt("volume")
                var guard = 0
                while (cur != v && guard++ < 60) { rpc(b.host, "remoteKeyControl", JSONObject().put("remoteKey", if (cur < v) "VOL_UP" else "VOL_DOWN")); cur += if (cur < v) 1 else -1 }
            }
        } else oldSetVolume(b, v)
    }
    fun bass(up: Boolean, err: ((String) -> Unit)? = null) = run(err) { b ->
        if (b.type == 1) rpc(b.host, "remoteKeyControl", JSONObject().put("remoteKey", if (up) "WOOFER_PLUS" else "WOOFER_MINUS"))
        else { val r = uic(b.host, b.port, "<name>GetWooferLevel</name>"); val l = tag(r, "level")?.trim()?.toIntOrNull() ?: 0; uic(b.host, b.port, "<name>SetWooferLevel</name><p type=\"dec\" name=\"wooferlevel\" val=\"${(l + if (up) 1 else -1).coerceIn(-12, 6)}\"/>") }
    }
    fun power(on: Boolean?, err: ((String) -> Unit)? = null, done: ((Boolean) -> Unit)? = null) = run(err) { b ->
        val target = on ?: if (b.type == 1) rpc(b.host, "powerControl").optString("power") != "powerOn"
            else tag(uic(b.host, b.port, "<name>GetPowerStatus</name>"), "powerStatus") != "1"
        if (b.type == 1) rpc(b.host, "powerControl", JSONObject().put("power", if (target) "powerOn" else "powerOff"))
        else uic(b.host, b.port, "<pwron>on</pwron><name>SetPowerStatus</name><p type=\"dec\" name=\"powerstatus\" val=\"${if (target) 1 else 0}\"/>")
        done?.let { Ops.main.post { it(target) } }
    }
    fun input(src: String, err: ((String) -> Unit)? = null) = run(err) { b ->
        if (b.type == 1) rpc(b.host, "inputSelectControl", JSONObject().put("inputSource", src))
        else {
            val f = when (src) { "D_IN" -> "optical"; "BT" -> "bt"; "WIFI_IDLE" -> "wifi"; "ARC", "E_ARC" -> "arc"; "HDMI_IN2" -> "hdmi2"; else -> "hdmi1" }
            uic(b.host, b.port, "<name>SetFunc</name><p type=\"str\" name=\"function\" val=\"$f\"/>")
        }
    }
    fun soundMode(m: String, err: ((String) -> Unit)? = null) = run(err) { b -> if (b.type == 1) rpc(b.host, "soundModeControl", JSONObject().put("soundMode", m)) }

    /** Cómo está la barra: prendida, volumen, silencio y entrada (espera la respuesta, máx. 6 s) */
    fun status(): DevStatus.Bar? {
        val b = bar ?: return null
        val f = (ex as java.util.concurrent.ExecutorService).submit<DevStatus.Bar> {
            if (b.type == 1) {
                val p = try { rpc(b.host, "powerControl").optString("power") } catch (_: Exception) { return@submit DevStatus.Bar(null, null, null, null) }
                val on = p == "powerOn"
                if (!on) return@submit DevStatus.Bar(false, null, null, null)
                val v = try { rpc(b.host, "getVolume").optInt("volume") } catch (_: Exception) { null }
                val m = try { rpc(b.host, "getMute").optBoolean("mute") } catch (_: Exception) { null }
                val i = try { rpc(b.host, "inputSelectControl").optString("inputSource").ifEmpty { null } } catch (_: Exception) { null }
                DevStatus.Bar(true, v, m, i)
            } else {
                val ps = try { tag(uic(b.host, b.port, "<name>GetPowerStatus</name>"), "powerStatus")?.trim() } catch (_: Exception) { return@submit DevStatus.Bar(null, null, null, null) }
                if (ps == "0") return@submit DevStatus.Bar(false, null, null, null)
                val v = try { oldVolume(b) } catch (_: Exception) { null }
                val m = try { tag(uic(b.host, b.port, "<name>GetMute</name>"), "mute") == "on" } catch (_: Exception) { null }
                val i = try { tag(uic(b.host, b.port, "<name>GetFunc</name>"), "function")?.trim() } catch (_: Exception) { null }
                DevStatus.Bar(true, v, m, i)
            }
        }
        return try { f.get(6, TimeUnit.SECONDS) } catch (_: Exception) { f.cancel(true); DevStatus.Bar(null, null, null, null) }
    }

    /** Volumen actual (o null si no responde) */
    fun volume(cb: (Int?) -> Unit) = ex.execute {
        val b = bar
        val v = try { if (b == null) null else if (b.type == 1) rpc(b.host, "getVolume").optInt("volume") else oldVolume(b) } catch (_: Exception) { null }
        Ops.main.post { cb(v) }
    }
}

/** A dónde van los botones de volumen: barra de sonido, TV Samsung o el aparato Android */
object Vol {
    // "bar", "tv", "box"
    var target: String
        get() {
            val t = Prefs.sp.getString("vol_target", null)
            return when {
                t == "bar" && Soundbar.linked -> "bar"
                t == "tv" && Samsung.linked -> "tv"
                t == "box" -> "box"
                Soundbar.linked -> "bar"
                Samsung.linked && Prefs.sp.getBoolean("sam_vol", true) -> "tv"
                else -> "box"
            }
        }
        set(v) { Prefs.sp.edit().putString("vol_target", v).apply() }

    fun options(): List<String> = listOfNotNull(if (Soundbar.linked) "bar" else null, if (Samsung.linked) "tv" else null, "box")
    fun short(t: String = target) = when (t) { "bar" -> L.t("Barra", "Soundbar"); "tv" -> "TV Samsung"; else -> "Android" }
    fun name(t: String = target) = when (t) { "bar" -> L.t("Barra de sonido", "Soundbar"); "tv" -> L.t("TV Samsung", "Samsung TV"); else -> L.t("Aparato Android", "Android device") }
    fun next() { val o = options(); target = o[(o.indexOf(target) + 1) % o.size] }

    fun up() = when (target) { "bar" -> Soundbar.volUp(); "tv" -> Samsung.key("KEY_VOLUP"); else -> { cec(); Adb.key(24) } }
    fun down() = when (target) { "bar" -> Soundbar.volDown(); "tv" -> Samsung.key("KEY_VOLDOWN"); else -> { cec(); Adb.key(25) } }
    fun mute() = when (target) { "bar" -> Soundbar.mute(); "tv" -> Samsung.key("KEY_MUTE"); else -> { cec(); Adb.key(164) } }

    /** Para que el volumen de la caja Android llegue a la TV por el cable HDMI (HDMI-CEC), como el control original */
    @Volatile private var cecHost: String? = null
    private fun cec() {
        val h = Adb.device?.host ?: return
        if (cecHost == h) return
        cecHost = h
        Thread { try { Adb.sh("settings put global hdmi_control_enabled 1; settings put global hdmi_control_volume_control_enabled 1; cmd hdmi_control cec_setting set volume_control_enabled 1 2>/dev/null; cmd hdmi_control cec_setting set hdmi_cec_enabled 1 2>/dev/null") } catch (_: Exception) {} }.start()
    }
}
