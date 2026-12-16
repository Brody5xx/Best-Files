package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.pdf.PdfDocument
import android.text.Html
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import java.io.File

/**
 * Convertir documentos a PDF, todo en el teléfono:
 *  Word (.docx, .odt) con negritas, títulos, listas e imágenes; Excel (.xlsx, .csv) como tablas;
 *  PowerPoint (.pptx) y textos (.txt, .md, .html).
 * Hoja tamaño carta (la que se usa en EE. UU.), márgenes de 2 cm.
 */
object DocPdf {
    val EXT = setOf("docx", "odt", "xlsx", "csv", "pptx", "txt", "md", "html", "htm", "rtf", "json", "xml", "log")
    fun can(f: File) = !f.isDirectory && extOf(f.name) in EXT

    private const val W = 612; private const val H = 792; private const val M = 56   // puntos (1/72 de pulgada)

    /** Donde se dibujan las hojas: el PDF de Android (en el teléfono) o imágenes (para revisar en pruebas) */
    interface Sink { fun page(w: Int, h: Int, n: Int): Canvas; fun done(); fun save(out: File); fun close() }
    class PdfSink : Sink {
        private val doc = PdfDocument(); private var cur: PdfDocument.Page? = null
        override fun page(w: Int, h: Int, n: Int): Canvas { val p = doc.startPage(PdfDocument.PageInfo.Builder(w, h, n).create()); cur = p; return p.canvas }
        override fun done() { cur?.let { doc.finishPage(it) }; cur = null }
        override fun save(out: File) { out.outputStream().use { doc.writeTo(it) } }
        override fun close() = doc.close()
    }
    /** Solo para pruebas: si no es null, las hojas se guardan como imágenes */
    var testSink: (() -> Sink)? = null
    private fun sink(): Sink = testSink?.invoke() ?: PdfSink()

    fun convert(a: android.app.Activity, f: File, out: File, job: Job) {
        when (extOf(f.name)) {
            "xlsx" -> tables(DocView.xlsxSheets(f), out, job)
            "csv" -> tables(listOf(DocView.Sheet(f.nameWithoutExtension, csv(f))), out, job)
            "docx", "odt" -> rich(a, Html.fromHtml(DocView.docxHtml(a, f), Html.FROM_HTML_MODE_LEGACY, images(a), null), out, job)
            "html", "htm" -> rich(a, Html.fromHtml(f.readText().replace(Regex("(?s)<(script|style)[^>]*>.*?</\\1>"), ""), Html.FROM_HTML_MODE_LEGACY, images(a), null), out, job)
            "pptx" -> plain(TextOut.plain(f) ?: "", out, job, false)
            "rtf" -> plain(ContentIndex.extract(f) ?: "", out, job, false)
            else -> plain(f.readText(), out, job, extOf(f.name) in setOf("json", "xml", "log"))
        }
    }

    private fun csv(f: File): List<List<String>> {
        val text = f.readText(); val sep = if (text.count { it == ';' } > text.count { it == ',' }) ';' else ','
        return text.lines().filter { it.isNotEmpty() }.take(5000).map { line ->
            val cells = ArrayList<String>(); val sb = StringBuilder(); var q = false; var i = 0
            while (i < line.length) { val c = line[i]
                when { c == '"' && q && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }; c == '"' -> q = !q; c == sep && !q -> { cells += sb.toString(); sb.clear() }; else -> sb.append(c) }
                i++ }
            cells += sb.toString(); cells
        }
    }

    /** Imágenes del Word, del ancho de la hoja como máximo */
    private fun images(a: android.app.Activity) = Html.ImageGetter { src ->
        try {
            val file = File(src); if (!file.exists()) return@ImageGetter null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file.absolutePath, o)
            var s = 1; while (o.outWidth / s > 1600) s *= 2
            val bm = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = s }) ?: return@ImageGetter null
            val max = W - 2 * M
            val w = minOf(max, bm.width / 2); val h = bm.height * w / bm.width
            BitmapDrawable(a.resources, bm).apply { setBounds(0, 0, w, h) }
        } catch (_: Exception) { null }
    }

    /** Texto con formato, cortado en hojas (sin partir una línea a la mitad) */
    private fun rich(a: android.app.Activity, text: CharSequence, out: File, job: Job) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK; typeface = Typeface.SERIF }
        val lay = StaticLayout.Builder.obtain(text, 0, text.length, tp, W - 2 * M).setLineSpacing(2f, 1.15f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        paginate(lay, out, job)
    }

    private fun plain(t: String, out: File, job: Job, mono: Boolean) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = if (mono) 9f else 11f; color = Color.BLACK; typeface = if (mono) Typeface.MONOSPACE else Typeface.SERIF }
        val lay = StaticLayout.Builder.obtain(t, 0, t.length, tp, W - 2 * M).setLineSpacing(2f, 1.15f).build()
        paginate(lay, out, job)
    }

    private fun paginate(lay: StaticLayout, out: File, job: Job) {
        val doc = sink()
        try {
            val usable = H - 2 * M
            var first = 0; var n = 1
            job.total = lay.lineCount.toLong()
            while (first < lay.lineCount) {
                job.check()
                val top = lay.getLineTop(first)
                var last = first
                while (last + 1 < lay.lineCount && lay.getLineBottom(last + 1) - top <= usable) last++
                val c = doc.page(W, H, n)
                c.save(); c.translate(M.toFloat(), (M - top).toFloat())
                c.clipRect(0, top, W - 2 * M, lay.getLineBottom(last))
                lay.draw(c); c.restore()
                pageNumber(c, n)
                doc.done()
                first = last + 1; n++; job.done = first.toLong()
            }
            doc.save(out)
        } finally { doc.close() }
    }

    private fun pageNumber(c: Canvas, n: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = 0xFF888888.toInt(); textAlign = Paint.Align.CENTER }
        c.drawText(n.toString(), W / 2f, H - M / 2f, p)
    }

    /** Hojas de cálculo: tabla con líneas, el encabezado se repite en cada hoja; si es ancha, se pone la hoja acostada */
    private fun tables(sheets: List<DocView.Sheet>, out: File, job: Job) {
        val doc = sink()
        try {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = Color.BLACK }
            val bold = TextPaint(p).apply { typeface = Typeface.DEFAULT_BOLD }
            val line = Paint().apply { color = 0xFFBBBBBB.toInt(); strokeWidth = 0.5f }
            val headBg = Paint().apply { color = 0xFFE8EEF8.toInt() }
            var n = 1
            job.total = sheets.sumOf { it.rows.size }.toLong()
            for (s in sheets) {
                val rows = s.rows.dropLastWhile { r -> r.all { it.isBlank() } }
                if (rows.isEmpty()) continue
                val cols = rows.maxOf { it.size }
                // ancho de cada columna según lo que tiene (con un máximo)
                val widths = FloatArray(cols) { c -> (rows.take(300).maxOfOrNull { r -> p.measureText(r.getOrElse(c) { "" }) } ?: 0f).coerceIn(24f, 160f) + 8f }
                val need = widths.sum()
                val land = need > W - 2 * M
                val pw = if (land) H else W; val ph = if (land) W else H
                val scale = minOf(1f, (pw - 2 * M) / need)
                val rh = 14f
                var r = 0
                while (r < rows.size) {
                    job.check()
                    val c = doc.page(pw, ph, n)
                    c.save(); c.translate(M.toFloat(), M.toFloat()); c.scale(scale, scale)
                    c.drawText(s.name, 0f, -8f, TextPaint(bold).apply { textSize = 11f })
                    var y = 0f
                    fun drawRow(cells: List<String>, head: Boolean) {
                        if (head) c.drawRect(0f, y, need, y + rh, headBg)
                        var x = 0f
                        for (ci in 0 until cols) {
                            val t = cells.getOrElse(ci) { "" }
                            val tp = if (head) bold else p
                            val shown = if (tp.measureText(t) > widths[ci] - 6) android.text.TextUtils.ellipsize(t, tp, widths[ci] - 6, android.text.TextUtils.TruncateAt.END).toString() else t
                            val num = t.toDoubleOrNull() != null
                            c.drawText(shown, if (num) x + widths[ci] - 4 - tp.measureText(shown) else x + 4, y + rh - 4, tp)
                            x += widths[ci]
                            c.drawLine(x, y, x, y + rh, line)
                        }
                        c.drawLine(0f, y + rh, need, y + rh, line)
                        y += rh
                    }
                    c.drawLine(0f, 0f, need, 0f, line)
                    val maxRows = ((ph - 2 * M) / scale / rh).toInt() - 1
                    if (r > 0) drawRow(rows[0], true)
                    var k = 0
                    while (r < rows.size && k < maxRows) { drawRow(rows[r], r == 0); r++; k++ }
                    c.drawLine(0f, 0f, 0f, y, line)
                    c.restore()
                    pageNumber(c, n)
                    doc.done(); n++; job.done = r.toLong()
                }
            }
            if (n == 1) throw java.io.IOException(L.t("La hoja está vacía", "The sheet is empty"))
            doc.save(out)
        } finally { doc.close() }
    }

    /** Convertir varios: cada uno queda como "nombre.pdf" al lado del original */
    fun run(a: MainActivity, files: List<File>, root: View, done: () -> Unit) {
        val outs = ArrayList<File>(); val bad = ArrayList<String>()
        Ops.run(a, L.t("Convirtiendo a PDF", "Converting to PDF"), { job ->
            for (f in files) {
                job.check(); job.current = f.name; job.done = 0
                val o = Ops.unique(f.parentFile!!, f.nameWithoutExtension + ".pdf")
                try { convert(a, f, o, job); outs += o } catch (e: Cancelled) { o.delete(); throw e } catch (e: Throwable) { o.delete(); bad += f.name }
            }
        }) { _ ->
            Ops.scan(a, outs); done()
            Snack.show(root as android.view.ViewGroup, (if (outs.size == 1) L.t("Creado: ", "Created: ") + outs[0].name else L.t("Listo: ${outs.size} PDF", "Done: ${outs.size} PDFs")) + if (bad.isNotEmpty()) L.t(". No se pudo: ", ". Failed: ") + bad.joinToString(", ") else "",
                if (outs.isNotEmpty()) L.t("Abrir", "Open") else null) { outs.firstOrNull()?.let { ViewerActivity.open(a, it) } }
        }
    }
}
