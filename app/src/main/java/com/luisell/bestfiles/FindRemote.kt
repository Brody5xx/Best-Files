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
            val sdk = tvSdk()
            Ops.main.post {
                prog.dismiss()
                if (opened != null) opened(a, root, opened) else notFound(a, sdk)
            }
        }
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

    private fun notFound(a: MainActivity, sdk: Int) {
        val home = try { a.packageManager.getLaunchIntentForPackage("com.google.android.apps.chromecast.app") } catch (_: Exception) { null }
        val msg = L.t("Tu TV no tiene la función de hacer sonar el control" + (if (sdk in 1..33) " (necesita Android 14 en la TV; la tuya tiene Android ${androidName(sdk)})" else "") + ", o tu control no la permite.\n\n" +
            "Mientras lo encuentras, puedes usar Best Files como control: flechas, OK, volumen, ratón y voz." +
            (if (home != null) "\n\nSi tu aparato es un Chromecast con Google TV o un Google TV Streamer, prueba en la app Google Home: toca tu aparato, luego el engranaje y \"Find my remote\"." else ""),
            "Your TV can't ring its remote" + (if (sdk in 1..33) " (needs Android 14 on the TV; yours has Android ${androidName(sdk)})" else "") + ", or your remote doesn't support it.\n\n" +
            "Meanwhile, use Best Files as your remote: arrows, OK, volume, mouse and voice." +
            (if (home != null) "\n\nIf it's a Chromecast with Google TV or a Google TV Streamer, try the Google Home app: tap your device, then the gear and \"Find my remote\"." else ""))
        val d = Dlg(a).title(L.t("¿Dónde está el control?", "Where's the remote?")).message(msg)
        if (home != null) d.btn(L.t("Abrir Google Home", "Open Google Home"), Pal.sub) { try { a.startActivity(home) } catch (_: Exception) {} }
        d.btn(L.t("Usar este control", "Use this remote")) { a.push(RemoteCtlScreen(a)) }.show()
    }

    private fun androidName(sdk: Int) = when (sdk) { 34 -> "14"; 33 -> "13"; 32, 31 -> "12"; 30 -> "11"; 29 -> "10"; 28 -> "9"; 27, 26 -> "8"; 25, 24 -> "7"; else -> sdk.toString() }
}
