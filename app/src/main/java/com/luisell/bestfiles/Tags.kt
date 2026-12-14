package com.luisell.bestfiles

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import org.json.JSONObject
import java.io.File

/** Etiquetas de color y notas para carpetas y archivos */
object Tags {
    val COLORS = intArrayOf(0xFFE5484D.toInt(), 0xFFF97316.toInt(), 0xFFF5B400.toInt(), 0xFF22B07D.toInt(), 0xFF3D7BFF.toInt(), 0xFF8B5CF6.toInt())
    val NAMES get() = listOf(L.t("Rojo", "Red"), L.t("Naranja", "Orange"), L.t("Amarillo", "Yellow"), L.t("Verde", "Green"), L.t("Azul", "Blue"), L.t("Morado", "Purple"))

    class Tag(val color: Int, val note: String)  // color: -1 = sin color

    private var cache: MutableMap<String, Tag>? = null

    private fun load(): MutableMap<String, Tag> {
        cache?.let { return it }
        val m = HashMap<String, Tag>()
        try { val o = JSONObject(Prefs.sp.getString("tags", "{}")); o.keys().forEach { k -> val t = o.getJSONObject(k); m[k] = Tag(t.optInt("c", -1), t.optString("n")) } } catch (_: Exception) {}
        cache = m; return m
    }
    private fun save() {
        val o = JSONObject(); load().forEach { (k, t) -> o.put(k, JSONObject().put("c", t.color).put("n", t.note)) }
        Prefs.sp.edit().putString("tags", o.toString()).apply()
    }

    fun get(path: String): Tag? = load()[path]
    fun all(): Map<String, Tag> = load()
    fun set(path: String, color: Int, note: String) {
        if (color < 0 && note.isBlank()) load().remove(path) else load()[path] = Tag(color, note.trim())
        save()
    }
    fun move(old: String, new: String) { val m = load(); m.remove(old)?.let { m[new] = it; save() } }

    fun dot(color: Int, size: Int = 10) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(COLORS.getOrElse(color) { Color.GRAY }); setSize(size.dp, size.dp) }

    /** Ventana para poner color y nota */
    fun edit(a: MainActivity, files: List<File>, done: () -> Unit) {
        val first = get(files[0].absolutePath)
        var color = first?.color ?: -1
        val row = a.hbox().apply { gravity = Gravity.CENTER }
        val note = a.inputField(if (files.size == 1) first?.note ?: "" else "", L.t("Nota (opcional)", "Note (optional)")).apply {
            setSingleLine(false); maxLines = 4; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        fun paint() {
            for (i in 0 until row.childCount) {
                val v = row.getChildAt(i) as FrameLayout
                val c = i - 1
                v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (c < 0) Pal.card2 else COLORS[c]); if (c == color) setStroke(3.dp, Pal.text) }
                (v.getChildAt(0) as ImageView).setImageDrawable(if (c == color) Ic("check", if (c < 0) Pal.text else Color.WHITE, 2.6f) else if (c < 0) Ic("close", Pal.sub, 2f) else null)
            }
        }
        for (c in -1 until COLORS.size) {
            val v = FrameLayout(a).apply { setOnClickListener { color = c; paint() } }.press(0.85f)
            v.addView(ImageView(a), FrameLayout.LayoutParams(18.dp, 18.dp, Gravity.CENTER))
            row.addView(v, lp(36.dp, 36.dp).m(l = 4.dp, r = 4.dp))
        }
        paint()
        Dlg(a).title(L.t("Etiqueta y nota", "Tag and note")).message(if (files.size == 1) files[0].name else fmtItems(files.size))
            .add(row, lp(MATCH, WRAP).m(t = 6.dp, b = 6.dp)).add(note, lp(MATCH, WRAP).m(t = 10.dp))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Guardar", "Save")) {
                for (f in files) { val keepNote = if (files.size == 1 || note.text.isNotBlank()) note.text.toString() else get(f.absolutePath)?.note ?: ""; set(f.absolutePath, color, keepNote) }
                done()
            }.show()
    }

    /** Lista de todo lo etiquetado */
    fun items(): List<FItem> = all().entries.map { (p, t) -> Triple(File(p), t, p) }.filter { it.first.exists() }
        .sortedWith(compareBy<Triple<File, Tag, String>> { if (it.second.color < 0) 99 else it.second.color }.thenBy { it.first.name.lowercase() })
        .map { FItem(it.first) }
}
