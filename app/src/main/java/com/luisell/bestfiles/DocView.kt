package com.luisell.bestfiles

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.Html
import android.text.method.LinkMovementMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.util.zip.ZipFile

/** Abre Word (.docx), Excel (.xlsx), PowerPoint (.pptx) y libros (.epub) dentro de la app */
object DocView {
    fun canOpen(name: String) = extOf(name) in setOf("docx", "xlsx", "pptx", "epub", "odt")

    var textSize: Float
        get() = Prefs.sp.getFloat("docText", 16f); set(v) = Prefs.sp.edit().putFloat("docText", v.coerceIn(12f, 28f)).apply()

    private fun bg() = if (Pal.dark) 0xFF0F1115.toInt() else 0xFFFAFAFC.toInt()

    /** Crea la vista según el tipo. onReady se llama cuando terminó de cargar. */
    fun build(a: Activity, f: File, onTitle: (String) -> Unit): View {
        val box = FrameLayout(a).apply { setBackgroundColor(bg()) }
        val spin = android.widget.ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
        box.addView(spin, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        Ops.io.execute {
            val v: () -> View = try {
                when (extOf(f.name)) {
                    "xlsx" -> { val sheets = xlsxSheets(f); { sheetsView(a, sheets) } }
                    "epub" -> { val book = epub(a, f); { onTitle(book.first); bookView(a, f, book.second) } }
                    "pptx" -> { val t = TextOut.plain(f) ?: ""; { textView(a, t) } }
                    else -> { val html = docxHtml(a, f); { htmlView(a, f, html) } }
                }
            } catch (e: Throwable) { { a.label(L.t("No se pudo abrir este documento", "Couldn't open this document") + "\n\n" + (e.message ?: ""), 15f, Pal.text).apply { gravity = Gravity.CENTER; setPadding(30.dp, 0, 30.dp, 0) } } }
            Ops.main.post {
                box.removeView(spin)
                val view = v()
                box.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
                view.alpha = 0f; view.animate().alpha(1f).setDuration(250).start()
            }
        }
        return box
    }

    // ---------- Word ----------
    internal fun docxHtml(a: Activity, f: File): String = ZipFile(f).use { z ->
        if (extOf(f.name) == "odt") return@use "<p>" + (TextOut.plain(f) ?: "").replace("&", "&amp;").replace("<", "&lt;").replace("\n", "</p><p>") + "</p>"
        // imágenes: rId -> archivo
        val rels = HashMap<String, String>()
        z.getEntry("word/_rels/document.xml.rels")?.let { e ->
            Regex("<Relationship[^>]*Id=\"([^\"]+)\"[^>]*Target=\"([^\"]+)\"").findAll(z.getInputStream(e).bufferedReader().readText()).forEach { rels[it.groupValues[1]] = it.groupValues[2] }
        }
        val imgDir = File(a.cacheDir, "docimg").apply { deleteRecursively(); mkdirs() }
        val p = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
        p.setInput(z.getInputStream(z.getEntry("word/document.xml")).reader())
        val out = StringBuilder()
        val para = StringBuilder()
        var b = false; var i = false; var u = false; var head = 0; var list = false
        var inTbl = 0; var cell = StringBuilder(); val row = ArrayList<String>()
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "w:p" -> { para.clear(); head = 0; list = false }
                    "w:pStyle" -> { val v = p.getAttributeValue(null, "w:val") ?: ""; Regex("(?i)(heading|título|titulo|ttulo)\\s*(\\d)").find(v)?.let { head = it.groupValues[2].toIntOrNull()?.coerceIn(1, 4) ?: 0 }; if (v.equals("Title", true)) head = 1 }
                    "w:numPr" -> list = true
                    "w:r" -> { b = false; i = false; u = false }
                    "w:b" -> b = p.getAttributeValue(null, "w:val") != "0"
                    "w:i" -> i = p.getAttributeValue(null, "w:val") != "0"
                    "w:u" -> u = p.getAttributeValue(null, "w:val") != "none"
                    "w:tab" -> para.append("&nbsp;&nbsp;&nbsp;&nbsp;")
                    "w:br" -> para.append("<br>")
                    "w:t" -> {
                        val t = esc(p.nextText())
                        var s = t
                        if (u) s = "<u>$s</u>"; if (i) s = "<i>$s</i>"; if (b) s = "<b>$s</b>"
                        para.append(s)
                    }
                    "a:blip" -> {
                        val id = p.getAttributeValue(null, "r:embed")
                        rels[id]?.let { target ->
                            val e = z.getEntry("word/" + target.removePrefix("/word/").removePrefix("./")) ?: z.getEntry(target.removePrefix("/"))
                            if (e != null) {
                                val img = File(imgDir, e.name.substringAfterLast('/'))
                                z.getInputStream(e).use { inp -> img.outputStream().use { inp.copyTo(it) } }
                                para.append("<img src=\"${img.absolutePath}\">")
                            }
                        }
                    }
                    "w:tbl" -> inTbl++
                    "w:tc" -> cell.clear()
                    "w:tr" -> row.clear()
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "w:p" -> {
                        val txt = para.toString()
                        if (inTbl > 0) { if (cell.isNotEmpty()) cell.append(" "); cell.append(txt) }
                        else when {
                            head > 0 -> out.append("<h$head>$txt</h$head>")
                            list -> out.append("&nbsp;&nbsp;•&nbsp;$txt<br>")
                            txt.isBlank() -> out.append("<br>")
                            else -> out.append("<p>$txt</p>")
                        }
                    }
                    "w:tc" -> row.add(cell.toString())
                    "w:tr" -> out.append("<p>").append(row.joinToString("&nbsp;&nbsp;│&nbsp;&nbsp;")).append("</p>")
                    "w:tbl" -> { inTbl--; out.append("<br>") }
                }
            }
        }
        out.toString()
    }

    private fun imageGetter(a: Activity, base: (String) -> ByteArray?): Html.ImageGetter = Html.ImageGetter { src ->
        try {
            val bytes = base(src) ?: return@ImageGetter null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var s = 1; while (o.outWidth / s > 1400) s *= 2
            val bm: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return@ImageGetter null
            val max = a.resources.displayMetrics.widthPixels - 40.dp
            val w = minOf(max, bm.width * 2); val h = bm.height * w / bm.width
            BitmapDrawable(a.resources, bm).apply { setBounds(0, 0, w, h) } as Drawable
        } catch (_: Exception) { null }
    }

    private fun htmlView(a: Activity, f: File, html: String): View {
        val tv = a.label("", textSize, Pal.text).apply {
            setLineSpacing(0f, 1.3f); setTextIsSelectable(true); setPadding(20.dp, 80.dp, 20.dp, 60.dp)
            movementMethod = LinkMovementMethod.getInstance()
            setLinkTextColor(Pal.accent)
        }
        tv.text = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY, imageGetter(a) { src -> File(src).takeIf { it.exists() }?.readBytes() }, null)
        return ScrollView(a).apply { addView(tv) }
    }

    private fun textView(a: Activity, t: String): View {
        val tv = a.label(t, textSize, Pal.text).apply { setLineSpacing(0f, 1.3f); setTextIsSelectable(true); setPadding(20.dp, 80.dp, 20.dp, 60.dp) }
        return ScrollView(a).apply { addView(tv) }
    }

    // ---------- Excel ----------
    class Sheet(val name: String, val rows: List<List<String>>)

    fun unesc(t: String) = Regex("&#(x?)([0-9a-fA-F]+);").replace(t) { m -> (if (m.groupValues[1].isEmpty()) m.groupValues[2].toIntOrNull() else m.groupValues[2].toIntOrNull(16))?.let { String(Character.toChars(it)) } ?: m.value }
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    fun xlsxSheets(f: File): List<Sheet> = ZipFile(f).use { z ->
        val shared = z.getEntry("xl/sharedStrings.xml")?.let { e ->
            Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(z.getInputStream(e).bufferedReader().readText())
                .map { m -> unesc(Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(m.groupValues[1]).joinToString("") { it.groupValues[1] }) }.toList()
        } ?: emptyList()
        val names = z.getEntry("xl/workbook.xml")?.let { e -> Regex("<sheet [^>]*name=\"([^\"]+)\"").findAll(z.getInputStream(e).bufferedReader().readText()).map { unesc(it.groupValues[1]) }.toList() } ?: emptyList()
        val files = z.entries().toList().map { it.name }.filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }.sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        files.mapIndexed { n, name ->
            val x = z.getInputStream(z.getEntry(name)).bufferedReader().readText()
            val rows = ArrayList<List<String>>()
            for (row in Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(x)) {
                val cells = HashMap<Int, String>()
                Regex("<c([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).forEachIndexed { idx, c ->
                    val attrs = c.groupValues[1]; val body = c.groupValues[2]
                    val col = Regex("r=\"([A-Z]+)\\d+\"").find(attrs)?.groupValues?.get(1)?.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) }?.minus(1) ?: idx
                    cells[col] = when {
                        attrs.contains("t=\"s\"") -> Regex("<v>(\\d+)</v>").find(body)?.groupValues?.get(1)?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                        attrs.contains("t=\"inlineStr\"") -> unesc(Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1) ?: "")
                        else -> Regex("<v>(.*?)</v>").find(body)?.groupValues?.get(1)?.takeIf { it.isNotEmpty() }?.let { v -> v.toDoubleOrNull()?.let { d -> if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else "%.4f".format(d).trimEnd('0').trimEnd('.', ',') } ?: unesc(v) }
                            ?: Regex("<f[^>]*>(.*?)</f>").find(body)?.groupValues?.get(1)?.let { "=" + unesc(it) } ?: ""
                    }
                }
                val max = (cells.keys.maxOrNull() ?: -1).coerceAtMost(60)
                rows.add((0..max).map { cells[it] ?: "" })
                if (rows.size > 3000) break
            }
            Sheet(names.getOrNull(n) ?: L.t("Hoja ", "Sheet ") + (n + 1), rows)
        }
    }

    private fun colName(i: Int): String { var n = i + 1; val sb = StringBuilder(); while (n > 0) { val r = (n - 1) % 26; sb.insert(0, ('A' + r)); n = (n - 1) / 26 }; return sb.toString() }

    private fun sheetsView(a: Activity, sheets: List<Sheet>): View {
        val col = a.vbox().apply { setPadding(0, 72.dp, 0, 0) }
        val tabs = a.hbox().apply { setPadding(10.dp, 6.dp, 10.dp, 8.dp) }
        val holder = FrameLayout(a)
        fun show(i: Int) {
            for (k in 0 until tabs.childCount) (tabs.getChildAt(k) as TextView).apply { val on = k == i; setTextColor(if (on) Color.WHITE else Pal.text); background = ripple(round(if (on) Pal.accent else Pal.card, 14f), 14f) }
            holder.removeAllViews(); holder.addView(table(a, sheets[i]), FrameLayout.LayoutParams(MATCH, MATCH))
        }
        sheets.forEachIndexed { i, s -> tabs.addView(a.label(s.name, 13.5f, Pal.text, true).apply { setPadding(14.dp, 8.dp, 14.dp, 8.dp); setOnClickListener { show(i) } }, lp(WRAP, WRAP).m(r = 6.dp)) }
        if (sheets.size > 1) col.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }, lp(MATCH, WRAP))
        col.addView(holder, lp(MATCH, 0, 1f))
        if (sheets.isNotEmpty()) show(0)
        return col
    }

    private fun table(a: Activity, s: Sheet): View {
        val t = TableLayout(a).apply { setPadding(8.dp, 0, 8.dp, 40.dp) }
        val width = (s.rows.maxOfOrNull { it.size } ?: 0)
        val line = if (Pal.dark) 0xFF2A2F3A.toInt() else 0xFFDCE1EA.toInt()
        fun cell(text: String, head: Boolean, first: Boolean) = a.label(text, textSize - 2f, if (head) Pal.sub else Pal.text, head || first, 3).apply {
            setPadding(10.dp, 8.dp, 10.dp, 8.dp); maxWidth = 260.dp; minWidth = if (head) 44.dp else 70.dp
            background = android.graphics.drawable.GradientDrawable().apply { setColor(if (head) Pal.card2 else if (first) Pal.accentSoft else Pal.card); setStroke(1, line) }
            setTextIsSelectable(!head)
        }
        t.addView(TableRow(a).apply { addView(cell("", true, false)); for (c in 0 until width) addView(cell(colName(c), true, false)) })
        s.rows.forEachIndexed { r, row ->
            t.addView(TableRow(a).apply {
                addView(cell("${r + 1}", true, false))
                for (c in 0 until width) addView(cell(row.getOrElse(c) { "" }, false, r == 0))
            })
        }
        return ScrollView(a).apply { addView(HorizontalScrollView(a).apply { addView(t) }) }
    }

    // ---------- Libros EPUB ----------
    class Chapter(val href: String, val title: String)

    private fun epub(a: Activity, f: File): Pair<String, List<Chapter>> = ZipFile(f).use { z ->
        val container = z.getInputStream(z.getEntry("META-INF/container.xml")).bufferedReader().readText()
        val opfPath = Regex("full-path=\"([^\"]+)\"").find(container)!!.groupValues[1]
        val base = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val opf = z.getInputStream(z.getEntry(opfPath)).bufferedReader().readText()
        val title = Regex("<dc:title[^>]*>(.*?)</dc:title>", RegexOption.DOT_MATCHES_ALL).find(opf)?.groupValues?.get(1)?.trim() ?: f.nameWithoutExtension
        val items = HashMap<String, String>()
        Regex("<item\\s[^>]*>").findAll(opf).forEach { m ->
            val t = m.value
            val id = Regex("id=\"([^\"]+)\"").find(t)?.groupValues?.get(1); val href = Regex("href=\"([^\"]+)\"").find(t)?.groupValues?.get(1)
            if (id != null && href != null) items[id] = base + java.net.URLDecoder.decode(href, "UTF-8")
        }
        val spine = Regex("<itemref[^>]*idref=\"([^\"]+)\"").findAll(opf).mapNotNull { items[it.groupValues[1]] }.toList()
        title to spine.mapIndexed { i, h -> Chapter(h, L.t("Capítulo ", "Chapter ") + (i + 1)) }
    }

    private fun resolve(base: String, src: String): String {
        val parts = (base.substringBeforeLast('/', "") + "/" + src).split('/').filter { it.isNotEmpty() && it != "." }
        val out = ArrayList<String>(); for (p in parts) if (p == "..") { if (out.isNotEmpty()) out.removeAt(out.size - 1) } else out.add(p)
        return out.joinToString("/")
    }

    private fun bookView(a: Activity, f: File, chapters: List<Chapter>): View {
        val rv = RecyclerView(a)
        val zip = ZipFile(f)
        val key = "book_" + f.absolutePath.hashCode()
        rv.layoutManager = LinearLayoutManager(a)
        rv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = chapters.size
            override fun onCreateViewHolder(p: ViewGroup, t: Int) = object : RecyclerView.ViewHolder(a.label("", textSize, Pal.text).apply {
                setLineSpacing(0f, 1.4f); setPadding(22.dp, 24.dp, 22.dp, 24.dp); setTextIsSelectable(true)
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            }) {}
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
                val tv = h.itemView as TextView
                if (i == 0) tv.setPadding(22.dp, 84.dp, 22.dp, 24.dp) else tv.setPadding(22.dp, 24.dp, 22.dp, 24.dp)
                val c = chapters[i]
                tv.text = try {
                    var x = zip.getInputStream(zip.getEntry(c.href)).bufferedReader().readText()
                    x = x.substringAfter("<body", x).substringAfter('>').substringBefore("</body>")
                    x = x.replace(Regex("<(script|style)[^>]*>.*?</\\1>", RegexOption.DOT_MATCHES_ALL), "")
                        .replace(Regex("<image[^>]*xlink:href=\"([^\"]+)\"[^>]*/?>"), "<img src=\"$1\">")
                    Html.fromHtml(x, Html.FROM_HTML_MODE_LEGACY, imageGetter(a) { src -> zip.getEntry(resolve(c.href, src))?.let { e -> zip.getInputStream(e).use { it.readBytes() } } }, null)
                } catch (_: Exception) { "" }
            }
        }
        // seguir leyendo donde te quedaste
        val pos = Prefs.sp.getInt(key, 0)
        rv.post { (rv.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(pos, 0) }
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(v: RecyclerView, dx: Int, dy: Int) { Prefs.sp.edit().putInt(key, (v.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition().coerceAtLeast(0)).apply() }
        })
        return rv
    }
}

@Suppress("unused") private fun LinearLayout.n() {}
@Suppress("unused") private val keepTf = Typeface.DEFAULT
