package com.luisell.bestfiles

import android.view.Gravity
import android.view.View
import android.widget.ImageView
import java.io.File

/**
 * Modo invitado: para prestar el teléfono.
 * Mientras está encendido, las carpetas que escogiste no aparecen en ningún lado (ni en búsquedas, galería, música o recientes),
 * y la bóveda, la papelera, el historial y los ajustes no se pueden abrir. Para apagarlo hace falta tu PIN o tu huella.
 */
object GuestMode {
    var on: Boolean
        get() = Prefs.sp.getBoolean("guest_on", false)
        set(v) { Prefs.sp.edit().putBoolean("guest_on", v).apply() }

    fun dirs(): Set<String> = Prefs.sp.getStringSet("guest_dirs", emptySet()) ?: emptySet()
    private fun setDirs(s: Set<String>) = Prefs.sp.edit().putStringSet("guest_dirs", s).apply()

    /** ¿Esto se esconde ahora? (la carpeta y todo lo de adentro) */
    fun hides(f: File): Boolean {
        if (!on) return false
        val p = f.absolutePath
        return dirs().any { p == it || p.startsWith("$it/") } || p == Vault.path || p.startsWith(Vault.path + "/") || p.startsWith(Trash.dir.absolutePath)
    }

    /** Para lo que no se puede abrir en modo invitado: avisa y devuelve true */
    fun block(a: MainActivity): Boolean {
        if (!on) return false
        a.toast(L.t("No disponible en modo invitado", "Not available in guest mode"))
        return true
    }

    /** Ventana para escoger las carpetas y encender el modo invitado */
    fun setup(a: MainActivity, changed: () -> Unit) {
        if (on) { exit(a, changed); return }
        val chosen = dirs().filter { File(it).isDirectory }.toMutableSet()
        val list = a.vbox()
        fun paint() {
            list.removeAllViews()
            if (chosen.isEmpty()) list.addView(a.label(L.t("Todavía no escogiste ninguna carpeta.", "No folders chosen yet."), 13.5f, Pal.sub).apply { setPadding(4.dp, 6.dp, 4.dp, 6.dp) })
            for (p in chosen.sorted()) {
                val r = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(10.dp, 4.dp, 2.dp, 4.dp); background = round(Pal.bg, 12f) }
                r.addView(ImageView(a).apply { setImageDrawable(Ic("folderfill", Kind.FOLDER.color)) }, lp(20.dp, 20.dp).m(r = 10.dp))
                val c = a.vbox(); c.addView(a.label(File(p).name, 14.5f, Pal.text, true, 1)); c.addView(a.label(p.removePrefix(Storage.root.absolutePath).ifEmpty { "/" }, 11.5f, Pal.sub, lines = 1))
                r.addView(c, lp(0, WRAP, 1f))
                r.addView(a.iconBtn("close") { chosen.remove(p); paint() })
                list.addView(r, lp(MATCH, WRAP).m(b = 6.dp))
            }
            list.addView(a.label(L.t("+ Agregar carpeta", "+ Add folder"), 15f, Pal.accent, true).apply {
                setPadding(12.dp, 12.dp, 12.dp, 12.dp); background = ripple(round(Pal.accentSoft, 12f), 12f)
                setOnClickListener { FolderPicker.pick(a, L.t("Carpeta para esconder", "Folder to hide"), Storage.root) { d -> if (d.absolutePath != Storage.root.absolutePath) { chosen += d.absolutePath; paint() } else a.toast(L.t("Escoge una carpeta, no todo el almacenamiento", "Pick a folder, not the whole storage")) } }
            }, lp(MATCH, WRAP))
        }
        paint()
        // carpetas que la gente suele querer esconder
        val quick = a.hbox()
        listOf("WhatsApp" to "Android/media/com.whatsapp", L.t("Cámara", "Camera") to "DCIM", L.t("Capturas", "Screenshots") to "Pictures/Screenshots", L.t("Documentos", "Documents") to "Documents").forEach { (n, rel) ->
            val f = File(Storage.root, rel)
            if (f.isDirectory) quick.addView(a.label("+ $n", 13f, Pal.text, true).apply { setPadding(12.dp, 8.dp, 12.dp, 8.dp); background = ripple(round(Pal.bg, 14f), 14f); setOnClickListener { chosen += f.absolutePath; paint() } }, lp(WRAP, WRAP).m(r = 6.dp))
        }
        val box = a.vbox()
        box.addView(list, lp(MATCH, WRAP))
        if (quick.childCount > 0) box.addView(android.widget.HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(quick) }, lp(MATCH, WRAP).m(t = 8.dp))
        Dlg(a).title(L.t("Modo invitado", "Guest mode"))
            .message(L.t("Para prestar el teléfono. Estas carpetas no aparecerán en ningún lado de Best Files, y la bóveda, la papelera, el historial y los ajustes no se podrán abrir. Para salir hace falta tu PIN o tu huella.",
                "For lending your phone. These folders won't show anywhere in Best Files, and the vault, trash, history and settings can't be opened. Leaving needs your PIN or fingerprint."))
            .scrollable(box)
            .btn(L.t("Cancelar", "Cancel"), Pal.sub) { setDirs(chosen) }
            .btn(L.t("Encender", "Turn on")) {
                setDirs(chosen)
                // primero se asegura que haya PIN, si no, nadie podría apagarlo
                Vault.unlock(a) { on = true; Vault.unlocked = false; FolderSize.clear(); changed(); a.toast(L.t("Modo invitado encendido", "Guest mode on")) }
            }.show()
    }

    fun exit(a: MainActivity, changed: () -> Unit) {
        Dlg(a).title(L.t("Salir del modo invitado", "Leave guest mode")).message(L.t("Vuelve a mostrar todo. Te pedirá tu PIN o tu huella.", "Shows everything again. It will ask for your PIN or fingerprint."))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Salir", "Leave")) { Vault.unlocked = false; Vault.unlock(a) { on = false; Vault.unlocked = false; changed(); a.toast(L.t("Modo invitado apagado", "Guest mode off")) } }.show()
    }

    /** Cinta en el inicio mientras está encendido */
    fun banner(a: MainActivity, changed: () -> Unit): View = a.hbox().apply {
        gravity = Gravity.CENTER_VERTICAL; background = round(0xFF7C3AED.toInt(), 18f); setPadding(14.dp, 12.dp, 10.dp, 12.dp)
        addView(ImageView(a).apply { setImageDrawable(Ic("user", android.graphics.Color.WHITE)) }, lp(22.dp, 22.dp).m(r = 10.dp))
        val c = a.vbox(); c.addView(a.label(L.t("Modo invitado", "Guest mode"), 15f, android.graphics.Color.WHITE, true)); c.addView(a.label(L.t("Algunas carpetas están escondidas", "Some folders are hidden"), 12.5f, 0xDDFFFFFF.toInt()))
        addView(c, lp(0, WRAP, 1f))
        addView(a.label(L.t("Salir", "Leave"), 14f, 0xFF7C3AED.toInt(), true).apply { setPadding(14.dp, 8.dp, 14.dp, 8.dp); background = ripple(round(android.graphics.Color.WHITE, 14f), 14f); setOnClickListener { exit(a, changed) } })
    }
}
