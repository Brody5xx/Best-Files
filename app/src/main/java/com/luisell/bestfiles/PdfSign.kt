package com.luisell.bestfiles

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.util.Matrix
import java.io.File

/**
 * Llenar y firmar un PDF:
 *  - Si el PDF trae casillas para llenar (formulario), se llenan en una lista.
 *  - Texto, fecha, firma (hecha con el dedo) o una marca de visto, donde toques en la página.
 *  - Se pueden mover con el dedo; tocarlos para cambiarlos o borrarlos.
 *  - Se guarda como un PDF nuevo: "nombre (firmado).pdf". El original no se toca.
 */
class PdfSignScreen(a: MainActivity, private val src: File) : Screen(a) {
    override val view = FrameLayout(a)

    /** Algo puesto en una página. x, y, w: fracción del ancho/alto de la página (arriba-izquierda) */
    class Item(val kind: Int, var page: Int, var x: Float, var y: Float, var text: String = "", var size: Float = 0.022f, var w: Float = 0.3f) {
        var v: View? = null
        companion object { const val TEXT = 0; const val SIGN = 1; const val CHECK = 2 }
    }

    private val items = ArrayList<Item>()
    private val pages = ArrayList<FrameLayout>()
    private val ratios = ArrayList<Float>()      // alto/ancho de cada página (como se ve)
    private val col = a.vbox().apply { setPadding(10.dp, 6.dp, 10.dp, 140.dp) }
    private val hint = a.label("", 13.5f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(16.dp, 10.dp, 16.dp, 10.dp); background = round(0xE6202229.toInt(), 16f); alpha = 0f }
    private var tool = -1
    private var fields: List<Triple<String, String, Int>> = emptyList()   // nombre, valor, tipo (0 texto, 1 casilla)
    private val fieldValues = HashMap<String, String>()
    private val formBtn = a.label(L.t("Formulario", "Form"), 13.5f, Color.WHITE, true)

    init {
        view.setBackgroundColor(if (Pal.dark) 0xFF0B0C10.toInt() else 0xFFE9ECF2.toInt())
        PDFBoxResourceLoader.init(a.applicationContext)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 10.dp, 6.dp); minimumHeight = 60.dp; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(Pal.bg) }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox(); tc.addView(a.label(L.t("Llenar y firmar", "Fill and sign"), 19f, Pal.text, true, 1)); tc.addView(a.label(src.name, 12.5f, Pal.sub, lines = 1))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.label(L.t("Guardar", "Save"), 15f, Color.WHITE, true).apply {
            setPadding(18.dp, 10.dp, 18.dp, 10.dp); background = ripple(round(Pal.accent, 16f), 16f); setOnClickListener { save() }; press()
        })
        outer.addView(bar, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        // herramientas abajo
        val tools = a.hbox().apply { gravity = Gravity.CENTER; background = round(Pal.card, 26f); elevation = 12f.dp; setPadding(6.dp, 6.dp, 6.dp, 6.dp) }
        fun tb(icon: String, t: String, k: Int) = a.vbox().apply {
            gravity = Gravity.CENTER; setPadding(10.dp, 6.dp, 10.dp, 6.dp); background = ripple(null, 18f)
            addView(ImageView(a).apply { setImageDrawable(Ic(icon, Pal.text)) }, lp(24.dp, 24.dp))
            addView(a.label(t, 11.5f, Pal.text, lines = 1).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).m(t = 3.dp))
            setOnClickListener { pick(k) }; press()
        }
        tools.addView(tb("text", L.t("Texto", "Text"), Item.TEXT), lp(0, WRAP, 1f))
        tools.addView(tb("edit", L.t("Firma", "Signature"), Item.SIGN), lp(0, WRAP, 1f))
        tools.addView(tb("clock", L.t("Fecha", "Date"), 10), lp(0, WRAP, 1f))
        tools.addView(tb("check", L.t("Visto", "Check"), Item.CHECK), lp(0, WRAP, 1f))
        view.addView(tools, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(12.dp, 0, 12.dp, 16.dp) })
        view.addView(hint, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 100.dp })
        formBtn.apply { setPadding(16.dp, 9.dp, 16.dp, 9.dp); background = ripple(round(0xFF16A34A.toInt(), 16f), 16f); visibility = View.GONE; elevation = 6f.dp; setOnClickListener { formDialog() } }
        view.addView(formBtn, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, 72.dp, 14.dp, 0) })
        view.post { render() }
        Ops.io.execute { loadFields() }
    }

    // ---------- páginas ----------
    private fun render() {
        val w = (view.width - 20.dp).coerceAtLeast(300)
        Ops.io.execute {
            try {
                ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { r ->
                        for (i in 0 until r.pageCount) {
                            val bmp = r.openPage(i).use { p ->
                                val ratio = p.height.toFloat() / p.width
                                val bw = minOf(w * 2, 1600); val bh = (bw * ratio).toInt()
                                Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                            }
                            Ops.main.post { addPage(i, bmp, w) }
                        }
                    }
                }
            } catch (e: Exception) { Ops.main.post { a.toast(L.t("No se pudo abrir el PDF", "Couldn't open the PDF")); a.pop() } }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addPage(i: Int, bmp: Bitmap, w: Int) {
        val ratio = bmp.height.toFloat() / bmp.width
        val h = (w * ratio).toInt()
        val page = FrameLayout(a).apply { elevation = 3f.dp; setBackgroundColor(Color.WHITE) }
        page.addView(ImageView(a).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_XY }, FrameLayout.LayoutParams(MATCH, MATCH))
        var dx = 0f; var dy = 0f
        page.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) { dx = e.x; dy = e.y }
            if (e.actionMasked == MotionEvent.ACTION_UP && tool >= 0 && Math.hypot((e.x - dx).toDouble(), (e.y - dy).toDouble()) < 20.dp) { place(i, e.x / page.width, e.y / page.height); true }
            else tool >= 0
        }
        pages += page; ratios += ratio
        col.addView(page, lp(w, h).m(b = 12.dp))
        col.addView(a.label(L.t("Página ${i + 1}", "Page ${i + 1}"), 12f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(b = 12.dp, t = -6.dp))
        if (i == 0) page.popIn(0, 16f)
    }

    private fun pick(k: Int) {
        if (k == Item.SIGN) { signature { tool = Item.SIGN; showHint(L.t("Toca donde va la firma", "Tap where the signature goes")) }; return }
        tool = k
        showHint(when (k) { Item.TEXT -> L.t("Toca donde quieres escribir", "Tap where you want to write"); 10 -> L.t("Toca donde va la fecha", "Tap where the date goes"); else -> L.t("Toca donde va la marca", "Tap where the check goes") })
    }

    private fun showHint(t: String) { hint.text = t; hint.animate().cancel(); hint.alpha = 1f; hint.animate().alpha(0f).setStartDelay(2200).setDuration(400).start() }

    private fun place(p: Int, fx: Float, fy: Float) {
        val k = tool; tool = -1
        when (k) {
            Item.TEXT -> askText("") { t -> add(Item(Item.TEXT, p, fx, fy - 0.012f, t)) }
            10 -> add(Item(Item.TEXT, p, fx, fy - 0.012f, java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date())))
            Item.CHECK -> add(Item(Item.CHECK, p, fx - 0.015f, fy - 0.015f, w = 0.03f))
            Item.SIGN -> add(Item(Item.SIGN, p, fx - 0.15f, fy - 0.04f, w = 0.3f))
        }
    }

    private fun askText(start: String, ok: (String) -> Unit) {
        val et = a.inputField(start, L.t("Escribe aquí", "Type here"))
        Dlg(a).title(L.t("Texto", "Text")).add(et).btn(L.t("Cancelar", "Cancel"), Pal.sub).btn("OK") { et.text.toString().trim().takeIf { it.isNotEmpty() }?.let(ok) }.show()
        et.requestFocus(); et.setSelection(et.text.length)
    }

    // ---------- lo puesto en la página ----------
    @SuppressLint("ClickableViewAccessibility")
    private fun add(it: Item) {
        items += it
        val page = pages[it.page]
        val v: View = when (it.kind) {
            Item.TEXT -> TextView(a).apply { setTextColor(0xFF0B2A8A.toInt()); typeface = android.graphics.Typeface.SANS_SERIF; includeFontPadding = false }
            Item.CHECK -> CheckMark(a)
            else -> ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_START; adjustViewBounds = true; setImageBitmap(signBmp) }
        }
        v.background = round(0x1A3D7BFF, 6f)
        page.addView(v, FrameLayout.LayoutParams(WRAP, WRAP))
        it.v = v; layoutItem(it)
        v.scaleX = 0.6f; v.scaleY = 0.6f; v.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
        var sx = 0f; var sy = 0f; var ox = 0f; var oy = 0f; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = it.x; oy = it.y; moved = false; v.parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_MOVE -> {
                    val ddx = e.rawX - sx; val ddy = e.rawY - sy
                    if (Math.hypot(ddx.toDouble(), ddy.toDouble()) > 8.dp) moved = true
                    if (moved) { it.x = (ox + ddx / page.width).coerceIn(0f, 0.98f); it.y = (oy + ddy / page.height).coerceIn(0f, 0.98f); layoutItem(it) }
                }
                MotionEvent.ACTION_UP -> if (!moved) itemMenu(it)
            }
            true
        }
    }

    private fun layoutItem(it: Item) {
        val page = pages[it.page]; val pw = page.layoutParams.width.toFloat(); val ph = page.layoutParams.height.toFloat()
        val v = it.v ?: return
        val lp = v.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = (it.x * pw).toInt(); lp.topMargin = (it.y * ph).toInt()
        when (it.kind) {
            Item.TEXT -> { (v as TextView).text = it.text; v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, it.size * pw); lp.width = WRAP; lp.height = WRAP }
            Item.CHECK -> { lp.width = (it.w * pw).toInt(); lp.height = lp.width }
            else -> { lp.width = (it.w * pw).toInt(); lp.height = (it.w * pw * signRatio).toInt() }
        }
        v.layoutParams = lp
    }

    private fun itemMenu(it: Item) {
        val d = Dlg(a)
        if (it.kind == Item.TEXT) d.option("edit", L.t("Cambiar el texto", "Change text")) { askText(it.text) { t -> it.text = t; layoutItem(it) } }
        d.option("plus", L.t("Más grande", "Bigger")) { if (it.kind == Item.TEXT) it.size *= 1.2f else it.w *= 1.2f; layoutItem(it) }
        d.option("up", L.t("Más pequeño", "Smaller")) { if (it.kind == Item.TEXT) it.size /= 1.2f else it.w /= 1.2f; layoutItem(it) }
        d.option("trash", L.t("Borrar", "Delete"), Pal.danger) { items.remove(it); it.v?.let { v -> v.animate().scaleX(0f).scaleY(0f).setDuration(160).withEndAction { (v.parent as? ViewGroup)?.removeView(v) }.start() } }
        d.btn(L.t("Cerrar", "Close"), Pal.sub).show()
    }

    /** Una marca de visto dibujada */
    private class CheckMark(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B2A8A.toInt(); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        override fun onDraw(c: Canvas) {
            p.strokeWidth = width * 0.14f
            c.drawPath(Path().apply { moveTo(width * 0.15f, height * 0.55f); lineTo(width * 0.4f, height * 0.8f); lineTo(width * 0.88f, height * 0.2f) }, p)
        }
    }

    // ---------- firma ----------
    private var signBmp: Bitmap? = null
    private val signRatio get() = signBmp?.let { it.height.toFloat() / it.width } ?: 0.35f
    private val signFile get() = File(a.filesDir, "firma.png")

    private fun signature(ok: () -> Unit) {
        val saved = signFile.takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.absolutePath) }
        if (saved != null) {
            val prev = ImageView(a).apply { setImageBitmap(saved); adjustViewBounds = true; background = round(Color.WHITE, 12f); setPadding(8.dp, 8.dp, 8.dp, 8.dp) }
            Dlg(a).title(L.t("Tu firma", "Your signature")).add(prev, lp(MATCH, WRAP))
                .btn(L.t("Nueva", "New"), Pal.sub) { draw(ok) }
                .btn(L.t("Usar esta", "Use this one")) { signBmp = saved; ok() }.show()
        } else draw(ok)
    }

    private fun draw(ok: () -> Unit) {
        val pad = SignPad(a)
        val keep = a.checkRow(L.t("Guardar mi firma para la próxima vez", "Save my signature for next time"), true)
        val d = Dlg(a).title(L.t("Firma con el dedo", "Sign with your finger")).add(pad, lp(MATCH, 200.dp)).add(keep, lp(MATCH, WRAP).m(t = 6.dp))
        d.btn(L.t("Borrar", "Clear"), Pal.sub, close = false) { pad.clear() }
        d.btn(L.t("Listo", "Done"), close = false) {
            val b = pad.result() ?: run { a.toast(L.t("Primero firma en el recuadro", "Sign in the box first")); return@btn }
            signBmp = b
            if (keep.isChecked) try { signFile.outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) } } catch (_: Exception) {}
            d.dismiss(); ok()
        }
        d.show()
    }

    /** Recuadro para firmar con el dedo (la página no se mueve mientras firmas) */
    private class SignPad(c: Context) : View(c) {
        private val path = Path(); private var lx = 0f; private var ly = 0f
        private var minX = Float.MAX_VALUE; private var minY = Float.MAX_VALUE; private var maxX = 0f; private var maxY = 0f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B2A8A.toInt(); style = Paint.Style.STROKE; strokeWidth = 3.2f.dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val line = Paint().apply { color = 0x33000000; strokeWidth = 1.dp.toFloat() }
        init { background = round(Color.WHITE, 14f) }
        override fun onDraw(c: Canvas) { c.drawLine(16.dp.toFloat(), height * 0.75f, width - 16.dp.toFloat(), height * 0.75f, line); c.drawPath(path, p) }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            parent.requestDisallowInterceptTouchEvent(true)
            val x = e.x; val y = e.y
            minX = minOf(minX, x); minY = minOf(minY, y); maxX = maxOf(maxX, x); maxY = maxOf(maxY, y)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { path.moveTo(x, y); lx = x; ly = y }
                MotionEvent.ACTION_MOVE -> { path.quadTo(lx, ly, (x + lx) / 2, (y + ly) / 2); lx = x; ly = y }
                MotionEvent.ACTION_UP -> path.lineTo(x, y)
            }
            invalidate(); return true
        }
        fun clear() { path.reset(); minX = Float.MAX_VALUE; minY = Float.MAX_VALUE; maxX = 0f; maxY = 0f; invalidate() }
        /** Solo la parte firmada, con fondo transparente */
        fun result(): Bitmap? {
            if (path.isEmpty || maxX - minX < 10) return null
            val m = p.strokeWidth * 2
            val l = (minX - m).coerceAtLeast(0f).toInt(); val t = (minY - m).coerceAtLeast(0f).toInt()
            val r = (maxX + m).coerceAtMost(width.toFloat()).toInt(); val b = (maxY + m).coerceAtMost(height.toFloat()).toInt()
            val full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            Canvas(full).drawPath(path, p)
            return Bitmap.createBitmap(full, l, t, (r - l).coerceAtLeast(1), (b - t).coerceAtLeast(1))
        }
    }

    // ---------- formulario ----------
    private fun loadFields() {
        val l = try {
            PDDocument.load(src).use { doc ->
                val form = doc.documentCatalog.acroForm ?: return@use emptyList()
                form.fieldTree.mapNotNull { f: PDField ->
                    when (f) {
                        is PDTextField -> Triple(f.fullyQualifiedName, f.valueAsString ?: "", 0)
                        is PDCheckBox -> Triple(f.fullyQualifiedName, if (f.isChecked) "1" else "", 1)
                        is PDRadioButton -> null
                        else -> null
                    }
                }
            }
        } catch (_: Exception) { emptyList() }
        Ops.main.post {
            fields = l
            if (l.isNotEmpty()) {
                formBtn.text = L.t("Formulario (${l.size})", "Form (${l.size})"); formBtn.visibility = View.VISIBLE; formBtn.popIn(200, 14f)
                Snack.show(view, L.t("Este PDF tiene ${l.size} casillas para llenar", "This PDF has ${l.size} fields to fill"), L.t("Llenar", "Fill")) { formDialog() }
            }
        }
    }

    private fun formDialog() {
        val box = a.vbox()
        val inputs = ArrayList<Pair<String, View>>()
        for ((name, value, type) in fields) {
            val label = name.substringAfterLast('.').replace('_', ' ')
            if (type == 1) {
                val cb = a.checkRow(label, (fieldValues[name] ?: value).isNotEmpty())
                box.addView(cb, lp(MATCH, WRAP).m(t = 4.dp)); inputs += name to cb
            } else {
                box.addView(a.label(label, 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 10.dp))
                val et = a.inputField(fieldValues[name] ?: value, "")
                box.addView(et, lp(MATCH, WRAP).m(t = 3.dp)); inputs += name to et
            }
        }
        Dlg(a).title(L.t("Llenar el formulario", "Fill the form")).scrollable(box.apply { setPadding(0, 0, 0, 8.dp) })
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Listo", "Done")) {
                for ((n, v) in inputs) fieldValues[n] = when (v) { is CheckBox -> if (v.isChecked) "1" else ""; is EditText -> v.text.toString(); else -> "" }
                Snack.show(view, L.t("Listo. Toca Guardar para crear el PDF.", "Done. Tap Save to create the PDF."))
            }.show()
    }

    // ---------- guardar ----------
    private fun save() {
        if (items.isEmpty() && fieldValues.isEmpty()) { a.toast(L.t("Todavía no pusiste nada", "You haven't added anything yet")); return }
        val out = Ops.unique(src.parentFile!!, src.nameWithoutExtension + L.t(" (firmado).pdf", " (signed).pdf"))
        val sign = signBmp
        val snap = items.map { Item(it.kind, it.page, it.x, it.y, it.text, it.size, it.w) }
        val values = HashMap(fieldValues)
        Ops.run(a, L.t("Guardando PDF", "Saving PDF"), { job -> write(src, out, snap, values, sign, job) }) { err ->
            if (err != null) { out.delete(); a.toast(L.t("No se pudo guardar: ", "Couldn't save: ") + (err.message ?: "")); return@run }
            Ops.scan(a, listOf(out))
            a.pop()
            (a.stack.lastOrNull()?.view as? ViewGroup)?.let { r -> Snack.show(r, L.t("Guardado: ", "Saved: ") + out.name, L.t("Abrir", "Open")) { ViewerActivity.open(a, out) } }
            a.stack.lastOrNull()?.resume()
        }
    }

    companion object {
        /** Escribe el PDF nuevo (se puede probar sin pantalla) */
        fun write(src: File, out: File, items: List<Item>, values: Map<String, String>, sign: Bitmap?, job: Job? = null) {
            PDDocument.load(src).use { doc ->
                // formulario
                val form = doc.documentCatalog.acroForm
                if (form != null && values.isNotEmpty()) {
                    form.needAppearances = true
                    for ((n, v) in values) {
                        val f = form.getField(n) ?: continue
                        try { when (f) { is PDCheckBox -> if (v.isNotEmpty()) f.check() else f.unCheck(); is PDTextField -> f.value = v; else -> f.setValue(v) } } catch (_: Exception) {}
                    }
                }
                val img = sign?.let { LosslessFactory.createFromImage(doc, it) }
                val font = PDType1Font.HELVETICA
                for ((pi, list) in items.groupBy { it.page }) {
                    job?.check()
                    val page = doc.getPage(pi)
                    val box = page.cropBox
                    val W = box.width; val H = box.height
                    val rot = ((page.rotation % 360) + 360) % 360
                    val (dw, dh) = if (rot == 90 || rot == 270) H to W else W to H   // tamaño como se ve
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                        // de "como se ve" (y hacia arriba) a las medidas reales de la página
                        val m = when (rot) {
                            90 -> Matrix(0f, 1f, -1f, 0f, W, 0f)
                            180 -> Matrix(-1f, 0f, 0f, -1f, W, H)
                            270 -> Matrix(0f, -1f, 1f, 0f, 0f, H)
                            else -> Matrix()
                        }
                        cs.transform(Matrix(1f, 0f, 0f, 1f, box.lowerLeftX, box.lowerLeftY))
                        cs.transform(m)
                        for (it in list) {
                            val x = it.x * dw; val top = it.y * dh
                            when (it.kind) {
                                Item.TEXT -> {
                                    val size = it.size * dw
                                    cs.beginText(); cs.setFont(font, size); cs.setNonStrokingColor(0.04f, 0.16f, 0.54f)
                                    cs.newLineAtOffset(x, dh - top - size * 0.8f)
                                    cs.showText(winAnsi(it.text)); cs.endText()
                                }
                                Item.CHECK -> {
                                    val s = it.w * dw
                                    cs.setStrokingColor(0.04f, 0.16f, 0.54f); cs.setLineWidth(s * 0.14f); cs.setLineCapStyle(1); cs.setLineJoinStyle(1)
                                    cs.moveTo(x + s * 0.15f, dh - (top + s * 0.55f)); cs.lineTo(x + s * 0.4f, dh - (top + s * 0.8f)); cs.lineTo(x + s * 0.88f, dh - (top + s * 0.2f)); cs.stroke()
                                }
                                Item.SIGN -> if (img != null) {
                                    val w = it.w * dw; val h = w * img.height / img.width
                                    cs.drawImage(img, x, dh - top - h, w, h)
                                }
                            }
                        }
                    }
                }
                doc.save(out)
            }
        }

        /** La letra básica del PDF solo tiene letras "occidentales": se cambia lo que no entra */
        private fun winAnsi(s: String): String {
            val f = PDType1Font.HELVETICA
            return s.map { c -> try { f.encode(c.toString()); c } catch (_: Exception) { '?' } }.joinToString("")
        }
    }
}
