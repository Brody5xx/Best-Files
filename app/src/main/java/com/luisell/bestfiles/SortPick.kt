package com.luisell.bestfiles

import android.app.Activity

/** "Ordenar por" igual en todas las secciones; cada sección recuerda su orden */
object SortPick {
    class Opt(val icon: String, val es: String, val en: String, val descFirst: Boolean = false)

    fun by(key: String, def: Int = 0) = Prefs.sp.getInt("sort_$key", def)
    fun desc(key: String, def: Boolean = false) = Prefs.sp.getBoolean("sortd_$key", def)

    /** Ordena la lista con la opción elegida (cada opción da un comparador "de menor a mayor") */
    fun <T> sort(key: String, list: List<T>, cmps: List<Comparator<T>>, def: Int = 0, defDesc: Boolean = false): List<T> {
        val c = cmps.getOrElse(by(key, def)) { cmps[0] }
        return list.sortedWith(if (desc(key, defDesc)) c.reversed() else c)
    }

    fun show(a: Activity, key: String, opts: List<Opt>, def: Int = 0, defDesc: Boolean = false, changed: () -> Unit) {
        val d = Dlg(a).title(L.t("Ordenar por", "Sort by"))
        val cur = by(key, def)
        opts.forEachIndexed { i, o ->
            d.option(o.icon, L.t(o.es, o.en), selected = cur == i) {
                // al cambiar de opción, cada una empieza en su orden más útil (fecha y tamaño: lo más nuevo/grande primero)
                if (i != cur) Prefs.sp.edit().putInt("sort_$key", i).putBoolean("sortd_$key", o.descFirst).apply()
                changed()
            }
        }
        val order = a.checkRow(L.t("Al revés", "Reverse"), desc(key, defDesc))
        order.setOnCheckedChangeListener { _, c -> Prefs.sp.edit().putBoolean("sortd_$key", c).apply(); changed() }
        d.add(order, lp(MATCH, WRAP).m(t = 8.dp))
        d.btn(L.t("Listo", "Done")).show()
    }

    val NAME = Opt("text", "Nombre", "Name")
    val DATE = Opt("clock", "Fecha", "Date", true)
    val SIZE = Opt("sort", "Tamaño", "Size", true)
    val TYPE = Opt("file", "Tipo", "Type")
}
