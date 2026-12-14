package com.luisell.bestfiles

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Pregunta a cada aparato cómo está: prendido o apagado, qué app tiene abierta y el volumen */
object DevStatus {
    // power: true = prendido, false = apagado / en espera, null = no responde
    class Box(val power: Boolean?, val pkg: String?, val app: String?, val icon: Bitmap?)
    class Tv(val power: Boolean?, val app: String?, val volume: Int?, val muted: Boolean?)
    class Bar(val power: Boolean?, val volume: Int?, val muted: Boolean?, val input: String?)

    private val http = OkHttpClient.Builder().connectTimeout(1500, TimeUnit.MILLISECONDS).readTimeout(2500, TimeUnit.MILLISECONDS).build()
    private val pool = Executors.newFixedThreadPool(6)

    /** Aparato Android (por la conexión de la TV) */
    fun box(c: android.content.Context): Box? {
        if (!Adb.connected) return null
        val out = try { Adb.require().shell("dumpsys power | grep -m1 -E 'mWakefulness=|Display Power: state='; dumpsys window | grep -m1 -E 'mCurrentFocus=|mFocusedApp='").allOutput } catch (_: Exception) { return Box(null, null, null, null) }
        val wake = Regex("mWakefulness=(\\w+)").find(out)?.groupValues?.get(1) ?: Regex("state=(\\w+)").find(out)?.groupValues?.get(1)
        val on = when (wake) { "Awake", "ON" -> true; null -> null; else -> false }
        var pkg = Regex("u0 ([\\w.]+)/").find(out)?.groupValues?.get(1) ?: Regex(" ([a-z][\\w]*(?:\\.[\\w]+)+)/").find(out)?.groupValues?.get(1)
        if (pkg == null && on == true) pkg = try { Regex("u0 ([\\w.]+)/").find(Adb.require().shell("dumpsys activity activities | grep -m1 -E 'ResumedActivity'").allOutput)?.groupValues?.get(1) } catch (_: Exception) { null }
        val info = pkg?.let { TvIcons.quick(c, it) }
        val launcher = pkg != null && (pkg.contains("launcher", true) || pkg.contains("tvlauncher") || pkg == "com.google.android.apps.tv.launcherx" || pkg == "com.amazon.tv.launcher")
        val name = when {
            pkg == null -> null
            launcher -> L.t("Pantalla de inicio", "Home screen")
            else -> info?.label?.takeIf { it.isNotBlank() } ?: niceName(pkg)
        }
        return Box(on, pkg, name, if (launcher) null else info?.icon)
    }

    /** Nombre bonito sacado del paquete cuando aún no se sabe el nombre real (com.google.android.youtube.tv -> YouTube) */
    fun niceName(pkg: String): String {
        val known = mapOf("youtube" to "YouTube", "netflix" to "Netflix", "hulu" to "Hulu", "disney" to "Disney+", "avod" to "Prime Video", "hbo" to "Max", "spotify" to "Spotify",
            "plex" to "Plex", "mlb" to "MLB", "espn" to "ESPN", "peacock" to "Peacock", "paramount" to "Paramount+", "tubi" to "Tubi", "pluto" to "Pluto TV", "twitch" to "Twitch", "kodi" to "Kodi", "vlc" to "VLC")
        val parts = pkg.lowercase().split('.')
        for (p in parts) known.entries.firstOrNull { p.contains(it.key) }?.let { return it.value }
        val skip = setOf("com", "org", "net", "tv", "android", "google", "apps", "app", "mobile", "ninja", "leanback", "atv", "firetv", "amazon", "main", "activity")
        return (parts.lastOrNull { it !in skip && it.length > 2 } ?: parts.last()).replaceFirstChar { it.uppercase() }
    }

    /** TV Samsung: prendida, qué app está a la vista (o HDMI) y su volumen */
    fun tv(): Tv? {
        val t = Samsung.tv ?: return null
        val ps = Samsung.powerState(t.host) ?: return Tv(false, null, null, null)
        if (ps != "on") return Tv(false, null, null, null)
        // ¿qué app se ve? (se pregunta a todas a la vez)
        val apps = Samsung.apps
        val futures = apps.map { ap -> pool.submit<Boolean> {
            try { http.newCall(Request.Builder().url("http://${t.host}:8001/api/v2/applications/${ap.id}").build()).execute().use { r -> JSONObject(r.body?.string() ?: "{}").optBoolean("visible") } } catch (_: Exception) { false }
        } }
        var app: String? = null
        for ((i, f) in futures.withIndex()) if (try { f.get(3, TimeUnit.SECONDS) } catch (_: Exception) { false }) { app = apps[i].name; break }
        if (app == null && apps.isNotEmpty()) app = L.t("Entrada HDMI / TV", "HDMI input / TV")
        val vol = upnp(t.host, "GetVolume", "CurrentVolume")?.toIntOrNull()
        val mute = upnp(t.host, "GetMute", "CurrentMute")?.let { it == "1" || it == "true" }
        return Tv(true, app, vol, mute)
    }

    /** Volumen de la TV Samsung por UPnP (puerto 9197); null si la TV no lo da */
    private fun upnp(host: String, action: String, field: String): String? = try {
        val body = """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="urn:schemas-upnp-org:service:RenderingControl:1"><InstanceID>0</InstanceID><Channel>Master</Channel></u:$action></s:Body></s:Envelope>"""
        http.newCall(Request.Builder().url("http://$host:9197/upnp/control/RenderingControl1")
            .header("SOAPAction", "\"urn:schemas-upnp-org:service:RenderingControl:1#$action\"")
            .post(body.toRequestBody("text/xml; charset=utf-8".toMediaType())).build()).execute().use { r ->
            Regex("<$field>(.*?)</$field>").find(r.body?.string() ?: "")?.groupValues?.get(1)
        }
    } catch (_: Exception) { null }

    fun bar(): Bar? = if (!Soundbar.linked) null else Soundbar.status()

    fun inputName(id: String?): String? = id?.let { i -> Soundbar.inputs.firstOrNull { it.first == i }?.second ?: when (i.lowercase()) {
        "optical" -> L.t("Óptica", "Optical"); "bt" -> "Bluetooth"; "wifi" -> "Wi-Fi"; "arc" -> "ARC (TV)"; "hdmi", "hdmi1" -> "HDMI 1"; "hdmi2" -> "HDMI 2"; "aux" -> "AUX"; else -> i
    } }
}

// =================== PANEL DE ESTADO ===================
/** Tarjeta que dice cómo está cada aparato. Se actualiza sola cada pocos segundos mientras se ve. */
class StatusPanel(private val a: MainActivity, private val root: () -> android.view.ViewGroup) : LinearLayout(a) {
    private inner class Row(icon: String, title: String, onOpen: (() -> Unit)?, onPower: (() -> Unit)?) {
        val v = a.hbox().apply { setPadding(12.dp, 10.dp, 8.dp, 10.dp); background = ripple(null, 16f); gravity = Gravity.CENTER_VERTICAL }
        val dot = View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF9CA3AF.toInt()) } }
        val ic = ImageView(a).apply { setImageDrawable(Ic(icon, Pal.text, 1.8f)) }
        val appIc = ImageView(a).apply { visibility = View.GONE; scaleType = ImageView.ScaleType.FIT_CENTER }
        val name = a.label(title, 14.5f, Pal.text, true, 1)
        val sub = a.label(L.t("Revisando...", "Checking..."), 12.5f, Pal.sub, lines = 1)
        val volBox = a.vbox().apply { visibility = View.GONE; gravity = Gravity.END }
        val volT = a.label("", 15f, Pal.text, true).apply { gravity = Gravity.END }
        val track = FrameLayout(a).apply { background = round(Pal.line, 3f) }
        val fill = View(a).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.accent, Pal.accent2)).apply { cornerRadius = 3f.dp }; pivotX = 0f; scaleX = 0f }
        var shownVol = -1
        init {
            val icBox = FrameLayout(a).apply { background = round(Pal.bg, 14f) }
            icBox.addView(ic, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
            icBox.addView(appIc, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(3.dp, 3.dp, 3.dp, 3.dp) })
            icBox.addView(dot, FrameLayout.LayoutParams(11.dp, 11.dp, Gravity.END or Gravity.BOTTOM))
            v.addView(icBox, lp(42.dp, 42.dp).m(r = 12.dp))
            val tc = a.vbox(); tc.addView(name, lp(MATCH, WRAP)); tc.addView(sub, lp(MATCH, WRAP).m(t = 2.dp))
            v.addView(tc, lp(0, WRAP, 1f))
            volBox.addView(volT, lp(WRAP, WRAP))
            track.addView(fill, FrameLayout.LayoutParams(MATCH, MATCH))
            volBox.addView(track, lp(58.dp, 5.dp).m(t = 4.dp))
            v.addView(volBox, lp(WRAP, WRAP).m(l = 8.dp, r = 4.dp))
            if (onPower != null) v.addView(FrameLayout(a).apply {
                background = ripple(round(Pal.bg, 20f), 20f)
                addView(ImageView(a).apply { setImageDrawable(Ic("power", Pal.danger, 2f)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
                setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); onPower(); sub.text = L.t("Cambiando...", "Switching..."); postDelayed({ refresh() }, 2500) }
                press(0.9f)
            }, lp(40.dp, 40.dp).m(l = 4.dp))
            if (onOpen != null) v.setOnClickListener { onOpen() }
        }
        fun set(power: Boolean?, text: String, vol: Int? = null, muted: Boolean? = null, appIcon: Bitmap? = null) {
            val col = when (power) { true -> 0xFF22C55E.toInt(); false -> 0xFF9CA3AF.toInt(); null -> 0xFFF59E0B.toInt() }
            (dot.background as GradientDrawable).setColor(col)
            if (power == true && dot.tag != true) { dot.tag = true; dot.animate().scaleX(1.5f).scaleY(1.5f).setDuration(180).withEndAction { dot.animate().scaleX(1f).scaleY(1f).setDuration(220).start() }.start() }
            if (power != true) dot.tag = false
            if (sub.text != text) { sub.alpha = 0f; sub.text = text; sub.animate().alpha(1f).setDuration(220).start() }
            sub.setTextColor(if (power == true) Pal.text else Pal.sub)
            if (appIcon != null) { appIc.setImageBitmap(appIcon); appIc.visibility = View.VISIBLE; ic.visibility = View.INVISIBLE } else { appIc.visibility = View.GONE; ic.visibility = View.VISIBLE }
            if (vol != null && power == true) {
                volBox.visibility = View.VISIBLE
                volT.text = if (muted == true) L.t("Silencio", "Muted") else "Vol $vol"
                volT.setTextColor(if (muted == true) Pal.danger else Pal.text)
                if (vol != shownVol) {
                    val from = fill.scaleX; val to = (vol / 100f * 2.5f).coerceIn(0.03f, 1f)   // la mayoría usa 0-40, así se nota el cambio
                    ValueAnimator.ofFloat(from, to).apply { duration = 450; interpolator = DecelerateInterpolator(); addUpdateListener { fill.scaleX = it.animatedValue as Float }; start() }
                    shownVol = vol
                }
            } else volBox.visibility = View.GONE
        }
    }

    private val boxRow = Row("tv", Adb.device?.name ?: L.t("Aparato Android", "Android device"), null, null)
    private val tvRow = Samsung.tv?.let { t -> Row("tv", t.name, { a.push(SamsungScreen(a)) }, { Samsung.power { } }) }
    private val barRow = Soundbar.bar?.let { b -> Row("audio", L.t("Barra de sonido", "Soundbar"), { a.push(SoundbarScreen(a)) }, { Soundbar.power(null) }) }
    private val targetRow = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(12.dp, 6.dp, 8.dp, 8.dp) }
    @Volatile private var busy = false
    private var alive = false
    private val tick = object : Runnable { override fun run() { if (!alive) return; refresh(); postDelayed(this, 5000) } }

    init {
        orientation = VERTICAL
        background = round(Pal.card, 20f); elevation = 2f.dp
        setPadding(4.dp, 6.dp, 4.dp, 4.dp)
        val head = a.hbox().apply { setPadding(14.dp, 4.dp, 10.dp, 2.dp); gravity = Gravity.CENTER_VERTICAL }
        head.addView(a.label(L.t("Estado", "Status"), 13f, Pal.sub, true), lp(0, WRAP, 1f))
        head.addView(ImageView(a).apply { setImageDrawable(Ic("refresh", Pal.sub, 2f)); background = ripple(null, 14f); setPadding(4.dp, 4.dp, 4.dp, 4.dp); setOnClickListener { v -> v.animate().rotationBy(360f).setDuration(500).start(); refresh() } }, lp(28.dp, 28.dp))
        addView(head, lp(MATCH, WRAP))
        if (Adb.connected) addView(boxRow.v, lp(MATCH, WRAP))
        tvRow?.let { addView(it.v, lp(MATCH, WRAP)) }
        barRow?.let { addView(it.v, lp(MATCH, WRAP)) }
        // a dónde va el volumen
        if (Vol.options().size > 1) {
            addView(View(a).apply { setBackgroundColor(Pal.line) }, lp(MATCH, 1).m(l = 12.dp, r = 12.dp, t = 4.dp, b = 4.dp))
            targetRow.addView(a.label(L.t("Volumen:", "Volume:"), 12.5f, Pal.sub, true), lp(WRAP, WRAP).m(r = 8.dp))
            paintTargets()
            addView(targetRow, lp(MATCH, WRAP))
        }
        addOnAttachStateChangeListener(object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { alive = true; removeCallbacks(tick); post(tick) }
            override fun onViewDetachedFromWindow(v: View) { alive = false; removeCallbacks(tick) }
        })
    }

    private fun paintTargets() {
        while (targetRow.childCount > 1) targetRow.removeViewAt(1)
        for (t in Vol.options()) {
            val on = t == Vol.target
            targetRow.addView(a.label(Vol.short(t), 12.5f, if (on) Color.WHITE else Pal.text, true, 1).apply {
                gravity = Gravity.CENTER; setPadding(12.dp, 6.dp, 12.dp, 6.dp)
                background = ripple(round(if (on) Pal.accent else Pal.bg, 12f), 12f)
                setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); Vol.target = t; paintTargets() }
                press(0.94f)
            }, lp(WRAP, WRAP).m(r = 6.dp))
        }
    }

    /** Pide el estado de todos (en segundo plano) y lo muestra */
    fun refresh() {
        if (busy) return
        busy = true
        Ops.io.execute {
            try {
                val b = DevStatus.box(a)
                Ops.main.post { if (b != null) boxRow.set(b.power, when (b.power) { true -> L.t("Prendido", "On") + (b.app?.let { "  ·  $it" } ?: ""); false -> L.t("Apagado (en espera)", "Off (standby)"); null -> L.t("No responde", "Not responding") }, appIcon = if (b.power == true) b.icon else null) }
                if (tvRow != null) {
                    if (Samsung.state == 0) Samsung.connect()
                    val t = DevStatus.tv()
                    Ops.main.post { if (t != null) tvRow.set(t.power, if (t.power == true) L.t("Prendida", "On") + (t.app?.let { "  ·  $it" } ?: "") else L.t("Apagada", "Off"), t.volume, t.muted) }
                }
                if (barRow != null) {
                    val s = DevStatus.bar()
                    Ops.main.post { if (s != null) barRow.set(s.power, when (s.power) { true -> L.t("Prendida", "On") + (DevStatus.inputName(s.input)?.let { "  ·  $it" } ?: ""); false -> L.t("Apagada", "Off"); null -> L.t("No responde (¿está en el Wi-Fi?)", "Not responding (is it on Wi-Fi?)") }, s.volume, s.muted) }
                }
            } finally { busy = false }
        }
    }

    /** Después de tocar volumen, actualizar pronto para ver el número nuevo */
    fun soon() { removeCallbacks(soonR); postDelayed(soonR, 900) }
    private val soonR = Runnable { refresh() }
}
