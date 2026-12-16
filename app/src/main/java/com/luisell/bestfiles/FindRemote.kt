package com.luisell.bestfiles

import android.view.Gravity
import android.view.HapticFeedbackConstants

/**
 * "¿Dónde está el control?": hace sonar el control remoto de la TV Android si el aparato lo permite.
 *  - NVIDIA Shield: su buscador de control.
 *  - Google TV con Android 14 o más nuevo (Google TV Streamer, onn 4K Pro y otros): "Buscar mi control".
 *  - Si no, se puede usar la app Google Home del teléfono (Chromecast con Google TV / Google TV Streamer).
 */
object FindRemote {
    private val known = listOf("com.nvidia.remotelocator/.ShieldRemoteLocatorActivity")
    private val pattern = Regex("([a-zA-Z][\\w.]*/[\\w.$]*(?:FindMyRemote|FindRemote|RemoteLocator|RemoteFinder|LocateRemote|RemoteFind)[\\w.$]*)", RegexOption.IGNORE_CASE)

    /** Busca en la TV la pantalla de "buscar control" (se guarda para la próxima vez) */
    fun discover(): List<String> {
        val key = "findremote_" + (Adb.device?.host ?: "")
        Prefs.sp.getString(key, null)?.let { if (it.isNotEmpty()) return listOf(it) }
        val out = LinkedHashSet<String>()
        for (k in known) if (Adb.sh("pm path ${k.substringBefore('/')}").contains("package:")) out += k
        // actividades del sistema con ese nombre
        try { Adb.sh("dumpsys package | grep -ioE '[a-zA-Z][a-zA-Z0-9_.]*/[a-zA-Z0-9_.\$]*(FindMyRemote|FindRemote|RemoteLocator|RemoteFinder|LocateRemote)[a-zA-Z0-9_.\$]*' | sort -u | head -20").lines().forEach { l -> pattern.find(l.trim())?.let { out += it.value } } } catch (_: Exception) {}
        val l = out.toList().sortedBy { if (it.contains("Activity", true)) 0 else 1 }
        Prefs.sp.edit().putString(key, l.firstOrNull() ?: "").apply()
        return l
    }

    fun tvSdk(): Int = try { Adb.sh("getprop ro.build.version.sdk").trim().toInt() } catch (_: Exception) { 0 }

    // ---------- Ajustes de la TV manejados solos (uiautomator por ADB) ----------
    class Node(val text: String, val x: Int, val y: Int, val focused: Boolean, val focusable: Boolean)
    private val nodeRx = Regex("<node [^>]*>")
    private fun attr(n: String, k: String) = Regex(" $k=\"([^\"]*)\"").find(n)?.groupValues?.get(1) ?: ""
    fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        .replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")

    /** Lo que se ve ahora en la pantalla de la TV */
    fun screen(): List<Node> {
        repeat(3) {
            val x = try { Adb.sh("uiautomator dump /sdcard/bf_ui.xml >/dev/null 2>&1; cat /sdcard/bf_ui.xml; rm -f /sdcard/bf_ui.xml") } catch (_: Exception) { "" }
            if (x.contains("<node")) return parse(x)
            Thread.sleep(700)
        }
        return emptyList()
    }

    fun parse(x: String): List<Node> = nodeRx.findAll(x).mapNotNull { m ->
        val n = m.value
        val t = attr(n, "text").ifEmpty { attr(n, "content-desc") }
        val b = Regex("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]").find(attr(n, "bounds"))?.groupValues ?: return@mapNotNull null
        Node(t, (b[1].toInt() + b[3].toInt()) / 2, (b[2].toInt() + b[4].toInt()) / 2, attr(n, "focused") == "true", attr(n, "focusable") == "true" || attr(n, "clickable") == "true")
    }.toList()

    val findRx = Regex("(find|buscar|encontrar|localizar|ubicar|busca|encuentra)\\s.{0,14}(remote|control|mando)")
    val accRx = Regex("(remote|control|mando)s?.{0,25}(accessor|accesorio)|^(remotes|controles remotos|mandos)$")
    val playRx = Regex("(play|reproducir|emitir|hacer|tocar)\\s.{0,12}(sound|sonido|sonar)|^(ring|sonar|ring remote|hacer sonar)$")

    private fun hit(ns: List<Node>, rx: Regex) = ns.firstOrNull { it.text.isNotBlank() && rx.containsMatchIn(norm(it.text)) }

    /** Toca un texto de la pantalla; si la TV no hace caso al toque, llega con las flechas y OK */
    private fun press(target: Node, rx: Regex): Boolean {
        val before = screen().map { it.text }
        Adb.sh("input tap ${target.x} ${target.y}"); Thread.sleep(1300)
        val after = screen()
        if (after.map { it.text } != before && hit(after, rx)?.let { it.x == target.x && it.y == target.y } != true) return true
        // con flechas: bajar/subir hasta el elemento y OK
        val cur = after.firstOrNull { it.focused }
        val t = hit(after, rx) ?: return false
        if (cur != null && cur.y != t.y) {
            val rows = after.filter { it.focusable }.map { it.y }.distinct().sorted()
            val i0 = rows.indexOfFirst { kotlin.math.abs(it - cur.y) < 8 }; val i1 = rows.indexOfFirst { kotlin.math.abs(it - t.y) < 8 }
            if (i0 >= 0 && i1 >= 0) { val k = if (i1 > i0) 20 else 19; repeat(kotlin.math.abs(i1 - i0)) { Adb.sh("input keyevent $k"); Thread.sleep(120) } }
        }
        Adb.sh("input keyevent 23"); Thread.sleep(1300)
        return true
    }

    private fun resumed(): String? = try {
        Regex("([\\w.]+/[\\w.$]+)").find(Adb.sh("dumpsys activity activities | grep -m1 -E 'mResumedActivity|topResumedActivity'"))?.value?.let { c -> if (c.contains("/.")) c else c }
    } catch (_: Exception) { null }

    /** Hace todo solo: busca "Buscar mi control" en los Ajustes y toca "Reproducir sonido". Devuelve true si llegó a tocarlo. */
    fun auto(step: (String) -> Unit, seen: MutableList<String>): Boolean {
        val key = "findremote_ui_" + (Adb.device?.host ?: "")
        fun ring(): Boolean {
            var ns = screen()
            hit(ns, playRx)?.let { if (press(it, playRx)) return true }
            // a veces el botón ya está seleccionado y no tiene texto propio
            if (ns.any { findRx.containsMatchIn(norm(it.text)) }) { Adb.sh("input keyevent 23"); Thread.sleep(800); ns = screen(); return true }
            return false
        }
        fun onFind(ns: List<Node>): Boolean {
            val f = hit(ns, findRx) ?: return false
            step(L.t("Abriendo \"Buscar mi control\"...", "Opening \"Find my remote\"...")); press(f, findRx)
            resumed()?.let { Prefs.sp.edit().putString(key, it).apply() }
            step(L.t("Haciendo sonar el control...", "Ringing the remote...")); return ring()
        }
        // 1) lo que funcionó la vez pasada
        Prefs.sp.getString(key, null)?.let { c -> step(L.t("Abriendo la pantalla del control...", "Opening the remote screen...")); Adb.sh("am start -n $c"); Thread.sleep(1600); if (ring()) return true }
        // 2) páginas de Ajustes donde suele estar
        val pages = listOf("am start -a android.settings.BLUETOOTH_SETTINGS", "am start -a com.android.tv.settings.ACCESSORIES", "am start -a android.settings.SETTINGS")
        for (pg in pages) {
            step(L.t("Buscando en los Ajustes de la TV...", "Looking in the TV settings..."))
            val r = try { Adb.sh(pg) } catch (_: Exception) { "Error" }
            if (r.contains("Error") || r.contains("unable to resolve", true)) continue
            Thread.sleep(1600)
            var ns = screen()
            ns.forEach { if (it.text.isNotBlank() && it.text !in seen) seen += it.text }
            if (onFind(ns)) return true
            hit(ns, accRx)?.let { acc ->
                step(L.t("Entrando a \"Controles y accesorios\"...", "Opening \"Remotes & accessories\"..."))
                press(acc, accRx); ns = screen()
                ns.forEach { if (it.text.isNotBlank() && it.text !in seen) seen += it.text }
                if (onFind(ns)) return true
                // puede estar un nivel más adentro (dentro del control)
                ns.filter { it.focusable && Regex("remote|control|mando").containsMatchIn(norm(it.text)) && !accRx.containsMatchIn(norm(it.text)) }.take(2).forEach { r2 ->
                    press(r2, Regex(Regex.escape(norm(r2.text)))); val n2 = screen()
                    n2.forEach { if (it.text.isNotBlank() && it.text !in seen) seen += it.text }
                    if (onFind(n2)) return true
                    Adb.sh("input keyevent 4"); Thread.sleep(700)
                }
            }
        }
        return false
    }

    fun start(a: MainActivity, root: android.view.ViewGroup) {
        if (!Adb.connected) { a.toast(L.t("Primero conéctate a la TV", "Connect to the TV first")); return }
        val prog = ProgressDlg(a, L.t("Buscando cómo hacer sonar el control...", "Looking for how to ring the remote...")) {}.also { it.show() }
        Ops.io.execute {
            val comps = try { discover() } catch (_: Exception) { emptyList() }
            var opened: String? = null
            for (c in comps) {
                val r = try { Adb.sh("am start -n $c") } catch (_: Exception) { "Error" }
                if (!r.contains("Error") && !r.contains("does not exist") && !r.contains("Exception")) { opened = c; break }
            }
            if (opened != null && !opened.startsWith("com.nvidia")) { Thread.sleep(1500); try { hit(screen(), playRx)?.let { press(it, playRx); opened = "rang" } } catch (_: Exception) {} }
            val seen = ArrayList<String>()
            val ok = opened == "rang" || (opened == null && try { auto({ m -> Ops.main.post { prog.update(m, -1f) } }, seen) } catch (_: Exception) { false })
            val sdk = tvSdk()
            Ops.main.post {
                prog.dismiss()
                when {
                    ok -> ringing(a)
                    opened != null -> opened(a, root, opened!!)
                    else -> notFound(a, sdk, seen)
                }
            }
        }
    }

    /** El control está sonando */
    private fun ringing(a: MainActivity) {
        Dlg(a).title(L.t("¿Dónde está el control?", "Where's the remote?"))
            .message(L.t("Tu control debería estar sonando y con la luz prendida. Búscalo por el sonido.", "Your remote should be beeping with its light on. Follow the sound."))
            .btn(L.t("Sonar otra vez", "Ring again"), Pal.sub, close = false) { Ops.io.execute { try { hit(screen(), playRx)?.let { press(it, playRx) } ?: Adb.sh("input keyevent 23") } catch (_: Exception) {} } }
            .btn(L.t("Ya lo encontré", "Found it")) { Adb.key(3) }.show()
    }

    /** Se abrió la pantalla en la TV: en Google TV hay que tocar "Reproducir sonido" (con el OK de este control) */
    private fun opened(a: MainActivity, root: android.view.ViewGroup, comp: String) {
        val shield = comp.startsWith("com.nvidia")
        val ok = a.label("OK", 22f, android.graphics.Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = ripple(round(Pal.accent, 40f), 40f); elevation = 6f.dp
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); Adb.key(23) }; press(0.92f)
        }
        val box = a.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL }
        box.addView(a.label(if (shield) L.t("Tu control debería estar sonando. Búscalo por el sonido.", "Your remote should be ringing. Follow the sound.")
            else L.t("En la TV se abrió \"Buscar mi control\". Si ves el botón \"Reproducir sonido\", toca OK aquí abajo para que el control suene y encienda su luz.", "\"Find my remote\" opened on the TV. If you see \"Play sound\", tap OK below so the remote beeps and lights up."), 14.5f, Pal.text), lp(MATCH, WRAP))
        if (!shield) {
            box.addView(ok, lp(84.dp, 84.dp).m(t = 18.dp))
            val arrows = a.hbox().apply { gravity = Gravity.CENTER }
            for ((ic, code, rot) in listOf(Triple("chev", 19, -90f), Triple("chev", 20, 90f))) arrows.addView(android.widget.ImageView(a).apply {
                setImageDrawable(Ic(ic, Pal.text, 2.2f)); rotation = rot; setPadding(14.dp, 14.dp, 14.dp, 14.dp); background = ripple(round(Pal.bg, 24f), 24f)
                setOnClickListener { Adb.key(code) }
            }, lp(52.dp, 52.dp).m(l = 8.dp, r = 8.dp, t = 12.dp))
            box.addView(arrows, lp(MATCH, WRAP))
            box.addView(a.label(L.t("Usa las flechas si el botón no está seleccionado.", "Use the arrows if the button isn't selected."), 12.5f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 8.dp))
        }
        Dlg(a).title(L.t("¿Dónde está el control?", "Where's the remote?")).add(box)
            .btn(L.t("Ya lo encontré", "Found it")) { Adb.key(4) }.show()
    }

    private fun notFound(a: MainActivity, sdk: Int, seen: List<String> = emptyList()) {
        val home = try { a.packageManager.getLaunchIntentForPackage("com.google.android.apps.chromecast.app") } catch (_: Exception) { null }
        val msg = L.t("Tu TV no tiene la función de hacer sonar el control" + (if (sdk in 1..33) " (necesita Android 14 en la TV; la tuya tiene Android ${androidName(sdk)})" else "") + ", o tu control no la permite.\n\n" +
            "Mientras lo encuentras, puedes usar Best Files como control: flechas, OK, volumen, ratón y voz." +
            (if (home != null) "\n\nSi tu aparato es un Chromecast con Google TV o un Google TV Streamer, prueba en la app Google Home: toca tu aparato, luego el engranaje y \"Find my remote\"." else ""),
            "Your TV can't ring its remote" + (if (sdk in 1..33) " (needs Android 14 on the TV; yours has Android ${androidName(sdk)})" else "") + ", or your remote doesn't support it.\n\n" +
            "Meanwhile, use Best Files as your remote: arrows, OK, volume, mouse and voice." +
            (if (home != null) "\n\nIf it's a Chromecast with Google TV or a Google TV Streamer, try the Google Home app: tap your device, then the gear and \"Find my remote\"." else ""))
        val d = Dlg(a).title(L.t("¿Dónde está el control?", "Where's the remote?")).message(msg)
        if (seen.isNotEmpty()) d.btn(L.t("Ver lo que vi en la TV", "What I saw on the TV"), Pal.sub, close = false) {
            Dlg(a).title(L.t("Textos en los Ajustes de la TV", "Texts in the TV settings")).message(L.t("Mándale una captura de esto a quien te ayude con la app. Así se sabe cómo se llama la opción en tu caja.", "Send a screenshot of this to whoever helps you with the app."))
                .scrollable(a.label(seen.take(60).joinToString("\n"), 13f, Pal.text).apply { maxHeight = 320.dp }).btn("OK") {}.show()
        }
        if (home != null) d.btn(L.t("Abrir Google Home", "Open Google Home"), Pal.sub) { try { a.startActivity(home) } catch (_: Exception) {} }
        d.btn(L.t("Usar este control", "Use this remote")) { a.push(RemoteCtlScreen(a)) }.show()
    }

    private fun androidName(sdk: Int) = when (sdk) { 34 -> "14"; 33 -> "13"; 32, 31 -> "12"; 30 -> "11"; 29 -> "10"; 28 -> "9"; 27, 26 -> "8"; 25, 24 -> "7"; else -> sdk.toString() }
}
