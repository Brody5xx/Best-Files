package com.luisell.bestfiles

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Historial: lo que hiciste con tus archivos (mover, copiar, renombrar, borrar) y la opción de deshacerlo.
 * Guarda las últimas 300 acciones.
 */
object History {
    const val MOVE = "move"; const val COPY = "copy"; const val RENAME = "rename"; const val TRASH = "trash"

    // pairs: (de dónde, a dónde). En TRASH: (ruta original, id en la papelera)
    class Rec(val id: Long, val type: String, val time: Long, val label: String, val pairs: List<Pair<String, String>>, var undone: Boolean) {
        fun json(): JSONObject = JSONObject().put("id", id).put("ty", type).put("ti", time).put("la", label).put("u", undone)
            .put("p", JSONArray().apply { pairs.forEach { put(JSONArray().put(it.first).put(it.second)) } })
        companion object {
            fun of(j: JSONObject): Rec { val a = j.optJSONArray("p") ?: JSONArray()
                return Rec(j.optLong("id"), j.optString("ty"), j.optLong("ti"), j.optString("la"), (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }, j.optBoolean("u")) }
        }
    }

    private var file: File? = null
    fun init(c: android.content.Context) { file = File(c.filesDir, "historial.json") }

    @Synchronized fun all(): List<Rec> = try { val a = JSONArray(file?.readText() ?: "[]"); (0 until a.length()).map { Rec.of(a.getJSONObject(it)) } } catch (_: Exception) { emptyList() }
    @Synchronized private fun save(l: List<Rec>) { try { file?.writeText(JSONArray().apply { l.takeLast(300).forEach { put(it.json()) } }.toString()) } catch (_: Exception) {} }

    @Synchronized fun add(type: String, pairs: List<Pair<File, File>>, label: String = "") {
        if (pairs.isEmpty() || file == null) return
        save(all() + Rec(System.currentTimeMillis(), type, System.currentTimeMillis(), label, pairs.take(1000).map { it.first.absolutePath to it.second.absolutePath }, false))
    }
    @Synchronized fun addTrash(entries: List<Trash.Entry>, label: String = "") {
        if (entries.isEmpty() || file == null) return
        save(all() + Rec(System.currentTimeMillis(), TRASH, System.currentTimeMillis(), label, entries.take(1000).map { it.orig to it.id }, false))
    }
    @Synchronized private fun mark(id: Long) = save(all().map { if (it.id == id) it.apply { undone = true } else it })
    fun clear() = save(emptyList())

    /** ¿Todavía se puede deshacer? */
    fun canUndo(r: Rec): Boolean = !r.undone && when (r.type) {
        TRASH -> { val ids = r.pairs.map { it.second }.toSet(); Trash.load().any { it.id in ids } }
        COPY -> r.pairs.any { File(it.second).exists() }
        else -> r.pairs.any { File(it.second).exists() && !File(it.first).exists() }
    }

    fun undo(a: MainActivity, r: Rec, done: () -> Unit) {
        val changed = ArrayList<File>()
        Ops.run(a, L.t("Deshaciendo", "Undoing"), { job ->
            when (r.type) {
                TRASH -> { val ids = r.pairs.map { it.second }.toSet(); changed += Trash.restore(Trash.load().filter { it.id in ids }, job) }
                COPY -> { val copies = r.pairs.map { File(it.second) }.filter { it.exists() }; changed += copies; Trash.put(copies, job) }
                else -> for ((from, to) in r.pairs.reversed()) {
                    job.check()
                    val f = File(from); val t = File(to)
                    if (!t.exists() || f.exists()) continue
                    f.parentFile?.mkdirs()
                    if (!t.renameTo(f)) { val moved = Ops.move(listOf(t), f.parentFile!!, job).firstOrNull(); if (moved != null && moved.name != f.name) moved.renameTo(f) }
                    Tags.move(t.absolutePath, f.absolutePath)
                    changed += t; changed += f
                }
            }
        }) { err ->
            Ops.scan(a, changed)
            if (err == null) mark(r.id)
            done()
        }
    }

    fun undoLast(a: MainActivity, done: () -> Unit) { all().lastOrNull { canUndo(it) }?.let { undo(a, it, done) } }

    fun describe(r: Rec): String {
        val n = r.pairs.size
        val first = File(r.pairs.firstOrNull()?.first ?: "").name
        val what = if (n == 1) first else L.t("$n archivos", "$n files")
        val dests = r.pairs.map { File(it.second).parent ?: "" }.toSet()
        val dest = if (dests.size > 1) L.t("varias carpetas", "several folders") else File(r.pairs.firstOrNull()?.second ?: "").parentFile?.absolutePath?.removePrefix(Storage.root.absolutePath)?.trimStart('/')?.ifEmpty { L.t("Almacenamiento", "Storage") } ?: ""
        return when (r.type) {
            MOVE -> L.t("Movido: ", "Moved: ") + what + "  →  " + dest
            COPY -> L.t("Copiado: ", "Copied: ") + what + "  →  " + dest
            RENAME -> if (n == 1) L.t("Renombrado: ", "Renamed: ") + first + "  →  " + File(r.pairs[0].second).name else L.t("Renombrados: ", "Renamed: ") + what
            else -> L.t("Borrado: ", "Deleted: ") + what
        }
    }
}

// =================== PANTALLA: HISTORIAL ===================
class HistoryScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 40.dp) }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Historial", "History"), 20f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("more") { v -> PopMenu.show(v, listOf(PopMenu.Item("trash", L.t("Borrar el historial", "Clear history")) { History.clear(); paint() })) })
        outer.addView(bar, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        paint()
    }

    private fun paint() {
        col.removeAllViews()
        val l = History.all().reversed()
        if (l.isEmpty()) { col.addView(a.label(L.t("Todavía no hay nada. Aquí aparece lo que muevas, copies, renombres o borres, para que puedas deshacerlo.", "Nothing yet. What you move, copy, rename or delete shows up here, so you can undo it."), 14f, Pal.sub).apply { gravity = Gravity.CENTER; setPadding(20.dp, 60.dp, 20.dp, 0) }, lp(MATCH, WRAP)); return }
        var day = ""
        for ((i, r) in l.withIndex()) {
            val d = java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL).format(java.util.Date(r.time)).replaceFirstChar { it.uppercase() }
            if (d != day) { day = d; col.addView(a.label(d, 13.5f, Pal.sub, true), lp(MATCH, WRAP).m(t = if (i == 0) 6.dp else 18.dp, b = 8.dp)) }
            val (icon, color) = when (r.type) { History.MOVE -> "move" to 0xFF3D7BFF.toInt(); History.COPY -> "copy" to 0xFF22B07D.toInt(); History.RENAME -> "edit" to 0xFFF97316.toInt(); else -> "trash" to Pal.danger }
            val row = a.vbox().apply { background = round(Pal.card, 18f); setPadding(12.dp, 10.dp, 8.dp, 10.dp) }
            val top = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
            val ic = FrameLayout(a).apply { background = round(color and 0x00FFFFFF or 0x24000000, 12f) }
            ic.addView(ImageView(a).apply { setImageDrawable(Ic(icon, color)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
            top.addView(ic, lp(38.dp, 38.dp).m(r = 12.dp))
            val tc = a.vbox()
            tc.addView(a.label(History.describe(r), 14f, if (r.undone) Pal.sub else Pal.text, true, 2), lp(MATCH, WRAP))
            tc.addView(a.label(java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(r.time)) + (if (r.label.isNotEmpty()) "  ·  " + r.label else ""), 12f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 2.dp))
            top.addView(tc, lp(0, WRAP, 1f))
            val can = History.canUndo(r)
            top.addView(a.label(if (r.undone) L.t("Deshecho", "Undone") else L.t("Deshacer", "Undo"), 13.5f, if (can) Pal.accent else Pal.sub, true).apply {
                setPadding(12.dp, 8.dp, 12.dp, 8.dp)
                if (can) { background = ripple(round(Pal.accentSoft, 14f), 14f); setOnClickListener { History.undo(a, r) { paint(); Snack.show(view, L.t("Listo, deshecho", "Done, undone")) } } }
            })
            row.addView(top, lp(MATCH, WRAP))
            // ver los archivos
            if (r.pairs.size > 1) {
                val list = a.vbox().apply { visibility = View.GONE; setPadding(50.dp, 6.dp, 6.dp, 2.dp) }
                for (p in r.pairs.take(30)) list.addView(a.label("• " + File(p.first).name, 12.5f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 2.dp))
                if (r.pairs.size > 30) list.addView(a.label(L.t("y ${r.pairs.size - 30} más", "and ${r.pairs.size - 30} more"), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 2.dp))
                row.addView(list, lp(MATCH, WRAP))
                top.setOnClickListener { list.visibility = if (list.visibility == View.GONE) View.VISIBLE else View.GONE }
            }
            col.addView(row, lp(MATCH, WRAP).m(b = 8.dp))
            if (i < 15) row.popIn(30L * i, 14f)
        }
    }

    override fun resume() = paint()
}
