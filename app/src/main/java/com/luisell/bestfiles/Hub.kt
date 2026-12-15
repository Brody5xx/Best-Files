package com.luisell.bestfiles

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/** Pantallas que usan los botones de volumen del teléfono para la TV */
interface VolumeKeys

// =================== BARRA DE SONIDO ===================
class SoundbarScreen(a: MainActivity) : Screen(a), VolumeKeys {
    private val night = Night.enter(a)
    override val view = FrameLayout(a)
    private val volT = a.label("--", 44f, Pal.text, true).apply { gravity = Gravity.CENTER }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(Soundbar.bar?.name ?: L.t("Barra de sonido", "Soundbar"), 20f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("more") { v -> PopMenu.show(v, listOf(PopMenu.Item("trash", L.t("Quitar esta barra", "Remove this soundbar")) { Soundbar.unlink(); a.pop() })) })
        bar.addView(FrameLayout(a).apply {
            addView(ImageView(a).apply { setImageDrawable(Ic("power", Pal.danger, 2.2f)) }, FrameLayout.LayoutParams(26.dp, 26.dp, Gravity.CENTER))
            background = ripple(null, 24f)
            setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); Soundbar.power(null, ::err) { on -> Snack.show(view, if (on) L.t("Prendiendo la barra", "Turning the soundbar on") else L.t("Apagando la barra", "Turning the soundbar off")) } }
        }, lp(52.dp, 52.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { setPadding(16.dp, 4.dp, 16.dp, 40.dp); gravity = Gravity.CENTER_HORIZONTAL }
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        // volumen grande
        val card = a.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Pal.accent, Pal.accent2)).apply { cornerRadius = 26f.dp }; setPadding(16.dp, 18.dp, 16.dp, 20.dp); elevation = 6f.dp }
        card.addView(a.label(L.t("Volumen", "Volume"), 13f, 0xD9FFFFFF.toInt(), true), lp(WRAP, WRAP))
        volT.setTextColor(Color.WHITE); card.addView(volT, lp(WRAP, WRAP).m(t = 2.dp))
        val vr = a.hbox().apply { gravity = Gravity.CENTER }
        for ((ic, act) in listOf<Pair<String, () -> Unit>>("voldown" to { Soundbar.volDown(::err); bump(-1) }, "mute" to { Soundbar.mute(::err) }, "volup" to { Soundbar.volUp(::err); bump(1) }))
            vr.addView(round(ic, 0x33FFFFFF, Color.WHITE, 60, act, repeat = ic != "mute"), lp(60.dp, 60.dp).m(l = 12.dp, r = 12.dp))
        card.addView(vr, lp(MATCH, WRAP).m(t = 10.dp))
        Remotes.bar(a, Remotes.BAR) { view }?.let { col.addView(it, lp(MATCH, WRAP).m(t = 2.dp, b = 12.dp)) }
        col.addView(card, lp(MATCH, WRAP))

        // bajos
        col.addView(sec(L.t("Bajos (subwoofer)", "Bass (subwoofer)")))
        val br = a.hbox().apply { gravity = Gravity.CENTER }
        br.addView(round("voldown", Pal.card, Pal.text, 56, { Soundbar.bass(false, ::err) }).apply { elevation = 2f.dp }, lp(56.dp, 56.dp).m(r = 24.dp))
        br.addView(round("volup", Pal.card, Pal.text, 56, { Soundbar.bass(true, ::err) }).apply { elevation = 2f.dp }, lp(56.dp, 56.dp))
        col.addView(br, lp(MATCH, WRAP))

        // entrada
        col.addView(sec(L.t("Entrada", "Input")))
        col.addView(chips(Soundbar.inputs) { Soundbar.input(it, ::err) }, lp(MATCH, WRAP))
        // modo de sonido (solo modelos nuevos)
        if (Soundbar.bar?.type == 1) {
            col.addView(sec(L.t("Modo de sonido", "Sound mode")))
            col.addView(chips(Soundbar.modes) { Soundbar.soundMode(it, ::err) }, lp(MATCH, WRAP))
        }
        col.addView(a.label(L.t("Los botones de volumen del teléfono también controlan la barra en esta pantalla.", "Your phone's volume buttons also control the soundbar on this screen."), 12.5f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 22.dp))
        for (i in 0 until col.childCount) col.getChildAt(i).popIn(50L * i, 18f)
        refreshVol()
    }

    private var vol: Int? = null
    private fun bump(d: Int) { vol?.let { vol = (it + d).coerceIn(0, 100); volT.text = vol.toString() }; view.removeCallbacks(rv); view.postDelayed(rv, 1500) }
    private val rv = Runnable { refreshVol() }
    private fun refreshVol() = Soundbar.volume { v -> vol = v; volT.text = v?.toString() ?: "--" }
    fun volKey(up: Boolean) { if (up) Soundbar.volUp(::err) else Soundbar.volDown(::err); bump(if (up) 1 else -1) }

    private var lastErr = 0L
    private fun err(m: String) {
        if (System.currentTimeMillis() - lastErr < 4000) return
        lastErr = System.currentTimeMillis()
        Snack.show(view, L.t("La barra no respondió. ¿Está prendida y en el Wi-Fi?", "The soundbar didn't answer. Is it on and on Wi-Fi?"))
    }

    private fun sec(t: String) = a.label(t, 14.5f, Pal.text, true).apply { layoutParams = lp(MATCH, WRAP).m(t = 24.dp, b = 10.dp) }

    private fun round(icon: String, bg: Int, fg: Int, size: Int, act: () -> Unit, repeat: Boolean = false) = FrameLayout(a).apply {
        background = ripple(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }, size / 2f)
        addView(ImageView(a).apply { setImageDrawable(Ic(icon, fg, 2f)) }, FrameLayout.LayoutParams((size * 0.42f).toInt().dp, (size * 0.42f).toInt().dp, Gravity.CENTER))
        setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); act() }
        if (repeat) setOnLongClickListener { x -> val r = object : Runnable { override fun run() { if (x.isPressed) { act(); x.postDelayed(this, 220) } } }; r.run(); true }
        press(0.9f); layoutParams = LinearLayout.LayoutParams(size.dp, size.dp)
    }

    private fun chips(items: List<Pair<String, String>>, on: (String) -> Unit): View {
        val wrap = FlowBox(a)
        var sel: TextView? = null
        for ((id, name) in items) {
            val c = a.label(name, 13.5f, Pal.text, true).apply { setPadding(16.dp, 10.dp, 16.dp, 10.dp); background = ripple(round(Pal.card, 16f), 16f) }
            c.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                sel?.apply { setTextColor(Pal.text); background = ripple(round(Pal.card, 16f), 16f) }
                c.setTextColor(Color.WHITE); c.background = ripple(round(Pal.accent, 16f), 16f); sel = c
                on(id)
            }
            c.press(0.94f)
            wrap.addView(c)
        }
        return wrap
    }

    override fun back(): Boolean { view.removeCallbacks(rv); return false }
    override fun closed() { view.removeCallbacks(rv); Night.exit(a, night) }

    companion object {
        fun find(a: MainActivity, onLinked: () -> Unit) {
            val list = a.vbox()
            val msg = a.label(L.t("Buscando la barra en tu Wi-Fi...", "Searching your Wi-Fi for the soundbar..."), 14f, Pal.sub)
            val d = Dlg(a).title(L.t("Buscar barra de sonido", "Find soundbar"))
            d.add(msg); d.add(list)
            val found = HashSet<String>()
            var dlg: Dlg? = null
            fun pick(b: Soundbar.Bar) { dlg?.dismiss(); Soundbar.link(b); if (Prefs.sp.getString("vol_target", null) == null) Vol.target = "bar"; onLinked(); a.push(SoundbarScreen(a)) }
            d.btn(L.t("Escribir la IP", "Type the IP"), Pal.sub, close = false) {
                a.askName(L.t("IP de la barra de sonido", "Soundbar IP"), (WebServer.ip() ?: "192.168.1.1").substringBeforeLast('.') + ".", L.t("Conectar", "Connect"), false) { ip ->
                    Ops.io.execute { val b = Soundbar.probe(ip.trim()); Ops.main.post { if (b == null) a.toast(L.t("No respondió una barra en esa IP", "No soundbar answered at that IP")) else pick(b) } }
                }
            }
            d.btn(L.t("Cerrar", "Close"), Pal.sub)
            dlg = d.show()
            Ops.io.execute {
                Soundbar.scan { b -> Ops.main.post {
                    if (!found.add(b.host)) return@post
                    list.addView(a.hbox().apply {
                        background = ripple(round(Pal.bg, 14f), 14f); setPadding(14.dp, 12.dp, 14.dp, 12.dp)
                        addView(ImageView(a).apply { setImageDrawable(Ic("audio", Pal.accent)) }, lp(26.dp, 26.dp).m(r = 12.dp))
                        val c = a.vbox(); c.addView(a.label(b.name, 15f, Pal.text, true, 1)); c.addView(a.label(b.host, 12.5f, Pal.sub)); addView(c, lp(0, WRAP, 1f))
                        setOnClickListener { pick(b) }
                    }, lp(MATCH, WRAP).m(t = 8.dp))
                } }
                Ops.main.post {
                    msg.text = if (found.isEmpty()) L.t(
                        "No la encontré. Revisa esto:\n1. La barra está prendida y conectada al mismo Wi-Fi.\n2. En la app SmartThings toca la barra, luego los 3 puntos > Configuración y activa \"Control por IP\" (IP control), si aparece.\n3. Busca otra vez, o escribe su IP (la ves en tu router o en SmartThings > Información).",
                        "Not found. Check:\n1. The soundbar is on and on the same Wi-Fi.\n2. In the SmartThings app tap the soundbar, then the 3 dots > Settings and turn on \"IP control\", if it's there.\n3. Search again, or type its IP (see your router or SmartThings > Information).")
                    else L.t("Toca tu barra:", "Tap your soundbar:")
                }
            }
        }
    }
}

/** Fila que salta de línea cuando no cabe (para los botones de entradas) */
class FlowBox(c: android.content.Context) : ViewGroup(c) {
    private val gap = 8.dp
    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val ch = getChildAt(i); ch.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            if (x > 0 && x + ch.measuredWidth > w) { x = 0; y += rowH + gap; rowH = 0 }
            x += ch.measuredWidth + gap; rowH = maxOf(rowH, ch.measuredHeight)
        }
        setMeasuredDimension(w, y + rowH)
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; var x = 0; var y = 0; var rowH = 0
        for (i in 0 until childCount) {
            val ch = getChildAt(i)
            if (x > 0 && x + ch.measuredWidth > w) { x = 0; y += rowH + gap; rowH = 0 }
            ch.layout(x, y, x + ch.measuredWidth, y + ch.measuredHeight)
            x += ch.measuredWidth + gap; rowH = maxOf(rowH, ch.measuredHeight)
        }
    }
}

// =================== ESCENAS ===================
object Scenes {
    class Scene(val name: String, val tvOn: Boolean, val tvHdmi: Int, val barOn: Boolean, val barIn: String, val barVol: Int, val appPkg: String, val appComp: String, val appName: String, val off: Boolean = false) {
        fun json(): JSONObject = JSONObject().put("name", name).put("tvOn", tvOn).put("tvHdmi", tvHdmi).put("barOn", barOn).put("barIn", barIn).put("barVol", barVol).put("appPkg", appPkg).put("appComp", appComp).put("appName", appName)
        companion object {
            fun of(j: JSONObject) = Scene(j.optString("name"), j.optBoolean("tvOn"), j.optInt("tvHdmi"), j.optBoolean("barOn"), j.optString("barIn"), j.optInt("barVol", -1), j.optString("appPkg"), j.optString("appComp"), j.optString("appName"))
        }
    }

    val offAll get() = Scene(L.t("Apagar todo", "Turn off all"), false, 0, false, "", -1, "", "", "", off = true)

    fun all(): List<Scene> = try { val a = JSONArray(Prefs.sp.getString("scenes", "[]")); (0 until a.length()).map { Scene.of(a.getJSONObject(it)) } } catch (_: Exception) { emptyList() }
    private fun save(l: List<Scene>) = Prefs.sp.edit().putString("scenes", JSONArray().apply { l.forEach { put(it.json()) } }.toString()).apply()
    fun add(s: Scene) = save(all().filter { it.name != s.name } + s)
    fun remove(s: Scene) = save(all().filter { it.name != s.name })

    /** Ejecuta la escena paso a paso; status() muestra lo que va haciendo */
    fun run(a: android.content.Context, s: Scene, status: (String) -> Unit) = Thread { runSync(a, s) { m -> Ops.main.post { status(m) } } }.also { it.start() }

    /** Igual que run, pero espera a que termine (para los horarios en segundo plano) */
    /** Hace la escena y devuelve la lista de cosas que fallaron (vacía si todo salió bien) */
    fun runSync(a: android.content.Context, s: Scene, say: (String) -> Unit): List<String> {
        val bad = ArrayList<String>()
        val noTv = L.t("La TV Samsung no respondió", "The Samsung TV didn't respond")
        val noBar = L.t("La barra de sonido no respondió", "The soundbar didn't respond")
        val noBox = L.t("No pude conectar con el aparato Android", "Couldn't connect to the Android device")
        if (s.off) {
            say(L.t("Apagando todo...", "Turning everything off..."))
            ensureAdb(a, 2)
            if (Adb.connected) try { Adb.sh("input keyevent 223") } catch (_: Exception) {}
            else if (Adb.lastDevice != null || Adb.saved().isNotEmpty()) bad += noBox
            if (Soundbar.linked) Soundbar.power(false)
            Samsung.tv?.let { t -> if (Samsung.powerState(t.host) == "on") Samsung.key("KEY_POWER") }
            Thread.sleep(3000)
            // ¿de verdad se apagaron?
            if (Soundbar.linked && Soundbar.status()?.power != false) bad += L.t("La barra de sonido no se apagó", "The soundbar didn't turn off")
            Samsung.tv?.let { t -> var on = true; for (i in 0 until 6) { if (Samsung.powerState(t.host) != "on") { on = false; break }; Thread.sleep(1000) }; if (on) bad += L.t("La TV Samsung no se apagó", "The Samsung TV didn't turn off") }
            say(if (bad.isEmpty()) L.t("Listo. Todo apagado.", "Done. Everything is off.") else L.t("Terminé, pero: ", "Done, but: ") + bad.joinToString("; "))
            return bad
        }
        // 1) TV Samsung
        val t = Samsung.tv
        if (s.tvOn && t != null) {
            if (Samsung.powerState(t.host) != "on") {
                say(L.t("Prendiendo la TV...", "Turning the TV on..."))
                Samsung.power { }
                var ok = false
                for (i in 0 until 20) { Thread.sleep(1000); if (Samsung.powerState(t.host) == "on") { ok = true; break } }
                if (!ok) { bad += L.t("La TV Samsung no prendió (revisa \"Encender con móvil\" en la TV)", "The Samsung TV didn't turn on (check \"Power on with mobile\" on the TV)"); say(bad.last()) }
                Thread.sleep(2500)
            }
            Samsung.connect()
        }
        if (s.tvHdmi in 1..4 && t != null) {
            say(L.t("Cambiando a HDMI ", "Switching to HDMI ") + s.tvHdmi); Samsung.key("KEY_HDMI${s.tvHdmi}"); Thread.sleep(1500)
            if (Samsung.state != 3 && bad.none { it.startsWith(noTv.take(12)) }) { Thread.sleep(2500); if (Samsung.state != 3) bad += noTv }
        }
        // 2) barra de sonido
        if (s.barOn && Soundbar.linked) { say(L.t("Prendiendo la barra...", "Turning the soundbar on...")); Soundbar.power(true); Thread.sleep(1500) }
        if (s.barIn.isNotEmpty() && Soundbar.linked) { Soundbar.input(s.barIn); Thread.sleep(800) }
        if (s.barVol >= 0 && Soundbar.linked) Soundbar.setVolume(s.barVol)
        if ((s.barOn || s.barIn.isNotEmpty() || s.barVol >= 0) && Soundbar.linked) {
            val st = Soundbar.status()
            if (st?.power == null) bad += noBar else if (s.barOn && st.power == false) bad += L.t("La barra de sonido no prendió", "The soundbar didn't turn on")
        }
        // 3) app en el aparato Android
        if (s.appPkg.isNotEmpty()) {
            say(L.t("Abriendo ", "Opening ") + s.appName + "...")
            ensureAdb(a, 6)
            if (Adb.connected) { try { Adb.sh("input keyevent 224") } catch (_: Exception) {}; Thread.sleep(600); TvExtra.open(s.appPkg, s.appComp) }
            else { bad += noBox; say(noBox) }
        }
        Thread.sleep(1200)
        say(if (bad.isEmpty()) L.t("Listo: ", "Done: ") + s.name else L.t("Terminé, pero: ", "Done, but: ") + bad.joinToString("; "))
        return bad
    }

    /** Se conecta al aparato Android guardado si no está conectado */
    fun ensureAdb(a: android.content.Context, tries: Int) {
        if (Adb.connected) return
        val d = Adb.lastDevice ?: Adb.saved().firstOrNull() ?: return
        for (i in 0 until tries) { try { if (d.tls) Adb.connectTls(a, d.host, d.port.takeIf { it > 0 }) else Adb.connect(a, d.host, d.port); break } catch (_: Exception) { if (i < tries - 1) Thread.sleep(2000) } }
        if (Adb.connected) Ops.main.post { try { TvService.start(a) } catch (_: Exception) {} }
    }

    /** Fila de botones de escenas (para los controles) */
    fun row(a: MainActivity, root: () -> ViewGroup, extra: List<Pair<String, () -> Unit>> = emptyList()): View {
        val row = a.hbox().apply { setPadding(0, 2.dp, 0, 2.dp) }
        fun fill() {
            row.removeAllViews()
            for (s in all() + offAll) {
                val c = a.label(s.name, 13.5f, if (s.off) Pal.danger else Color.WHITE, true, 1).apply {
                    gravity = Gravity.CENTER; setPadding(16.dp, 10.dp, 16.dp, 10.dp)
                    background = ripple(if (s.off) round(Pal.card, 16f) else GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Pal.accent, Pal.accent2)).apply { cornerRadius = 16f.dp }, 16f)
                    setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); run(a, s) { m -> Snack.show(root(), m) } }
                    if (!s.off) setOnLongClickListener { PopMenu.show(it, listOf(
                        PopMenu.Item("edit", L.t("Editar", "Edit")) { edit(a, s) { fill() } },
                        PopMenu.Item("trash", L.t("Borrar", "Delete")) { remove(s); fill() },
                    )); true }
                    press(0.94f)
                }
                row.addView(c, lp(WRAP, WRAP).m(r = 8.dp))
            }
            for ((t, go) in extra) row.addView(a.hbox().apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(12.dp, 10.dp, 16.dp, 10.dp); background = ripple(round(Pal.card, 16f), 16f); elevation = 1f.dp
                addView(ImageView(a).apply { setImageDrawable(Ic("search", Pal.accent, 2f)) }, lp(17.dp, 17.dp).m(r = 7.dp))
                addView(a.label(t, 13.5f, Pal.text, true, 1))
                setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); go() }; press(0.94f)
            }, lp(WRAP, WRAP).m(r = 8.dp))
            row.addView(a.label(L.t("+ Escena", "+ Scene"), 13.5f, Pal.accent, true).apply {
                gravity = Gravity.CENTER; setPadding(16.dp, 10.dp, 16.dp, 10.dp); background = ripple(round(Pal.accentSoft, 16f), 16f)
                setOnClickListener { edit(a, null) { fill() } }; press(0.94f)
            }, lp(WRAP, WRAP))
        }
        fill()
        return HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    /** Crear o editar una escena */
    fun edit(a: MainActivity, old: Scene?, done: () -> Unit) {
        val box = a.vbox()
        val name = a.inputField(old?.name ?: "", L.t("Nombre (ej. Ver película)", "Name (e.g. Movie time)")).apply { typeface = android.graphics.Typeface.DEFAULT }
        box.addView(name, lp(MATCH, WRAP))
        fun pickRow(title: String, opts: List<Pair<String, String>>, start: String, on: (String) -> Unit): View {
            val c = a.vbox()
            c.addView(a.label(title, 13.5f, Pal.sub, true), lp(MATCH, WRAP).m(t = 14.dp, b = 6.dp))
            val f = FlowBox(a); var sel: TextView? = null
            for ((id, n) in opts) {
                val ch = a.label(n, 13f, Pal.text, true).apply { setPadding(13.dp, 8.dp, 13.dp, 8.dp); background = round(Pal.bg, 14f) }
                fun mark() { sel?.apply { setTextColor(Pal.text); background = round(Pal.bg, 14f) }; ch.setTextColor(Color.WHITE); ch.background = round(Pal.accent, 14f); sel = ch; on(id) }
                ch.setOnClickListener { mark() }
                f.addView(ch); if (id == start) mark()
            }
            c.addView(f, lp(MATCH, WRAP)); return c
        }
        var tvH = if (old == null) "0" else if (!old.tvOn) "-" else old.tvHdmi.toString()
        var barIn = old?.barIn ?: ""
        var barOnS = if (old?.barOn == false) "n" else "y"
        var vol = old?.barVol ?: -1
        var app: Triple<String, String, String> = Triple(old?.appPkg ?: "", old?.appComp ?: "", old?.appName ?: "")
        if (Samsung.linked) box.addView(pickRow(L.t("TV Samsung", "Samsung TV"), listOf("-" to L.t("No tocar", "Leave it"), "0" to L.t("Prender", "Turn on")) + (1..4).map { "$it" to "HDMI $it" }, tvH) { tvH = it })
        if (Soundbar.linked) {
            box.addView(pickRow(L.t("Barra de sonido", "Soundbar"), listOf("n" to L.t("No tocar", "Leave it"), "y" to L.t("Prender", "Turn on")), barOnS) { barOnS = it })
            box.addView(pickRow(L.t("Entrada de la barra", "Soundbar input"), listOf("" to L.t("No cambiar", "Don't change")) + Soundbar.inputs, barIn) { barIn = it })
            box.addView(pickRow(L.t("Volumen de la barra", "Soundbar volume"), listOf("-1" to L.t("No cambiar", "Don't change"), "8" to "8", "12" to "12", "16" to "16", "20" to "20", "25" to "25"), vol.toString()) { vol = it.toInt() })
        }
        // app del aparato Android
        val appC = a.vbox()
        appC.addView(a.label(L.t("Abrir app en el aparato Android", "Open app on the Android device"), 13.5f, Pal.sub, true), lp(MATCH, WRAP).m(t = 14.dp, b = 6.dp))
        val appF = FlowBox(a)
        appC.addView(appF, lp(MATCH, WRAP))
        box.addView(appC, lp(MATCH, WRAP))
        if (Adb.connected) {
            appF.addView(a.label(L.t("Cargando apps...", "Loading apps..."), 13f, Pal.sub))
            Ops.io.execute {
                val l = try { TvExtra.launchables() } catch (_: Exception) { emptyList() }
                val named = l.map { (p, c) -> Triple(p, c, TvIcons.quick(a, p)?.label?.takeIf { it.isNotBlank() } ?: p.substringAfterLast('.').replaceFirstChar { it.uppercase() }) }.sortedBy { it.third.lowercase() }
                Ops.main.post {
                    appF.removeAllViews(); var sel: TextView? = null
                    for (t in listOf(Triple("", "", L.t("Ninguna", "None"))) + named) {
                        val ch = a.label(t.third, 13f, Pal.text, true, 1).apply { setPadding(13.dp, 8.dp, 13.dp, 8.dp); background = round(Pal.bg, 14f) }
                        fun mark() { sel?.apply { setTextColor(Pal.text); background = round(Pal.bg, 14f) }; ch.setTextColor(Color.WHITE); ch.background = round(Pal.accent, 14f); sel = ch; app = t }
                        ch.setOnClickListener { mark() }; appF.addView(ch); if (t.first == app.first) mark()
                    }
                }
            }
        } else appF.addView(a.label(if (app.first.isNotEmpty()) app.third else L.t("Conéctate primero al aparato Android para elegir una app.", "Connect to the Android device first to pick an app."), 13f, Pal.sub))
        val d = Dlg(a).title(if (old == null) L.t("Nueva escena", "New scene") else L.t("Editar escena", "Edit scene")).scrollable(box)
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Guardar", "Save")) {
            val n = name.text.toString().trim().ifEmpty { L.t("Mi escena", "My scene") }
            if (old != null) remove(old)
            add(Scene(n, tvH != "-", tvH.toIntOrNull() ?: 0, barOnS == "y", barIn, vol, app.first, app.second, app.third))
            done()
        }
        d.show()
    }
}

// =================== CONTROL POR VOZ ===================
object Voice {
    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
    private val nums = mapOf("uno" to 1, "una" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5, "seis" to 6, "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10)
    private fun number(t: String): Int? = Regex("\\b(\\d{1,2})\\b").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: t.split(' ').firstNotNullOfOrNull { nums[it] }
    private fun has(t: String, vararg w: String) = w.any { Regex("\\b$it\\b").containsMatchIn(t) || (it.contains(' ') && t.contains(it)) }

    /** Escucha (con el micrófono de Google) y hace lo que dijiste */
    fun listen(a: MainActivity, root: () -> ViewGroup) = a.listen { results ->
        if (results.isNullOrEmpty()) return@listen
        handle(a, results, root)
    }

    fun handle(a: MainActivity, results: List<String>, root: () -> ViewGroup) {
        val raw = results.first()
        val t = norm(raw)
        fun ok(m: String) = Snack.show(root(), m)
        val n = number(t)
        // escenas por nombre
        Scenes.all().firstOrNull { s -> results.any { norm(it).contains(norm(s.name)) } }?.let { s -> Scenes.run(a, s) { ok(it) }; return }
        when {
            has(t, "apaga todo", "apagar todo", "turn off everything", "turn everything off", "turn off all") -> Scenes.run(a, Scenes.offAll) { ok(it) }
            (has(t, "control", "remote", "mando") && has(t, "donde", "busca", "buscar", "encuentra", "suena", "suene", "find", "where", "lost", "perdi")) -> FindRemote.start(a, root())
            has(t, "sube", "subir", "subele", "mas volumen", "volume up", "louder", "turn up") -> { repeat((n ?: 3).coerceIn(1, 20)) { Vol.up(); Thread.sleep(0) }; ok(L.t("Subiendo el volumen", "Volume up")) }
            has(t, "baja", "bajar", "bajale", "menos volumen", "volume down", "quieter", "turn down") -> { repeat((n ?: 3).coerceIn(1, 20)) { Vol.down() }; ok(L.t("Bajando el volumen", "Volume down")) }
            has(t, "silencio", "silencia", "mute", "quita el sonido", "unmute") -> { Vol.mute(); ok(L.t("Silencio", "Mute")) }
            has(t, "barra") && has(t, "apaga", "apagar", "off") -> { Soundbar.power(false); ok(L.t("Apagando la barra", "Turning the soundbar off")) }
            has(t, "barra", "soundbar") && has(t, "prende", "enciende", "prender", "on") -> { Soundbar.power(true); ok(L.t("Prendiendo la barra", "Turning the soundbar on")) }
            has(t, "tele", "tv", "television", "televisor") && has(t, "apaga", "apagar", "off") -> { Samsung.tv?.let { if (Samsung.state == 3) Samsung.key("KEY_POWER") else Samsung.power { } }; ok(L.t("Apagando la TV", "Turning the TV off")) }
            has(t, "tele", "tv", "television", "televisor") && has(t, "prende", "enciende", "prender", "on") -> { Samsung.power { }; ok(L.t("Prendiendo la TV", "Turning the TV on")) }
            has(t, "hdmi") && n != null -> { Samsung.key("KEY_HDMI$n"); ok("HDMI $n") }
            has(t, "pausa", "pausar", "pause", "para", "stop") -> { media(127, "KEY_PAUSE"); ok(L.t("Pausa", "Pause")) }
            has(t, "play", "reproduce", "reproducir", "continua", "sigue", "resume") -> { media(126, "KEY_PLAY"); ok("Play") }
            has(t, "inicio", "home", "pantalla principal") -> { if (Adb.connected) Adb.key(3) else Samsung.key("KEY_HOME"); ok(L.t("Inicio", "Home")) }
            has(t, "atras", "regresa", "back", "go back") -> { if (Adb.connected) Adb.key(4) else Samsung.key("KEY_RETURN"); ok(L.t("Atrás", "Back")) }
            Regex("^(escribe|write|type) (.+)").find(t) != null -> {
                val txt = Regex("^(?:escribe|escribir|write|type) (.+)", RegexOption.IGNORE_CASE).find(raw.trim())?.groupValues?.get(1) ?: ""
                if (Adb.connected) Adb.text(txt) else Samsung.text(txt); ok(L.t("Escribiendo: ", "Typing: ") + txt)
            }
            Regex("^(busca|buscar|search|search for) (.+?)( en youtube| on youtube)?$").find(t) != null && Adb.connected -> {
                val q = Regex("^(?:busca|buscar|search for|search) (.+?)(?: en youtube| on youtube)?$", RegexOption.IGNORE_CASE).find(raw.trim())?.groupValues?.get(1) ?: ""
                val url = "https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(q, "UTF-8")
                Adb.ex.execute { try { val r = Adb.sh("am start -a android.intent.action.VIEW -d ${Adb.q(url)} com.google.android.youtube.tv"); if (r.contains("Error")) Adb.sh("am start -a android.intent.action.VIEW -d ${Adb.q(url)}") } catch (_: Exception) {} }
                ok(L.t("Buscando en YouTube: ", "Searching YouTube: ") + q)
            }
            Regex("^(abre|abrir|pon|ponme|open|launch|play) (.+)").find(t) != null -> openApp(a, Regex("^(?:abre|abrir|pon|ponme|open|launch|play) (?:la app |el |la |app )?(.+)").find(t)!!.groupValues[1].trim()) { ok(it) }
            else -> ok(L.t("No entendí: \"", "I didn't get: \"") + raw + "\"")
        }
    }

    private fun media(androidKey: Int, samKey: String) { if (Adb.connected) Adb.key(androidKey) else Samsung.key(samKey) }

    /** Abre la app que más se parezca a lo que dijiste (primero en el aparato Android, luego en la Samsung) */
    private fun openApp(a: MainActivity, want: String, say: (String) -> Unit) = Ops.io.execute {
        val w = norm(want).replace(" ", "")
        fun score(name: String): Int { val x = norm(name).replace(" ", ""); return when { x == w -> 3; x.startsWith(w) || w.startsWith(x) -> 2; x.contains(w) || w.contains(x) && x.length > 2 -> 1; else -> 0 } }
        if (Adb.connected) {
            val apps = try { TvExtra.launchables() } catch (_: Exception) { emptyList() }
            fun sc(t: Triple<String, String, String>) = maxOf(score(t.third), if (w.length >= 3 && t.first.replace(".", "").contains(w)) 1 else 0)
            val best = apps.map { (p, c) -> Triple(p, c, TvIcons.quick(a, p)?.label?.takeIf { it.isNotBlank() } ?: DevStatus.niceName(p)) }.maxByOrNull { sc(it) * 10 - it.third.length / 10 }
            if (best != null && sc(best) > 0) { TvExtra.open(best.first, best.second); Ops.main.post { say(L.t("Abriendo ", "Opening ") + best.third) }; return@execute }
        }
        val sam = Samsung.apps.maxByOrNull { score(it.name) }
        if (sam != null && score(sam.name) > 0) { Samsung.openApp(sam.id); Ops.main.post { say(L.t("Abriendo ", "Opening ") + sam.name) }; return@execute }
        Ops.main.post { say(L.t("No encontré la app \"", "Couldn't find the app \"") + want + "\"") }
    }
}

// =================== CAMBIAR ENTRE CONTROLES ===================
/** Fila arriba de cada control para saltar al control de otro aparato (TV Android, Samsung, barra) */
object Remotes {
    const val BOX = "box"; const val SAM = "sam"; const val BAR = "bar"

    fun available(): List<String> = listOfNotNull(if (Adb.connected || Adb.lastDevice != null || Adb.saved().isNotEmpty()) BOX else null, if (Samsung.linked) SAM else null, if (Soundbar.linked) BAR else null)

    private fun name(k: String) = when (k) {
        BOX -> (Adb.device ?: Adb.lastDevice ?: Adb.saved().firstOrNull())?.name ?: L.t("TV Android", "Android TV")
        SAM -> Samsung.tv?.name ?: "Samsung"
        else -> L.t("Barra de sonido", "Soundbar")
    }
    private fun icon(k: String) = if (k == BAR) "audio" else "tv"
    private fun isScreen(s: Screen?, k: String) = when (k) { BOX -> s is RemoteCtlScreen; SAM -> s is SamsungScreen; else -> s is SoundbarScreen }

    /** Cambia de control sin volver atrás */
    fun go(a: MainActivity, k: String, root: android.view.ViewGroup) {
        val below = a.stack.getOrNull(a.stack.size - 2)
        fun open(make: () -> Screen) { if (isScreen(below, k)) a.pop() else { a.pop(); a.push(make(), true) } }
        when (k) {
            SAM -> open { SamsungScreen(a) }
            BAR -> open { SoundbarScreen(a) }
            else -> if (Adb.connected) open { RemoteCtlScreen(a) } else {
                val p = ProgressDlg(a, L.t("Conectando con ", "Connecting to ") + name(BOX)) {}.also { it.show() }
                Ops.io.execute {
                    Scenes.ensureAdb(a, 2)
                    Ops.main.post { p.dismiss(); if (Adb.connected) open { RemoteCtlScreen(a) } else Snack.show(root, L.t("No pude conectar con ", "Couldn't connect to ") + name(BOX) + L.t(". ¿Está prendida?", ". Is it on?")) }
                }
            }
        }
    }

    /** La fila con los controles; current = el de esta pantalla */
    fun bar(a: MainActivity, current: String, root: () -> android.view.ViewGroup): View? {
        val list = available()
        if (list.size < 2) return null
        val row = a.hbox().apply { setPadding(0, 2.dp, 0, 2.dp) }
        for (k in list) {
            val on = k == current
            val chip = a.hbox().apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(12.dp, 8.dp, 14.dp, 8.dp)
                background = ripple(round(if (on) Pal.accent else Pal.card, 18f), 18f)
                if (!on) elevation = 1f.dp
                addView(ImageView(a).apply { setImageDrawable(Ic(icon(k), if (on) Color.WHITE else Pal.accent, 2f)) }, lp(18.dp, 18.dp).m(r = 8.dp))
                addView(a.label(name(k), 13.5f, if (on) Color.WHITE else Pal.text, true, 1).apply { maxWidth = 170.dp })
                if (!on) setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); go(a, k, root()) }
                press(0.95f)
            }
            row.addView(chip, lp(WRAP, WRAP).m(r = 8.dp))
        }
        return HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }
}
