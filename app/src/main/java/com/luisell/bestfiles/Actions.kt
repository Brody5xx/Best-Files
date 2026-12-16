package com.luisell.bestfiles

import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.ScrollView
import java.io.File

/** Panel de opciones en cuadritos (el "Más" de los archivos marcados) */
object ActionSheet {
    class Act(val icon: String, val text: String, val color: Int = Pal.text, val go: () -> Unit)

    fun show(a: MainActivity, title: String, groups: List<Pair<String, List<Act>>>) {
        val box = a.vbox()
        var dlg: Dlg? = null
        for ((g, acts) in groups) {
            if (acts.isEmpty()) continue
            if (g.isNotEmpty()) box.addView(a.label(g, 12.5f, Pal.sub, true), lp(MATCH, WRAP).m(t = if (box.childCount == 0) 0 else 14.dp, b = 6.dp))
            val grid = GridLayout(a).apply { columnCount = 4 }
            for (act in acts) {
                val cell = a.vbox().apply {
                    gravity = Gravity.CENTER_HORIZONTAL; setPadding(2.dp, 8.dp, 2.dp, 8.dp); background = ripple(null, 16f)
                    setOnClickListener { dlg?.dismiss(); act.go() }
                }
                val ic = FrameLayout(a).apply { background = round(if (act.color == Pal.danger) 0x1AE5484D else Pal.accentSoft, 16f) }
                ic.addView(ImageView(a).apply { setImageDrawable(Ic(act.icon, if (act.color == Pal.text) Pal.accent else act.color, 1.9f)) }, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
                cell.addView(ic, lp(46.dp, 46.dp))
                cell.addView(a.label(act.text, 11.5f, act.color, lines = 2).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 0.95f); setPadding(0, 0, 0, 2.dp) }, lp(MATCH, WRAP).m(t = 6.dp))
                cell.press(0.92f)
                grid.addView(cell, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
            }
            // rellenar la última fila para que las 4 columnas queden parejas
            repeat((4 - acts.size % 4) % 4) { grid.addView(View(a), GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0; height = 1 }) }
            box.addView(grid, lp(MATCH, WRAP))
        }
        dlg = Dlg(a).title(title).scrollable(box).btn(L.t("Cerrar", "Close"), Pal.sub)
        dlg.show()
    }
}

/** Elegir una carpeta (para "Copiar a" / "Mover a" / "Extraer a") */
object FolderPicker {
    fun pick(a: MainActivity, title: String, start: File?, done: (File) -> Unit) {
        var cur = start?.takeIf { it.isDirectory } ?: Storage.root
        val box = a.vbox()
        val path = a.label("", 13f, Pal.accent, true, 2)
        val list = a.vbox()
        val quick = a.hbox()
        box.addView(path, lp(MATCH, WRAP).m(b = 8.dp))
        box.addView(android.widget.HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(quick) }, lp(MATCH, WRAP).m(b = 8.dp))
        box.addView(ScrollView(a).apply { addView(list) }, lp(MATCH, 300.dp))
        fun paint() {
            path.text = cur.absolutePath.removePrefix(Storage.root.absolutePath).ifEmpty { "/" }.let { L.t("Almacenamiento", "Storage") + it }
            list.removeAllViews()
            if (cur != Storage.root && cur.parentFile != null) list.addView(row(a, "back", L.t("Subir una carpeta", "Up one folder")) { cur = cur.parentFile!!; paint() })
            val dirs = (cur.listFiles() ?: emptyArray()).filter { it.isDirectory && (Prefs.hidden || !it.name.startsWith(".")) }.sortedBy { it.name.lowercase() }
            for (d in dirs) list.addView(row(a, "folderfill", d.name) { cur = d; paint() })
            if (dirs.isEmpty()) list.addView(a.label(L.t("No hay más carpetas aquí", "No more folders here"), 13f, Pal.sub).apply { setPadding(12.dp, 14.dp, 12.dp, 14.dp) })
        }
        for ((n, f) in listOf(L.t("Inicio", "Storage") to Storage.root, "Download" to File(Storage.root, "Download"), "Documents" to File(Storage.root, "Documents"), "DCIM" to File(Storage.root, "DCIM"), "Pictures" to File(Storage.root, "Pictures")) + Favs.list().filter { it.isDirectory }.map { it.name to it })
            if (f.isDirectory) quick.addView(a.label(n, 13f, Pal.text, true, 1).apply { setPadding(12.dp, 7.dp, 12.dp, 7.dp); background = ripple(round(Pal.bg, 14f), 14f); setOnClickListener { cur = f; paint() } }, lp(WRAP, WRAP).m(r = 6.dp))
        paint()
        Dlg(a).title(title).add(box)
            .btn(L.t("Nueva carpeta", "New folder"), Pal.sub, close = false) {
                a.askName(L.t("Nueva carpeta", "New folder"), "", L.t("Crear", "Create"), false) { n -> val d = Ops.unique(cur, n.trim().ifEmpty { L.t("Carpeta", "Folder") }); if (d.mkdirs()) { cur = d; paint() } }
            }
            .btn(L.t("Elegir aquí", "Choose here")) { done(cur) }
            .show()
    }

    private fun row(a: MainActivity, icon: String, text: String, go: () -> Unit) = a.hbox().apply {
        setPadding(10.dp, 11.dp, 10.dp, 11.dp); background = ripple(null, 12f); gravity = Gravity.CENTER_VERTICAL
        addView(ImageView(a).apply { setImageDrawable(Ic(icon, if (icon == "back") Pal.sub else Kind.FOLDER.color)) }, lp(22.dp, 22.dp).m(r = 12.dp))
        addView(a.label(text, 14.5f, Pal.text, lines = 1), lp(0, WRAP, 1f))
        setOnClickListener { go() }
    }
}

/** Acceso directo en la pantalla de inicio del teléfono */
object HomeShortcut {
    fun add(a: MainActivity, f: File) {
        val sm = a.getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) { a.toast(L.t("Tu pantalla de inicio no permite accesos directos", "Your home screen doesn't allow shortcuts")); return }
        Ops.io.execute {
            val bm = icon(a, f)
            val i = Intent(a, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("openPath", f.absolutePath).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val info = ShortcutInfo.Builder(a, "f_" + f.absolutePath.hashCode()).setShortLabel(f.name.take(24)).setLongLabel(f.name).setIcon(Icon.createWithAdaptiveBitmap(bm)).setIntent(i).build()
            Ops.main.post { try { sm.requestPinShortcut(info, null) } catch (e: Exception) { a.toast(L.t("No se pudo: ", "Couldn't: ") + (e.message ?: "")) } }
        }
    }

    /** Ícono: la foto misma, el ícono de la app (APK) o el dibujo del tipo de archivo */
    private fun icon(a: MainActivity, f: File): Bitmap {
        val size = 216; val bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888); val c = Canvas(bm)
        val kind = if (f.isDirectory) Kind.FOLDER else kindOf(f.name, false)
        try {
            if (kind == Kind.IMAGE) {
                val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)?.let { src ->
                    val s = minOf(src.width, src.height); val cut = Bitmap.createBitmap(src, (src.width - s) / 2, (src.height - s) / 2, s, s)
                    c.drawBitmap(Bitmap.createScaledBitmap(cut, size, size, true), 0f, 0f, null); return bm
                }
            }
            if (kind == Kind.APK && f.name.endsWith(".apk", true)) {
                a.packageManager.getPackageArchiveInfo(f.absolutePath, 0)?.applicationInfo?.let { ai ->
                    ai.sourceDir = f.absolutePath; ai.publicSourceDir = f.absolutePath
                    val d = ai.loadIcon(a.packageManager); c.drawColor(Color.WHITE); d.setBounds(36, 36, size - 36, size - 36); d.draw(c); return bm
                }
            }
        } catch (_: Throwable) {}
        c.drawColor(Color.WHITE)
        val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = kind.color and 0x00FFFFFF or 0x2A000000 }
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bg)
        Ic(kind.icon, kind.color, 1.6f).apply { setBounds(62, 62, size - 62, size - 62); draw(c) }
        return bm
    }
}

/** Abrir un archivo como lo haría Best Files (visor, instalar, otra app) */
fun Open.smart(a: MainActivity, f: File) {
    if (f.isDirectory) { a.push(FilesScreen(a, Mode.Folder(f))); return }
    when (kindOf(f.name, false)) {
        Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.TEXT -> ViewerActivity.open(a, f)
        Kind.DOC, Kind.BOOK -> if (DocView.canOpen(f.name)) ViewerActivity.open(a, f) else Open.with(a, f)
        Kind.APK -> PhoneInstall.install(a, f)
        else -> Open.with(a, f)
    }
}

/** "Abrir como": elegir el tipo cuando el archivo no tiene la extensión correcta */
fun Open.asType(a: MainActivity, f: File) {
    val types = listOf(Triple("text", L.t("Texto", "Text"), "text/plain"), Triple("image", L.t("Imagen", "Image"), "image/*"), Triple("audio", L.t("Audio", "Audio"), "audio/*"),
        Triple("video", L.t("Video", "Video"), "video/*"), Triple("pdf", "PDF", "application/pdf"), Triple("file", L.t("Otro", "Other"), "*/*"))
    val d = Dlg(a).title(L.t("Abrir como", "Open as"))
    for ((ic, n, mime) in types) d.option(ic, n) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(a, f), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { a.startActivity(Intent.createChooser(i, L.t("Abrir como ", "Open as ") + n).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(a, OpenActivity::class.java)))) } catch (_: Exception) { a.toast(L.t("Ninguna app lo puede abrir", "No app can open it")) }
    }
    d.btn(L.t("Cerrar", "Close"), Pal.sub).show()
}

/** Buscar el nombre del archivo en internet */
fun Open.webSearch(a: MainActivity, name: String) {
    val q = name.substringBeforeLast('.').replace(Regex("[_\\-]+"), " ")
    try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))) } catch (_: Exception) {}
}

/** Fijar archivos arriba de la lista (aparecen primero) */
object Pins {
    fun all(): Set<String> = Prefs.sp.getStringSet("pins", emptySet()) ?: emptySet()
    fun has(f: File) = f.absolutePath in all()
    fun toggle(fs: List<File>) { val s = all().toMutableSet(); val on = fs.all { it.absolutePath in s }; fs.forEach { if (on) s.remove(it.absolutePath) else s.add(it.absolutePath) }; Prefs.sp.edit().putStringSet("pins", s).apply() }
}
