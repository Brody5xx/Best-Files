package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.util.concurrent.Executors

/** Unir varios PDF en uno, y sacar/ordenar/girar/borrar páginas de un PDF */
object PdfTools {
    /** Une los PDF en el orden dado */
    fun merge(c: android.content.Context, files: List<File>, out: File, job: Job) {
        PDFBoxResourceLoader.init(c.applicationContext)
        val m = PDFMergerUtility()
        files.forEach { m.addSource(it) }
        m.destinationFileName = out.absolutePath
        job.current = out.name
        m.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
    }

    /** Un PDF nuevo con estas páginas (número original desde 0) y giros */
    fun write(c: android.content.Context, src: File, pages: List<Pair<Int, Int>>, out: File, job: Job? = null) {
        PDFBoxResourceLoader.init(c.applicationContext)
        PDDocument.load(src, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            PDDocument().use { o ->
                for ((i, rot) in pages) {
                    job?.check()
                    val p = doc.getPage(i)
                    val np = o.importPage(p)
                    np.rotation = ((p.rotation + rot) % 360 + 360) % 360
                }
                o.save(out)
            }
        }
    }

    fun pageCount(f: File): Int = try { ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { PdfRenderer(it).use { r -> r.pageCount } } } catch (_: Exception) { 0 }

    /** Ventana para unir: ordenar los PDF con flechas y ponerle nombre */
    fun mergeDialog(a: MainActivity, files0: List<File>, root: ViewGroup, done: () -> Unit) {
        val files = files0.sortedBy { it.name.lowercase() }.toMutableList()
        val listBox = a.vbox()
        fun paint() {
            listBox.removeAllViews()
            files.forEachIndexed { i, f ->
                val r = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(10.dp, 6.dp, 4.dp, 6.dp); background = round(Pal.bg, 12f) }
                r.addView(a.label("${i + 1}", 14f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = round(Kind.PDF.color, 11f) }, lp(24.dp, 24.dp).m(r = 10.dp))
                val c = a.vbox(); c.addView(a.label(f.name, 14f, Pal.text, lines = 1)); c.addView(a.label(L.t("${pageCount(f)} páginas", "${pageCount(f)} pages") + "  ·  " + fmtSize(f.length()), 11.5f, Pal.sub))
                r.addView(c, lp(0, WRAP, 1f))
                r.addView(a.iconBtn("up", if (i > 0) Pal.text else Pal.line) { if (i > 0) { files.add(i - 1, files.removeAt(i)); paint() } })
                r.addView(a.iconBtn("up", if (i < files.size - 1) Pal.text else Pal.line) { if (i < files.size - 1) { files.add(i + 1, files.removeAt(i)); paint() } }.apply { rotation = 180f })
                listBox.addView(r, lp(MATCH, WRAP).m(b = 6.dp))
            }
        }
        paint()
        val name = a.inputField(L.t("Unidos", "Merged") + ".pdf", L.t("Nombre del PDF nuevo", "New PDF name"))
        Dlg(a).title(L.t("Unir ${files.size} PDF", "Merge ${files.size} PDFs"))
            .message(L.t("Quedan en este orden. Usa las flechas para cambiarlo.", "They go in this order. Use the arrows to change it."))
            .scrollable(listBox).add(name, lp(MATCH, WRAP).m(t = 8.dp))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Unir", "Merge")) {
                val n = name.text.toString().trim().ifEmpty { "Unidos.pdf" }.let { if (it.lowercase().endsWith(".pdf")) it else "$it.pdf" }
                val out = Ops.unique(files[0].parentFile!!, n)
                Ops.run(a, L.t("Uniendo PDF", "Merging PDFs"), { job -> merge(a, files, out, job) }) { err ->
                    if (err != null) { out.delete(); if (err !is Cancelled) a.toast(L.t("No se pudo unir: ", "Couldn't merge: ") + (err.message ?: "")); return@run }
                    Ops.scan(a, listOf(out)); done()
                    Snack.show(root, L.t("Listo: ", "Done: ") + out.name + "  ·  " + L.t("${pageCount(out)} páginas", "${pageCount(out)} pages"), L.t("Abrir", "Open")) { ViewerActivity.open(a, out) }
                }
            }.show()
    }
}

/** Páginas de un PDF: ver todas, marcarlas, girar, borrar, cambiar el orden (mantener y arrastrar), sacar a un PDF nuevo o dividir */
class PdfPagesScreen(a: MainActivity, private val src: File) : Screen(a) {
    override val view = FrameLayout(a)
    private class Pg(val orig: Int, var rot: Int = 0)
    private val pages = ArrayList<Pg>()
    private val sel = HashSet<Pg>()
    private val rv = RecyclerView(a)
    private val title = a.label(L.t("Páginas del PDF", "PDF pages"), 19f, Pal.text, true, 1)
    private val sub = a.label(src.name, 12.5f, Pal.sub, lines = 1)
    private val tools = a.hbox()
    private var changed = false
    private val exec = Executors.newSingleThreadExecutor()
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private val cache = LruCache<Int, Bitmap>(60)

    init {
        view.setBackgroundColor(Pal.bg)
        val col = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 10.dp, 6.dp); minimumHeight = 60.dp; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox(); tc.addView(title); tc.addView(sub)
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("more") { v -> PopMenu.show(v, listOf(
            PopMenu.Item("selall", L.t("Marcar todas", "Select all")) { if (sel.size == pages.size) sel.clear() else sel.addAll(pages); paint() },
            PopMenu.Item("copies", L.t("Dividir: cada página en un PDF", "Split: each page to a PDF")) { split(1) },
            PopMenu.Item("copies", L.t("Dividir en partes de...", "Split into parts of...")) { askSplit() },
        )) })
        bar.addView(a.label(L.t("Guardar", "Save"), 15f, Color.WHITE, true).apply { setPadding(16.dp, 9.dp, 16.dp, 9.dp); background = ripple(round(Pal.accent, 16f), 16f); setOnClickListener { save() }; press() })
        col.addView(bar, lp(MATCH, WRAP))
        col.addView(a.label(L.t("Toca para marcar. Mantén presionada una página y arrástrala para cambiarla de lugar.", "Tap to select. Long-press a page and drag it to move it."), 12.5f, Pal.sub).apply { setPadding(16.dp, 0, 16.dp, 6.dp) })
        rv.layoutManager = GridLayoutManager(a, 3); rv.clipToPadding = false; rv.setPadding(8.dp, 0, 8.dp, 120.dp)
        col.addView(rv, lp(MATCH, 0, 1f))
        view.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        tools.apply { gravity = Gravity.CENTER; background = round(Pal.card, 26f); elevation = 12f.dp; setPadding(6.dp, 6.dp, 6.dp, 6.dp); visibility = View.GONE }
        fun tb(icon: String, t: String, color: Int = Pal.text, go: () -> Unit) = a.vbox().apply {
            gravity = Gravity.CENTER; setPadding(6.dp, 6.dp, 6.dp, 6.dp); background = ripple(null, 18f)
            addView(ImageView(a).apply { setImageDrawable(Ic(icon, color)) }, lp(22.dp, 22.dp))
            addView(FitTitle(a, t, 11.5f).apply { setTextColor(color); gravity = Gravity.CENTER; maxLines = 1 }, lp(MATCH, WRAP).m(t = 3.dp))
            setOnClickListener { go() }; press()
        }
        tools.addView(tb("refresh", L.t("Girar", "Rotate")) { sel.forEach { it.rot = (it.rot + 90) % 360 }; changed = true; paint() }, lp(0, WRAP, 1f))
        tools.addView(tb("copies", L.t("PDF nuevo", "New PDF")) { extract() }, lp(0, WRAP, 1f))
        tools.addView(tb("share", L.t("Compartir", "Share")) { shareSel() }, lp(0, WRAP, 1f))
        tools.addView(tb("trash", L.t("Quitar", "Remove"), Pal.danger) { removeSel() }, lp(0, WRAP, 1f))
        view.addView(tools, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(12.dp, 0, 12.dp, 16.dp) })
        try {
            pfd = ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY); renderer = PdfRenderer(pfd!!)
            for (i in 0 until renderer!!.pageCount) pages += Pg(i)
        } catch (_: Throwable) {}
        // plan B: si el lector de Android no pudo, se cuentan las páginas con PdfBox (sin dibujitos)
        if (pages.isEmpty()) try { PDFBoxResourceLoader.init(a.applicationContext); PDDocument.load(src).use { d -> for (i in 0 until d.numberOfPages) pages += Pg(i) } } catch (_: Throwable) {}
        if (pages.isEmpty()) a.toast(L.t("No se pudo abrir el PDF", "Couldn't open the PDF"))
        rv.adapter = Ad()
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0) {
            override fun onMove(r: RecyclerView, v: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder): Boolean {
                val from = v.bindingAdapterPosition; val to = t.bindingAdapterPosition
                pages.add(to, pages.removeAt(from)); rv.adapter!!.notifyItemMoved(from, to); changed = true; return true
            }
            override fun onSwiped(v: RecyclerView.ViewHolder, d: Int) {}
            override fun clearView(r: RecyclerView, v: RecyclerView.ViewHolder) { super.clearView(r, v); v.itemView.animate().scaleX(1f).scaleY(1f).setDuration(120).start(); rv.adapter!!.notifyItemRangeChanged(0, pages.size, "num") }
            override fun onSelectedChanged(v: RecyclerView.ViewHolder?, s: Int) { super.onSelectedChanged(v, s); if (s == ItemTouchHelper.ACTION_STATE_DRAG) v?.itemView?.animate()?.scaleX(1.08f)?.scaleY(1.08f)?.setDuration(120)?.start() }
        }).attachToRecyclerView(rv)
        paint()
    }

    private fun paint() {
        sub.text = src.name + "  ·  " + L.t("${pages.size} páginas", "${pages.size} pages") + if (sel.isNotEmpty()) L.t("  ·  ${sel.size} marcadas", "  ·  ${sel.size} selected") else ""
        if (sel.isNotEmpty() && tools.visibility != View.VISIBLE) { tools.visibility = View.VISIBLE; tools.translationY = 120f.dp; tools.animate().translationY(0f).setDuration(260).start() }
        if (sel.isEmpty()) tools.visibility = View.GONE
        rv.adapter?.notifyItemRangeChanged(0, pages.size, "sel")
    }

    private fun thumb(i: Int, iv: ImageView) {
        cache.get(i)?.let { iv.setTag(R.id.page, i); iv.setImageBitmap(it); return }
        iv.setImageDrawable(null); iv.setTag(R.id.page, i)
        exec.execute {
            val r = renderer ?: return@execute
            val bm = try { synchronized(r) { r.openPage(i).use { p -> val w = 300; val h = (w * p.height.toFloat() / p.width).toInt(); Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) } } } } catch (_: Exception) { null } ?: return@execute
            cache.put(i, bm)
            Ops.main.post { if (iv.getTag(R.id.page) == i) iv.setImageBitmap(bm) }
        }
    }

    private inner class Ad : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = pages.size
        override fun onCreateViewHolder(p: ViewGroup, t: Int): RecyclerView.ViewHolder {
            val cell = FrameLayout(a).apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }
            val card = FrameLayout(a).apply { tag = "card"; background = round(Color.WHITE, 10f); elevation = 2f.dp }
            card.addView(ImageView(a).apply { tag = "img"; scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true; setPadding(4.dp, 4.dp, 4.dp, 4.dp) }, FrameLayout.LayoutParams(MATCH, (150).dp))
            card.addView(a.label("", 12f, Color.WHITE, true).apply { tag = "num"; gravity = Gravity.CENTER; setPadding(8.dp, 3.dp, 8.dp, 3.dp); background = round(0xAA000000.toInt(), 9f) }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 6.dp })
            card.addView(ImageView(a).apply { tag = "chk" }, FrameLayout.LayoutParams(26.dp, 26.dp, Gravity.TOP or Gravity.END).apply { setMargins(0, 6.dp, 6.dp, 0) })
            cell.addView(card, FrameLayout.LayoutParams(MATCH, WRAP))
            return object : RecyclerView.ViewHolder(cell) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int, payloads: MutableList<Any>) {
            if (payloads.isNotEmpty()) { bindSel(h, pos); return }
            super.onBindViewHolder(h, pos, payloads)
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
            val pg = pages[pos]
            val img = h.itemView.findViewWithTag<ImageView>("img")
            thumb(pg.orig, img)
            bindSel(h, pos)
            h.itemView.setOnClickListener { val p = pages[h.bindingAdapterPosition]; if (!sel.remove(p)) sel.add(p); paint() }
        }
        private fun bindSel(h: RecyclerView.ViewHolder, pos: Int) {
            val pg = pages[pos]; val on = pg in sel
            h.itemView.findViewWithTag<ImageView>("img").rotation = pg.rot.toFloat()
            h.itemView.findViewWithTag<TextView>("num").text = "${pos + 1}" + if (pg.orig != pos) L.t("  (era ${pg.orig + 1})", "  (was ${pg.orig + 1})") else ""
            val chk = h.itemView.findViewWithTag<ImageView>("chk")
            chk.setImageDrawable(if (on) Ic("check", Color.WHITE, 2.6f) else null); chk.setPadding(4.dp, 4.dp, 4.dp, 4.dp)
            chk.background = if (on) round(Pal.accent, 13f) else round(0x33000000, 13f, 2.dp, Color.WHITE)
            h.itemView.findViewWithTag<View>("card").background = if (on) round(Color.WHITE, 10f, 3.dp, Pal.accent) else round(Color.WHITE, 10f)
        }
    }

    private fun base() = src.nameWithoutExtension

    private fun removeSel() {
        if (sel.size >= pages.size) { a.toast(L.t("El PDF tiene que quedar con al menos una página", "The PDF must keep at least one page")); return }
        pages.removeAll(sel); sel.clear(); changed = true
        rv.adapter!!.notifyDataSetChanged(); paint()
        Snack.show(view, L.t("Quitadas. Toca Guardar para crear el PDF.", "Removed. Tap Save to create the PDF."))
    }

    private fun run(title: String, out: List<Pair<File, List<Pg>>>, after: (List<File>) -> Unit) {
        Ops.run(a, title, { job -> job.total = out.size.toLong(); for ((f, l) in out) { job.check(); job.current = f.name; PdfTools.write(a, src, l.map { it.orig to it.rot }, f, job); job.done++ } }) { err ->
            val files = out.map { it.first }
            if (err != null) { files.forEach { it.delete() }; if (err !is Cancelled) a.toast(L.t("No se pudo: ", "Couldn't: ") + (err.message ?: "")); return@run }
            Ops.scan(a, files); after(files)
        }
    }

    private fun save() {
        if (!changed) { a.toast(L.t("No has cambiado nada", "You haven't changed anything")); return }
        val out = Ops.unique(src.parentFile!!, base() + L.t(" (editado).pdf", " (edited).pdf"))
        run(L.t("Guardando PDF", "Saving PDF"), listOf(out to pages.toList())) { changed = false; a.pop(); (a.stack.lastOrNull()?.view as? ViewGroup)?.let { r -> Snack.show(r, L.t("Guardado: ", "Saved: ") + out.name, L.t("Abrir", "Open")) { ViewerActivity.open(a, out) } }; a.stack.lastOrNull()?.resume() }
    }

    private fun extract() {
        val l = pages.filter { it in sel }
        val out = Ops.unique(src.parentFile!!, base() + L.t(" (páginas ", " (pages ") + l.joinToString(",") { "${it.orig + 1}" }.take(30) + ").pdf")
        run(L.t("Sacando páginas", "Extracting pages"), listOf(out to l)) { Snack.show(view, L.t("Creado: ", "Created: ") + out.name, L.t("Abrir", "Open")) { ViewerActivity.open(a, out) } }
    }

    private fun shareSel() {
        val l = pages.filter { it in sel }
        val out = File(File(a.cacheDir, "compartir").apply { mkdirs() }, base() + L.t(" (páginas).pdf", " (pages).pdf"))
        run(L.t("Preparando", "Preparing"), listOf(out to l)) { Open.share(a, it) }
    }

    private fun askSplit() {
        val et = a.inputField("5", L.t("Páginas por parte", "Pages per part")).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        Dlg(a).title(L.t("Dividir en partes", "Split into parts")).message(L.t("¿Cuántas páginas en cada PDF?", "How many pages in each PDF?")).add(et)
            .btn(L.t("Cancelar", "Cancel"), Pal.sub).btn(L.t("Dividir", "Split")) { et.text.toString().toIntOrNull()?.takeIf { it > 0 }?.let { split(it) } }.show()
    }

    /** Divide en archivos de n páginas, dentro de una carpeta nueva */
    private fun split(n: Int) {
        val dir = Ops.unique(src.parentFile!!, base() + L.t(" (dividido)", " (split)")).apply { mkdirs() }
        val parts = pages.chunked(n)
        val w = parts.size.toString().length.coerceAtLeast(2)
        val out = parts.mapIndexed { i, l -> File(dir, base() + " - " + (if (n == 1) L.t("página ", "page ") else L.t("parte ", "part ")) + (i + 1).toString().padStart(w, '0') + ".pdf") to l }
        run(L.t("Dividiendo", "Splitting"), out) { files -> Snack.show(view, L.t("Listo: ${files.size} PDF en ", "Done: ${files.size} PDFs in ") + dir.name, L.t("Ver", "View")) { a.push(FilesScreen(a, Mode.Folder(dir))) } }
    }

    override fun back(): Boolean {
        if (changed) {
            Dlg(a).title(L.t("¿Salir sin guardar?", "Leave without saving?")).message(L.t("Los cambios en las páginas se pierden.", "Changes to the pages will be lost."))
                .btn(L.t("Salir", "Leave"), Pal.danger) { changed = false; a.pop() }.btn(L.t("Guardar", "Save")) { save() }.show()
            return true
        }
        return false
    }

    override fun closed() { exec.shutdownNow(); try { renderer?.close(); pfd?.close() } catch (_: Exception) {} }
}
