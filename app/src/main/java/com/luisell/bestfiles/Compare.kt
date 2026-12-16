package com.luisell.bestfiles

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.security.MessageDigest

/**
 * Comparar dos carpetas (con todo lo de adentro):
 *  - Solo en A / Solo en B: lo que le falta a la otra.
 *  - Diferentes: mismo nombre, pero cambió (tamaño o contenido).
 *  - Iguales.
 * Con un toque se copia lo que falta a la otra carpeta.
 */
object Compare {
    enum class Kind { ONLY_A, ONLY_B, DIFF, SAME }
    class Row(val rel: String, val a: File?, val b: File?, val kind: Kind)

    private fun walk(root: File, job: Job): Map<String, File> {
        val out = HashMap<String, File>()
        val base = root.absolutePath.length + 1
        val st = ArrayDeque<File>(); st.add(root)
        while (st.isNotEmpty()) {
            job.check()
            for (f in st.removeLast().listFiles() ?: continue) {
                if (f.name == ".nomedia" || f.name == ".thumbnails") continue
                if (f.isDirectory) st.add(f) else out[f.absolutePath.substring(base)] = f
            }
        }
        return out
    }

    /** Huella del contenido (para saber si dos archivos del mismo tamaño son iguales de verdad) */
    private fun quickHash(f: File): String = MessageDigest.getInstance("MD5").run {
        f.inputStream().use { s ->
            val buf = ByteArray(65536)
            if (f.length() <= 8L * 1024 * 1024) { while (true) { val n = s.read(buf); if (n < 0) break; update(buf, 0, n) } }
            else { // archivos grandes: principio, medio y final
                for (pos in listOf(0L, f.length() / 2, f.length() - 65536)) { s.channel.position(pos); val n = s.read(buf); if (n > 0) update(buf, 0, n) }
            }
        }
        digest().joinToString("") { "%02x".format(it) }
    }

    fun run(a: File, b: File, job: Job): List<Row> {
        job.current = a.name
        val ma = walk(a, job); job.current = b.name
        val mb = walk(b, job)
        val rows = ArrayList<Row>()
        val both = ma.keys intersect mb.keys
        job.total = both.size.toLong()
        for (k in ma.keys - mb.keys) rows += Row(k, ma[k], null, Kind.ONLY_A)
        for (k in mb.keys - ma.keys) rows += Row(k, null, mb[k], Kind.ONLY_B)
        for (k in both) {
            job.check()
            val fa = ma[k]!!; val fb = mb[k]!!
            val same = fa.length() == fb.length() && (kotlin.math.abs(fa.lastModified() - fb.lastModified()) < 2000 || try { quickHash(fa) == quickHash(fb) } catch (_: Exception) { false })
            rows += Row(k, fa, fb, if (same) Kind.SAME else Kind.DIFF)
            job.done++
        }
        return rows.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.rel })
    }

    /** Elegir las dos carpetas y comparar */
    fun start(a: MainActivity) {
        FolderPicker.pick(a, L.t("Primera carpeta (A)", "First folder (A)"), Storage.root) { x ->
            FolderPicker.pick(a, L.t("Segunda carpeta (B)", "Second folder (B)"), x.parentFile ?: Storage.root) { y ->
                if (x.absolutePath == y.absolutePath) a.toast(L.t("Escogiste la misma carpeta dos veces", "You picked the same folder twice"))
                else a.push(CompareScreen(a, x, y))
            }
        }
    }
}

class CompareScreen(a: MainActivity, private val A: File, private val B: File) : Screen(a) {
    override val view = FrameLayout(a)
    private var rows: List<Compare.Row> = emptyList()
    private var tab = Compare.Kind.ONLY_A
    private val chips = a.hbox()
    private val list = RecyclerView(a)
    private val action = a.label("", 15f, android.graphics.Color.WHITE, true)
    private val empty = a.label("", 15f, Pal.sub).apply { gravity = Gravity.CENTER; visibility = View.GONE }
    private val sum = a.label("", 12.5f, Pal.sub)

    init {
        view.setBackgroundColor(Pal.bg)
        val col = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 10.dp, 6.dp); minimumHeight = 60.dp; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox(); tc.addView(a.label(L.t("Comparar carpetas", "Compare folders"), 19f, Pal.text, true, 1)); tc.addView(sum)
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("refresh") { load() })
        bar.addView(a.iconBtn("dual") { a.push(DualScreen(a, A, B)) })
        col.addView(bar, lp(MATCH, WRAP))
        // A y B
        fun side(letter: String, f: File, color: Int) = a.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL; background = round(Pal.card, 16f); setPadding(12.dp, 10.dp, 12.dp, 10.dp)
            addView(a.label(letter, 15f, android.graphics.Color.WHITE, true).apply { gravity = Gravity.CENTER; background = round(color, 12f) }, lp(28.dp, 28.dp).m(r = 10.dp))
            val c = a.vbox(); c.addView(a.label(f.name, 14.5f, Pal.text, true, 1)); c.addView(a.label(f.absolutePath.removePrefix(Storage.root.absolutePath).ifEmpty { "/" }, 11.5f, Pal.sub, lines = 1))
            addView(c, lp(0, WRAP, 1f))
        }
        col.addView(side("A", A, 0xFF3D7BFF.toInt()), lp(MATCH, WRAP).m(14.dp, 2.dp, 14.dp, 6.dp))
        col.addView(side("B", B, 0xFFF97316.toInt()), lp(MATCH, WRAP).m(14.dp, 0, 14.dp, 8.dp))
        col.addView(android.widget.HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(chips.apply { setPadding(14.dp, 0, 14.dp, 0) }) }, lp(MATCH, WRAP).m(b = 6.dp))
        list.layoutManager = LinearLayoutManager(a); list.clipToPadding = false; list.setPadding(0, 0, 0, 110.dp)
        val box = FrameLayout(a); box.addView(list, FrameLayout.LayoutParams(MATCH, MATCH)); box.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
        col.addView(box, lp(MATCH, 0, 1f))
        view.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        action.apply { gravity = Gravity.CENTER; setPadding(20.dp, 16.dp, 20.dp, 16.dp); background = ripple(round(Pal.accent, 22f), 22f); elevation = 10f.dp; visibility = View.GONE; press() }
        view.addView(action, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(16.dp, 0, 16.dp, 18.dp) })
        load()
    }

    private fun load() {
        sum.text = L.t("Comparando...", "Comparing...")
        val res = ArrayList<Compare.Row>()
        Ops.run(a, L.t("Comparando carpetas", "Comparing folders"), { job -> res.addAll(Compare.run(A, B, job)) }) { err ->
            if (err != null) { if (err !is Cancelled) a.toast(err.message ?: "Error"); a.pop(); return@run }
            rows = res
            val c = rows.groupingBy { it.kind }.eachCount()
            sum.text = if ((c[Compare.Kind.ONLY_A] ?: 0) + (c[Compare.Kind.ONLY_B] ?: 0) + (c[Compare.Kind.DIFF] ?: 0) == 0) L.t("Las dos carpetas son iguales", "Both folders are the same")
                else L.t("${rows.size} archivos revisados", "${rows.size} files checked")
            if ((c[tab] ?: 0) == 0) tab = Compare.Kind.values().firstOrNull { (c[it] ?: 0) > 0 } ?: Compare.Kind.SAME
            paint()
        }
    }

    private fun title(k: Compare.Kind) = when (k) {
        Compare.Kind.ONLY_A -> L.t("Solo en A", "Only in A"); Compare.Kind.ONLY_B -> L.t("Solo en B", "Only in B")
        Compare.Kind.DIFF -> L.t("Diferentes", "Different"); Compare.Kind.SAME -> L.t("Iguales", "Same")
    }

    private fun paint() {
        chips.removeAllViews()
        val c = rows.groupingBy { it.kind }.eachCount()
        for (k in Compare.Kind.values()) {
            val on = k == tab
            chips.addView(a.label(title(k) + "  " + (c[k] ?: 0), 14f, if (on) android.graphics.Color.WHITE else Pal.text, true).apply {
                setPadding(16.dp, 10.dp, 16.dp, 10.dp); background = ripple(round(if (on) Pal.accent else Pal.card, 18f), 18f)
                setOnClickListener { tab = k; paint(); list.scheduleLayoutAnimation() }
            }, lp(WRAP, WRAP).m(r = 8.dp))
        }
        val shown = rows.filter { it.kind == tab }
        empty.text = when (tab) { Compare.Kind.ONLY_A -> L.t("A no tiene nada que le falte a B", "A has nothing that B is missing"); Compare.Kind.ONLY_B -> L.t("B no tiene nada que le falte a A", "B has nothing that A is missing"); Compare.Kind.DIFF -> L.t("No hay archivos diferentes", "No different files"); else -> L.t("No hay archivos iguales", "No identical files") }
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        list.adapter = Ad(shown)
        // botón de abajo según la pestaña
        val size = shown.sumOf { (it.a ?: it.b)?.length() ?: 0L }
        when {
            shown.isEmpty() || tab == Compare.Kind.SAME -> action.visibility = View.GONE
            tab == Compare.Kind.ONLY_A -> showAction(L.t("Copiar ${shown.size} a B", "Copy ${shown.size} to B") + "  ·  " + fmtSize(size)) { copy(shown.map { it.a!! to File(B, it.rel) }) }
            tab == Compare.Kind.ONLY_B -> showAction(L.t("Copiar ${shown.size} a A", "Copy ${shown.size} to A") + "  ·  " + fmtSize(size)) { copy(shown.map { it.b!! to File(A, it.rel) }) }
            else -> showAction(L.t("Dejar en las dos el más nuevo", "Keep the newest in both")) {
                Dlg(a).title(L.t("Usar el más nuevo", "Use the newest"))
                    .message(L.t("En cada archivo diferente, el más viejo se cambia por el más nuevo. El viejo va a la papelera, por si acaso.", "For each different file, the older one is replaced by the newer one. The old one goes to the trash, just in case."))
                    .btn(L.t("Cancelar", "Cancel"), Pal.sub).btn(L.t("Hacerlo", "Do it")) {
                        copy(shown.map { r -> if (r.a!!.lastModified() >= r.b!!.lastModified()) r.a to r.b else r.b to r.a }, replace = true)
                    }.show()
            }
        }
    }

    private fun showAction(t: String, go: () -> Unit) {
        action.text = t; action.setOnClickListener { go() }
        if (action.visibility != View.VISIBLE) { action.visibility = View.VISIBLE; action.translationY = 120f.dp; action.animate().translationY(0f).setDuration(280).setInterpolator(android.view.animation.OvershootInterpolator(1.2f)).start() }
    }

    /** Copia cada archivo a su mismo lugar en la otra carpeta (crea las subcarpetas que falten) */
    private fun copy(pairs: List<Pair<File, File>>, replace: Boolean = false) {
        var done = 0
        Ops.run(a, L.t("Copiando", "Copying"), { job ->
            job.total = pairs.sumOf { it.first.length() }
            if (replace) History.addTrash(Trash.put(pairs.map { it.second }.filter { it.exists() }, job), L.t("Comparar carpetas", "Compare folders"))
            for ((s, d) in pairs) {
                job.check(); job.current = s.name
                d.parentFile?.mkdirs()
                s.inputStream().use { i -> d.outputStream().use { o -> val buf = ByteArray(256 * 1024); while (true) { job.check(); val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); job.done += n } } }
                d.setLastModified(s.lastModified()); done++
            }
        }) { err ->
            Ops.scan(a, pairs.map { it.second })
            if (err != null && err !is Cancelled) a.toast(err.message ?: "Error")
            Snack.show(view, L.t("Listo: $done copiados", "Done: $done copied"))
            load()
        }
    }

    private inner class Ad(val items: List<Compare.Row>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(p: ViewGroup, t: Int): RecyclerView.ViewHolder {
            val r = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(16.dp, 10.dp, 14.dp, 10.dp); background = ripple(null, 14f); layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }
            val ic = FrameLayout(a).apply { tag = "ic" }
            ic.addView(ImageView(a).apply { tag = "i" }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
            r.addView(ic, lp(40.dp, 40.dp).m(r = 12.dp))
            val c = a.vbox()
            c.addView(a.label("", 14.5f, Pal.text, lines = 1).apply { tag = "n" })
            c.addView(a.label("", 12f, Pal.sub, lines = 1).apply { tag = "p" })
            c.addView(a.label("", 12f, Pal.sub, lines = 2).apply { tag = "s" })
            r.addView(c, lp(0, WRAP, 1f))
            return object : RecyclerView.ViewHolder(r) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            val r = items[i]; val v = h.itemView
            val f = r.a ?: r.b!!
            val k = kindOf(f.name, false)
            v.findViewWithTag<FrameLayout>("ic").background = round(k.color and 0x00FFFFFF or 0x24000000, 12f)
            v.findViewWithTag<ImageView>("i").setImageDrawable(Ic(k.icon, k.color))
            v.findViewWithTag<TextView>("n").text = f.name
            v.findViewWithTag<TextView>("p").text = r.rel.substringBeforeLast('/', "").let { if (it.isEmpty()) L.t("(en la carpeta principal)", "(in the main folder)") else "$it/" }
            v.findViewWithTag<TextView>("s").text = when (r.kind) {
                Compare.Kind.DIFF -> "A: ${fmtSize(r.a!!.length())} · ${fmtDate(r.a.lastModified())}\nB: ${fmtSize(r.b!!.length())} · ${fmtDate(r.b.lastModified())}" + if (r.a.lastModified() > r.b.lastModified()) L.t("  (A es más nuevo)", "  (A is newer)") else L.t("  (B es más nuevo)", "  (B is newer)")
                else -> fmtSize(f.length()) + "  ·  " + fmtDate(f.lastModified())
            }
            v.setOnClickListener { Open.smart(a, f) }
            v.setOnLongClickListener {
                val d = Dlg(a).title(f.name)
                d.option("eye", L.t("Abrir", "Open")) { Open.smart(a, f) }
                if (r.kind == Compare.Kind.DIFF) { d.option("eye", L.t("Abrir el de B", "Open B's")) { Open.smart(a, r.b!!) } }
                if (r.kind == Compare.Kind.ONLY_A) d.option("copy", L.t("Copiar a B", "Copy to B")) { copy(listOf(r.a!! to File(B, r.rel))) }
                if (r.kind == Compare.Kind.ONLY_B) d.option("copy", L.t("Copiar a A", "Copy to A")) { copy(listOf(r.b!! to File(A, r.rel))) }
                d.option("folder", L.t("Ir a la carpeta", "Go to folder")) { f.parentFile?.let { p -> a.push(FilesScreen(a, Mode.Folder(p))) } }
                d.btn(L.t("Cerrar", "Close"), Pal.sub).show(); true
            }
        }
    }
}
