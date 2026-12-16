package com.luisell.bestfiles

import android.view.Gravity
import java.io.File

/**
 * Carpetas protegidas con el PIN (o la huella) de la bóveda, sin moverlas de su lugar.
 *  - Para entrar a la carpeta en Best Files hay que poner el PIN o la huella.
 *  - Lo de adentro no sale en búsquedas, recientes ni categorías.
 *  - Se pone un archivo ".nomedia" para que las fotos y videos no salgan en la galería del teléfono.
 *  - Se vuelve a cerrar al apagar la pantalla o salir de la app.
 */
object FolderLock {
    private const val KEY = "locked_dirs"
    private const val NOMEDIA = "locked_nomedia"
    private val open = java.util.Collections.synchronizedSet(HashSet<String>())

    fun all(): Set<String> = Prefs.sp.getStringSet(KEY, emptySet()) ?: emptySet()
    fun isLockedDir(f: File) = f.absolutePath in all()

    /** La carpeta protegida que contiene a este archivo (o null) */
    fun rootOf(f: File): String? { val p = f.absolutePath; return all().firstOrNull { p == it || p.startsWith("$it/") } }

    /** ¿Hay que pedir el PIN para ver esto? */
    fun needs(f: File): Boolean { val r = rootOf(f) ?: return false; return r !in open }

    /** ¿Se puede mostrar en listas? (la carpeta protegida sí se ve, lo de adentro no) */
    fun visible(f: File): Boolean {
        if (GuestMode.hides(f)) return false
        val r = rootOf(f) ?: return true; return r in open || f.absolutePath == r
    }

    fun relock() = open.clear()

    fun lock(dirs: List<File>) {
        val s = all().toMutableSet(); val nm = (Prefs.sp.getStringSet(NOMEDIA, emptySet()) ?: emptySet()).toMutableSet()
        for (d in dirs.filter { it.isDirectory }) {
            s += d.absolutePath; open.remove(d.absolutePath)
            val n = File(d, ".nomedia")
            if (!n.exists() && try { n.createNewFile() } catch (_: Exception) { false }) nm += d.absolutePath
        }
        Prefs.sp.edit().putStringSet(KEY, s).putStringSet(NOMEDIA, nm).apply()
    }

    fun unlockForever(dirs: List<File>) {
        val s = all().toMutableSet(); val nm = (Prefs.sp.getStringSet(NOMEDIA, emptySet()) ?: emptySet()).toMutableSet()
        for (d in dirs) {
            s -= d.absolutePath
            if (nm.remove(d.absolutePath)) File(d, ".nomedia").let { if (it.exists() && it.length() == 0L) it.delete() }
        }
        Prefs.sp.edit().putStringSet(KEY, s).putStringSet(NOMEDIA, nm).apply()
    }

    /** Pide el PIN o la huella para abrir una carpeta protegida */
    fun ask(a: MainActivity, f: File, ok: () -> Unit, cancel: () -> Unit = {}) {
        val root = rootOf(f) ?: run { ok(); return }
        if (root in open) { ok(); return }
        if (!Vault.hasPin()) { Vault.unlock(a) { open += root; ok() }; return }
        val p = a.inputField("", "PIN").apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 22f; gravity = Gravity.CENTER; letterSpacing = 0.3f
        }
        var done = false
        fun pass(d: Dlg) { done = true; open += root; d.dismiss(); ok() }
        val d = Dlg(a).title(File(root).name).message(L.t("Esta carpeta está protegida. Usa el PIN de la bóveda.", "This folder is protected. Use your vault PIN.")).add(p, lp(MATCH, WRAP).m(t = 4.dp))
        val fingerOk = Vault.useFinger && Vault.canFinger(a)
        if (fingerOk) d.option("finger", L.t("Usar huella", "Use fingerprint")) { Vault.finger(a) { done = true; open += root; ok() } }
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub) { if (!done) cancel() }
        d.btn(L.t("Abrir", "Open"), close = false) {
            if (Vault.check(p.text.toString())) pass(d)
            else { p.error = L.t("PIN incorrecto", "Wrong PIN"); p.setText(""); p.animate().translationX(12f.dp).setDuration(60).withEndAction { p.animate().translationX(0f).setDuration(120).start() }.start() }
        }
        d.show(); p.requestFocus()
        if (fingerOk) p.postDelayed({ if (!done) Vault.finger(a) { pass(d) } }, 350)
    }

    /** Proteger o quitar la protección (pide el PIN antes de quitarla) */
    fun toggle(a: MainActivity, dirs: List<File>, root: android.view.ViewGroup, done: () -> Unit) {
        val allLocked = dirs.all { isLockedDir(it) }
        if (allLocked) {
            Vault.unlock(a) { unlockForever(dirs); done(); Snack.show(root, L.t("Ya no está protegida", "No longer protected")) }
        } else {
            Dlg(a).title(L.t("Proteger con PIN o huella", "Protect with PIN or fingerprint"))
                .message(L.t("La carpeta se queda en su lugar. En Best Files te pedirá el PIN de la bóveda (o tu huella) para entrar, y lo de adentro no saldrá en búsquedas ni en la galería.\n\nOtras apps con permiso de archivos todavía pueden verla. Para esconderla del todo, usa la bóveda.",
                    "The folder stays where it is. Best Files will ask for your vault PIN (or fingerprint) to open it, and its contents won't show in searches or the gallery.\n\nOther apps with file access can still see it. To hide it completely, use the vault."))
                .btn(L.t("Cancelar", "Cancel"), Pal.sub)
                .btn(L.t("Proteger", "Protect")) { Vault.unlock(a) { lock(dirs.filter { it.isDirectory }); done(); Snack.show(root, L.t("Carpeta protegida", "Folder protected")) } }.show()
        }
    }
}
