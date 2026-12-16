package com.luisell.bestfiles

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Ver lo que hay dentro de un ZIP sin extraerlo */
class ZipScreen(a: MainActivity, private val zip: File) : Screen(a) {
    override val view = FrameLayout(a)
    private var entries: List<ZipEntry> = emptyList()
    private var cs: Charset = Charsets.UTF_8
    private var dir = ""
    private val title = a.label(zip.name, 20f, Pal.text, true, 1)
    private val sub = a.label("", 12.5f, Pal.sub, lines = 1)
    private val rv = RecyclerView(a)
    private val adapter = FileAdapter({ it, p -> click(it, p) }, { it, p -> toggle(it, p) })
    private val bar2 = a.hbox().apply { background = round(Pal.card, 24f); elevation = 12f.dp; setPadding(6.dp, 6.dp, 6.dp, 6.dp); visibility = View.GONE }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox(); tc.addView(title, lp(MATCH, WRAP)); tc.addView(sub, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("sort") { SortPick.show(a, "zip", listOf(SortPick.NAME, SortPick.DATE, SortPick.SIZE, SortPick.TYPE)) { show(dir) } })
        bar.addView(a.iconBtn("extract") { extract(null) })
        outer.addView(bar, lp(MATCH, WRAP))
        val box = FrameLayout(a)
        box.addView(rv, FrameLayout.LayoutParams(MATCH, MATCH))
        val spin = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
        box.addView(spin, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        outer.addView(box, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        rv.layoutManager = LinearLayoutManager(a); rv.adapter = adapter
        rv.clipToPadding = false; rv.setPadding(8.dp, 0, 8.dp, 100.dp)
        fun act(icon: String, t: String, f: () -> Unit) {
            val v = a.vbox().apply { gravity = Gravity.CENTER; setPadding(2.dp, 8.dp, 2.dp, 8.dp); background = ripple(null, 18f); setOnClickListener { f() } }.press(0.9f)
            v.addView(ImageView(a).apply { setImageDrawable(Ic(icon, Pal.text)) }, lp(22.dp, 22.dp))
            v.addView(a.label(t, 11.5f, Pal.text, lines = 1), lp(WRAP, WRAP).m(t = 5.dp))
            bar2.addView(v, lp(0, WRAP, 1f))
        }
        act("extract", L.t("Extraer", "Extract")) { extract(adapter.selectedItems().map { it.extra as String }) }
        act("close", L.t("Cancelar", "Cancel")) { exitSel() }
        view.addView(bar2, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(12.dp, 0, 12.dp, 14.dp) })
        Ops.io.execute {
            val l = try { ZipFile(zip, Charsets.UTF_8).use { z -> z.entries().toList().also { it.forEach { e -> e.name } } } }
            catch (_: Exception) { cs = Charset.forName("CP437"); try { ZipFile(zip, cs).use { z -> z.entries().toList() } } catch (_: Exception) { null } }
            Ops.main.post {
                spin.visibility = View.GONE
                if (l == null) { sub.text = L.t("No se pudo abrir el ZIP", "Couldn't open the ZIP"); return@post }
                entries = l; show("")
            }
        }
    }

    private fun show(d: String) {
        dir = d
        val items = LinkedHashMap<String, FItem>()
        for (e in entries) {
            val n = e.name.replace('\\', '/')
            if (!n.startsWith(d) || n == d) continue
            val rest = n.removePrefix(d)
            val slash = rest.indexOf('/')
            if (slash >= 0 && slash < rest.length - 1 || rest.endsWith("/")) {
                val name = rest.substring(0, if (slash >= 0) slash else rest.length)
                if (!items.containsKey("$name/")) items["$name/"] = FItem(File(zip.absolutePath + "/" + d + name), name, true, 0, e.time, extra = "$d$name/")
            } else items[rest] = FItem(File(zip.absolutePath + "/" + n), rest, false, maxOf(e.size, 0), e.time, extra = n)
        }
        val c = listOf<Comparator<FItem>>(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }, compareBy { it.modified }, compareBy { it.size }, compareBy<FItem> { it.name.substringAfterLast('.', "").lowercase() }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        val l = items.values.filter { it.isDir }.let { SortPick.sort("zip", it, c) } + items.values.filter { !it.isDir }.let { SortPick.sort("zip", it, c) }
        l.filter { it.isDir }.forEach { f -> f.count = entries.count { e -> e.name.startsWith(f.extra as String) && e.name != f.extra && !e.name.removePrefix(f.extra as String).trimEnd('/').contains('/') } }
        adapter.setItems(l)
        title.text = if (d.isEmpty()) zip.name else d.trimEnd('/').substringAfterLast('/')
        sub.text = (if (d.isEmpty()) "" else "${zip.name}  ·  ") + fmtItems(l.size)
        rv.translationX = 30f.dp; rv.alpha = 0f; rv.animate().translationX(0f).alpha(1f).setDuration(220).start()
    }

    private fun click(it: FItem, p: Int) {
        if (adapter.selecting) { toggle(it, p); return }
        if (it.isDir) { show(it.extra as String); return }
        val out = File(a.cacheDir, "zipver").apply { deleteRecursively(); mkdirs() }
        val f = File(out, it.name)
        Ops.run(a, L.t("Abriendo", "Opening"), { job ->
            ZipFile(zip, cs).use { z -> val e = z.getEntry(it.extra as String); job.total = e.size; z.getInputStream(e).use { i -> FileOutputStream(f).use { o -> i.copyTo(o) } } }
        }) { err ->
            if (err != null) { Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: "")); return@run }
            when (kindOf(f.name, false)) { Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.TEXT -> ViewerActivity.open(a, f); else -> Open.with(a, f) }
        }
    }

    private fun toggle(it: FItem, p: Int) {
        if (!adapter.selecting) { adapter.selecting = true; adapter.notifyItemRangeChanged(0, adapter.items.size, "sel"); bar2.visibility = View.VISIBLE; bar2.popIn(0, 40f) }
        if (!adapter.selected.remove(it.path)) adapter.selected.add(it.path)
        adapter.notifyItemChanged(p, "sel")
        if (adapter.selected.isEmpty()) exitSel()
    }

    private fun exitSel() {
        adapter.selecting = false; adapter.selected.clear()
        adapter.notifyItemRangeChanged(0, adapter.items.size, "sel"); bar2.visibility = View.GONE
    }

    /** Extrae todo (null) o solo lo elegido, a una carpeta al lado del ZIP */
    private fun extract(only: List<String>?) {
        val parent = zip.parentFile ?: return
        val outDir = Ops.unique(parent, zip.nameWithoutExtension)
        val outCanon = outDir.canonicalPath
        exitSel()
        Ops.run(a, L.t("Extrayendo", "Extracting"), { job ->
            ZipFile(zip, cs).use { z ->
                val list = entries.filter { e -> only == null || only.any { o -> e.name == o || (o.endsWith("/") && e.name.startsWith(o)) } }
                job.total = list.sumOf { maxOf(it.size, 0L) }
                for (e in list) {
                    job.check()
                    val f = File(outDir, e.name)
                    if (!f.canonicalPath.startsWith("$outCanon/")) continue
                    if (e.isDirectory) { f.mkdirs(); continue }
                    f.parentFile?.mkdirs(); job.current = f.name
                    z.getInputStream(e).use { i -> FileOutputStream(f).use { o -> val buf = ByteArray(256 * 1024); while (true) { job.check(); val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); job.done += n } } }
                }
            }
        }) { err ->
            Ops.scan(a, listOf(outDir))
            if (err != null) { if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: "")); return@run }
            Snack.show(view, L.t("Extraído en ", "Extracted to ") + outDir.name, L.t("Abrir", "Open")) { a.push(FilesScreen(a, Mode.Folder(outDir))) }
        }
    }

    override fun back(): Boolean {
        if (adapter.selecting) { exitSel(); return true }
        if (dir.isNotEmpty()) { show(dir.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }); return true }
        return false
    }
}
