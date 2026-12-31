package com.luisell.bestfiles

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import java.io.File

/**
 * Ordenar descargas solo: cada archivo nuevo en Download va a su carpeta según su tipo.
 * Funciona con el mismo vigilante de fondo que los archivos temporales.
 */
object Sorter {
    class Rule(val key: String, val icon: String, val color: Int, val kinds: Set<Kind>, val dest: String) {
        val title get() = when (key) {
            "doc" -> L.t("Documentos (PDF, Word, Excel...)", "Documents (PDF, Word, Excel...)"); "img" -> L.t("Fotos e imágenes", "Photos and images")
            "vid" -> L.t("Videos", "Videos"); "aud" -> L.t("Música y audios", "Music and audio"); "apk" -> L.t("Apps (APK)", "Apps (APK)")
            "zip" -> L.t("Comprimidos (ZIP, RAR...)", "Archives (ZIP, RAR...)"); else -> L.t("Libros (EPUB)", "Books (EPUB)")
        }
        var on: Boolean get() = Prefs.sp.getBoolean("dl_$key", true); set(v) { Prefs.sp.edit().putBoolean("dl_$key", v).apply() }
    }

    val rules = listOf(
        Rule("doc", "doc", 0xFF3D7BFF.toInt(), setOf(Kind.PDF, Kind.DOC, Kind.TEXT), "Documents"),
        Rule("img", "image", 0xFF22B07D.toInt(), setOf(Kind.IMAGE), "Pictures/Descargas"),
        Rule("vid", "video", 0xFFE5484D.toInt(), setOf(Kind.VIDEO), "Movies/Descargas"),
        Rule("aud", "audio", 0xFF9B5CF6.toInt(), setOf(Kind.AUDIO), "Music/Descargas"),
        Rule("apk", "apk", 0xFF16A34A.toInt(), setOf(Kind.APK), "Download/APKs"),
        Rule("zip", "zip", 0xFFF97316.toInt(), setOf(Kind.ZIP), "Download/Comprimidos"),
        Rule("book", "book", 0xFFD97706.toInt(), setOf(Kind.BOOK), "Documents/Libros"),
    )

    var on: Boolean
        get() = Prefs.sp.getBoolean("dl_on", false)
        set(v) { Prefs.sp.edit().putBoolean("dl_on", v).apply(); if (v && Prefs.sp.getLong("dl_since", 0L) == 0L) Prefs.sp.edit().putLong("dl_since", System.currentTimeMillis()).apply() }

    val downloads get() = File(Storage.root, "Download")
    private val partial = Regex("\\.(crdownload|part|partial|tmp|download|opdownload|aria2|!ut)$|^\\.pending-|^\\.trashed-", RegexOption.IGNORE_CASE)

    fun ruleFor(f: File): Rule? { val k = kindOf(f.name, false); return rules.firstOrNull { k in it.kinds && it.on } }

    /** Archivos de Download que se pueden ordenar (solo los de arriba, no las subcarpetas) */
    fun pending(onlyNew: Boolean): List<Pair<File, Rule>> {
        val since = Prefs.sp.getLong("dl_since", System.currentTimeMillis())
        val now = System.currentTimeMillis()
        return (downloads.listFiles() ?: emptyArray()).filter { f ->
            f.isFile && !f.name.startsWith(".") && !partial.containsMatchIn(f.name) && f.length() > 0 &&
                now - f.lastModified() > 4000 && (!onlyNew || f.lastModified() >= since - 60_000)
        }.mapNotNull { f -> ruleFor(f)?.let { f to it } }
    }

    /** Mueve los archivos; devuelve los movidos (origen, destino) */
    @Synchronized fun sort(c: Context, items: List<Pair<File, Rule>>): List<Pair<File, File>> {
        val moved = ArrayList<Pair<File, File>>()
        for ((f, r) in items) {
            if (!f.exists()) continue
            val dir = File(Storage.root, r.dest).apply { mkdirs() }
            val d = Ops.unique(dir, f.name)
            if (f.renameTo(d)) moved.add(f to d)
        }
        if (moved.isNotEmpty()) {
            FastDl.moved(moved)   // las descargas rápidas siguen sabiendo dónde quedó su archivo
            Ops.scan(c, moved.flatMap { listOf(it.first, it.second) })
            History.add(History.MOVE, moved, L.t("Descargas ordenadas", "Downloads sorted"))
        }
        return moved
    }

    /** Lo llama el vigilante de fondo cuando algo cambia */
    fun auto(c: Context): List<Pair<File, File>> {
        if (!on) return emptyList()
        val moved = sort(c, pending(true))
        if (moved.isEmpty() || DlNotify.on) return moved   // con "avisar descargas" el aviso lo da DlNotify
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("sorted", L.t("Descargas ordenadas", "Sorted downloads"), NotificationManager.IMPORTANCE_LOW))
        val text = moved.joinToString("\n") { (f, d) -> f.name + "  →  " + d.parentFile!!.absolutePath.removePrefix(Storage.root.absolutePath + "/") }
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, "sorted") else @Suppress("DEPRECATION") Notification.Builder(c))
            .setSmallIcon(R.drawable.ic_note).setContentTitle(if (moved.size == 1) L.t("Descarga ordenada", "Download sorted") else L.t("${moved.size} descargas ordenadas", "${moved.size} downloads sorted"))
            .setContentText(text.lineSequence().first()).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).build()
        try { nm.notify(7810, n) } catch (_: Exception) {}
        return moved
    }
}

// =================== PANTALLA: ORDENAR DESCARGAS ===================
class SorterScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 40.dp) }
    private val now = a.label("", 15f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(16.dp, 15.dp, 16.dp, 15.dp) }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Ordenar descargas", "Sort downloads"), 20f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        val main = a.hbox().apply { background = round(Pal.card, 20f); setPadding(18.dp, 16.dp, 12.dp, 16.dp) }
        val mt = a.vbox()
        mt.addView(a.label(L.t("Ordenar solo", "Sort automatically"), 16f, Pal.text, true), lp(MATCH, WRAP))
        mt.addView(a.label(L.t("Cada archivo que descargues se mueve a su carpeta. Te aviso con una notificación.", "Every file you download moves to its folder. You get a notification."), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 3.dp))
        main.addView(mt, lp(0, WRAP, 1f))
        main.addView(sw(Sorter.on) { v -> Sorter.on = v; TempMedia.stop(a); TempMedia.start(a); if (v && android.os.Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 81) })
        col.addView(main, lp(MATCH, WRAP).m(t = 4.dp))

        col.addView(a.label(L.t("A dónde va cada tipo", "Where each type goes"), 14.5f, Pal.text, true), lp(MATCH, WRAP).m(t = 22.dp, b = 10.dp))
        val box = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        for (r in Sorter.rules) {
            val row = a.hbox().apply { setPadding(12.dp, 9.dp, 10.dp, 9.dp) }
            val ic = FrameLayout(a).apply { background = round(r.color and 0x00FFFFFF or 0x24000000, 12f) }
            ic.addView(ImageView(a).apply { setImageDrawable(Ic(r.icon, r.color)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
            row.addView(ic, lp(38.dp, 38.dp).m(r = 12.dp))
            val tc = a.vbox()
            tc.addView(a.label(r.title, 14.5f, Pal.text, lines = 1), lp(MATCH, WRAP))
            tc.addView(a.label("→  " + r.dest, 12f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 2.dp))
            row.addView(tc, lp(0, WRAP, 1f))
            row.addView(sw(r.on) { r.on = it; paintNow() })
            box.addView(row, lp(MATCH, WRAP))
        }
        col.addView(box, lp(MATCH, WRAP))

        now.background = ripple(round(Pal.accent, 18f), 18f); now.elevation = 4f.dp
        now.setOnClickListener { sortNow() }
        col.addView(now, lp(MATCH, WRAP).m(t = 20.dp))
        col.addView(a.label(L.t("Si el navegador muestra una descarga como \"borrada\", es porque ya se movió: búscala en su carpeta nueva. En Historial puedes deshacerlo.", "If the browser shows a download as \"deleted\", it was moved: find it in its new folder. You can undo it in History."), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 12.dp))
        paintNow()
        for (i in 0 until col.childCount) col.getChildAt(i).popIn(40L * i, 16f)
    }

    private fun sw(on: Boolean, cb: (Boolean) -> Unit) = android.widget.Switch(a).apply {
        isChecked = on
        thumbTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, if (Pal.dark) 0xFFB0B6C2.toInt() else Color.WHITE))
        trackTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accentSoft or 0x66000000, Pal.line))
        setOnCheckedChangeListener { _, c -> cb(c) }
    }

    private fun paintNow() {
        Ops.io.execute {
            val n = Sorter.pending(false).size
            Ops.main.post {
                now.text = if (n == 0) L.t("Download ya está ordenada", "Download is already tidy") else L.t("Ordenar ahora ($n archivos)", "Sort now ($n files)")
                now.isEnabled = n > 0; now.alpha = if (n > 0) 1f else 0.6f
            }
        }
    }

    private fun sortNow() {
        val items = Sorter.pending(false)
        if (items.isEmpty()) return
        val sum = Sorter.rules.mapNotNull { r -> items.count { it.second == r }.takeIf { it > 0 }?.let { "$it → ${r.dest}" } }.joinToString("\n")
        Dlg(a).title(L.t("¿Ordenar ${items.size} archivos?", "Sort ${items.size} files?")).message(sum)
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Ordenar", "Sort")) {
                var moved: List<Pair<File, File>> = emptyList()
                Ops.run(a, L.t("Ordenando", "Sorting"), { _ -> moved = Sorter.sort(a, items) }) {
                    paintNow()
                    Snack.show(view, L.t("Se movieron ${moved.size} archivos", "${moved.size} files moved"), L.t("Deshacer", "Undo")) { History.undoLast(a) { paintNow() } }
                }
            }.show()
    }
}
