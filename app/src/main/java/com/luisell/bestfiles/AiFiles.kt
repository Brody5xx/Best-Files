package com.luisell.bestfiles

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.File
import java.util.zip.ZipFile

/** Saca el texto de un archivo: texto, PDF y fotos (leyendo las letras), Word, Excel y PowerPoint */
object TextOut {
    const val MAX = 24000

    fun canRead(f: File): Boolean {
        val k = kindOf(f.name, false)
        return k == Kind.TEXT || k == Kind.PDF || k == Kind.IMAGE || extOf(f.name) in setOf("docx", "xlsx", "pptx", "odt")
    }

    fun read(c: Context, f: File, progress: (String) -> Unit): String {
        val k = kindOf(f.name, false)
        val e = extOf(f.name)
        return when {
            k == Kind.TEXT -> f.inputStream().use { s -> String(s.readNBytes2(MAX * 3), Charsets.UTF_8) }.take(MAX)
            k == Kind.IMAGE -> ocr(Thumbs.decodeSampled(f, 1600, 1600) ?: return "")
            k == Kind.PDF -> ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r ->
                    val sb = StringBuilder()
                    val n = minOf(r.pageCount, 15)
                    for (i in 0 until n) {
                        progress(L.t("Leyendo página ${i + 1} de $n...", "Reading page ${i + 1} of $n..."))
                        r.openPage(i).use { p ->
                            val w = 1500; val h = (w * p.height.toFloat() / p.width).toInt()
                            val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); bm.eraseColor(Color.WHITE)
                            p.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            sb.append(ocr(bm)).append("\n\n"); bm.recycle()
                        }
                        if (sb.length > MAX) break
                    }
                    if (r.pageCount > n) sb.append(L.t("\n(Solo se leyeron las primeras $n páginas)", "\n(Only the first $n pages were read)"))
                    sb.toString().take(MAX)
                }
            }
            e == "docx" || e == "odt" -> xmlText(f, if (e == "docx") listOf("word/document.xml") else listOf("content.xml"))
            e == "pptx" -> xmlText(f, ZipFile(f).use { z -> z.entries().toList().map { it.name }.filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }.sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 } })
            e == "xlsx" -> xlsx(f)
            else -> ""
        }
    }

    private fun xmlText(f: File, parts: List<String>): String = ZipFile(f).use { z ->
        val sb = StringBuilder()
        for (p in parts) {
            val e = z.getEntry(p) ?: continue
            val x = z.getInputStream(e).bufferedReader().readText()
            sb.append(x.replace(Regex("</w:p>|</a:p>|</text:p>|</si>"), "\n").replace(Regex("<[^>]+>"), "")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")).append("\n")
            if (sb.length > MAX) break
        }
        sb.toString().replace(Regex("\n{3,}"), "\n\n").trim().take(MAX)
    }

    /** Excel: hojas con sus filas y columnas */
    private fun xlsx(f: File): String = ZipFile(f).use { z ->
        fun unesc(t: String) = t.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
        val shared = z.getEntry("xl/sharedStrings.xml")?.let { e ->
            Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(z.getInputStream(e).bufferedReader().readText())
                .map { m -> unesc(Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(m.groupValues[1]).joinToString("") { it.groupValues[1] }) }.toList()
        } ?: emptyList()
        val sb = StringBuilder()
        val sheets = z.entries().toList().map { it.name }.filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }.sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for ((n, name) in sheets.withIndex()) {
            if (sheets.size > 1) sb.append(L.t("Hoja ", "Sheet ")).append(n + 1).append(":\n")
            val x = z.getInputStream(z.getEntry(name)).bufferedReader().readText()
            for (row in Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL).findAll(x)) {
                val cells = Regex("<c([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1]).map { c ->
                    val attrs = c.groupValues[1]; val body = c.groupValues[2]
                    when {
                        attrs.contains("t=\"s\"") -> Regex("<v>(\\d+)</v>").find(body)?.groupValues?.get(1)?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                        attrs.contains("t=\"inlineStr\"") -> unesc(Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1) ?: "")
                        else -> Regex("<v>(.*?)</v>").find(body)?.groupValues?.get(1) ?: ""
                    }
                }.toList()
                if (cells.any { it.isNotBlank() }) sb.append(cells.joinToString("\t")).append("\n")
                if (sb.length > MAX) break
            }
        }
        sb.toString().trim().take(MAX)
    }

    val SEARCH_EXT = TEXT_EXT + setOf("pdf", "docx", "odt", "pptx", "xlsx")

    /** Texto rápido (sin leer letras de imágenes) para buscar dentro de los documentos */
    fun plain(f: File): String? = try {
        val e = extOf(f.name)
        when {
            e in TEXT_EXT -> if (f.length() > 3_000_000) null else f.readText()
            e == "docx" -> xmlText(f, listOf("word/document.xml"))
            e == "odt" -> xmlText(f, listOf("content.xml"))
            e == "pptx" -> xmlText(f, ZipFile(f).use { z -> z.entries().toList().map { it.name }.filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") } })
            e == "xlsx" -> xlsx(f)
            e == "pdf" -> pdfText(f)
            else -> null
        }
    } catch (_: Throwable) { null }

    /** Saca el texto que el PDF trae escrito (no lee PDF escaneados) */
    fun pdfText(f: File): String? {
        if (f.length() > 25_000_000) return null
        val b = f.readBytes()
        val s = String(b, Charsets.ISO_8859_1)
        val out = StringBuilder()
        var i = 0
        while (true) {
            val st = s.indexOf("stream", i); if (st < 0) break
            var ds = st + 6; if (s.getOrNull(ds) == '\r') ds++; if (s.getOrNull(ds) == '\n') ds++
            val en = s.indexOf("endstream", ds); if (en < 0) break
            val dict = s.substring(maxOf(0, st - 300), st)
            val raw = b.copyOfRange(ds, en)
            val data = if (dict.contains("FlateDecode")) try {
                val inf = java.util.zip.Inflater(); inf.setInput(raw); val bo = java.io.ByteArrayOutputStream(); val buf = ByteArray(32768)
                while (!inf.finished()) { val n = inf.inflate(buf); if (n == 0) break; bo.write(buf, 0, n) }; inf.end(); bo.toByteArray()
            } catch (_: Exception) { null } else if (dict.contains("Filter")) null else raw
            if (data != null) {
                val t = String(data, Charsets.ISO_8859_1)
                if (t.contains("Tj") || t.contains("TJ")) {
                    Regex("\\((.*?)(?<!\\\\)\\)").findAll(t).forEach { m -> out.append(m.groupValues[1].replace("\\(", "(").replace("\\)", ")")) }
                    out.append(' ')
                }
            }
            i = en + 9
            if (out.length > 200_000) break
        }
        return out.toString().takeIf { it.isNotBlank() }
    }

    private val reader by lazy { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }
    fun ocr(bm: Bitmap): String = try { Tasks.await(reader.process(InputImage.fromBitmap(bm, 0))).text } catch (_: Exception) { "" }
}

private fun java.io.InputStream.readNBytes2(n: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384); var left = n
    while (left > 0) { val r = read(buf, 0, minOf(buf.size, left)); if (r < 0) break; out.write(buf, 0, r); left -= r }
    return out.toByteArray()
}

/** Pantalla: preguntarle a la IA sobre un archivo */
class AiScreen(a: MainActivity, private val file: File) : Screen(a) {
    override val view = FrameLayout(a)
    private var text = ""
    private val msgs = ArrayList<Pair<String, String>>()
    private val chat = a.vbox()
    private val sv = ScrollView(a)
    private val status = a.label(L.t("Leyendo el archivo...", "Reading the file..."), 13.5f, Pal.sub)
    private val input = a.inputField("", L.t("Pregunta algo sobre el archivo", "Ask something about the file"))
    private var busy = false

    private val actions = listOf(
        "summary" to L.t("Resumir", "Summarize"),
        "simple" to L.t("Explicar fácil", "Explain simply"),
        "points" to L.t("Puntos clave", "Key points"),
        "es" to L.t("Traducir al español", "Translate to Spanish"),
        "en" to L.t("Traducir al inglés", "Translate to English"),
        "zh" to L.t("Traducir al chino", "Translate to Chinese"),
        "todo" to L.t("Qué tengo que hacer", "What I need to do"),
    )

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox(); tc.addView(a.label(L.t("IA", "AI") + "  ·  " + file.name, 18f, Pal.text, true, 1), lp(MATCH, WRAP)); tc.addView(status, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        // botones rápidos
        val row = a.hbox().apply { setPadding(14.dp, 2.dp, 14.dp, 8.dp) }
        actions.forEach { (id, t) ->
            row.addView(a.label(t, 13.5f, Pal.accent, true).apply {
                setPadding(14.dp, 9.dp, 14.dp, 9.dp); background = ripple(round(Pal.accentSoft, 16f), 16f)
                setOnClickListener { quick(id, t) }; press()
            }, lp(WRAP, WRAP).m(r = 8.dp))
        }
        outer.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) }, lp(MATCH, WRAP))
        chat.setPadding(14.dp, 6.dp, 14.dp, 20.dp)
        sv.addView(chat)
        outer.addView(sv, lp(MATCH, 0, 1f))
        val ib = a.hbox().apply { background = round(Pal.card, 20f); setPadding(14.dp, 0, 6.dp, 0) }
        input.background = null; input.setPadding(4.dp, 15.dp, 8.dp, 15.dp); input.imeOptions = EditorInfo.IME_ACTION_SEND
        input.setOnEditorActionListener { _, _, _ -> sendInput(); true }
        ib.addView(input, lp(0, WRAP, 1f))
        ib.addView(a.iconBtn("upload", Pal.accent) { sendInput() })
        outer.addView(ib, lp(MATCH, WRAP).m(12.dp, 6.dp, 12.dp, 12.dp))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        bubble(false, L.t("Hola. Puedo resumir, explicar, traducir o responder preguntas sobre \"${file.name}\". Toca un botón de arriba o escribe tu pregunta.",
            "Hi. I can summarize, explain, translate or answer questions about \"${file.name}\". Tap a button above or type your question."))
        Ops.io.execute {
            val t = try { TextOut.read(a, file) { s -> Ops.main.post { status.text = s } } } catch (e: Exception) { "" }
            Ops.main.post {
                text = t
                status.text = if (t.isBlank()) L.t("No se encontró texto en este archivo", "No text found in this file") else L.t("Listo  ·  ${t.length} letras leídas", "Ready  ·  ${t.length} characters read")
                if (t.isNotBlank()) addPreview(t)
            }
        }
    }

    private fun addPreview(t: String) {
        val box = a.vbox().apply { background = round(Pal.card, 16f); setPadding(14.dp, 12.dp, 14.dp, 12.dp) }
        box.addView(a.label(L.t("Texto del archivo (toca para ver más)", "File text (tap to see more)"), 12f, Pal.sub, true), lp(MATCH, WRAP))
        val tv = a.label(t.take(400), 13f, Pal.text, lines = 5).apply { setTextIsSelectable(false) }
        box.addView(tv, lp(MATCH, WRAP).m(t = 6.dp))
        var open = false
        box.setOnClickListener { open = !open; tv.maxLines = if (open) Int.MAX_VALUE else 5; tv.text = if (open) t else t.take(400) }
        chat.addView(box, 1, lp(MATCH, WRAP).m(t = 8.dp))
        box.popIn(0, 10f)
    }

    private fun system() = "You are a helpful assistant inside a file manager app. The user shares the content of a file named \"${file.name}\". " +
        "Answer clearly and simply, using short paragraphs and \"- \" bullets when useful. Do not use markdown headings, tables or asterisks. " +
        "Answer in ${if (L.es) "Spanish" else "English"} unless asked to translate. If the content doesn't include the answer, say so.\n\nFILE CONTENT:\n" + text.take(TextOut.MAX)

    private fun quick(id: String, label: String) {
        val q = when (id) {
            "summary" -> "Summarize this file in a few short paragraphs."
            "simple" -> "Explain what this file says in very simple words, as if to a beginner."
            "points" -> "List the key points of this file as short bullets."
            "es" -> "Translate the full content to Spanish. Output only the translation."
            "en" -> "Translate the full content to English. Output only the translation."
            "zh" -> "Translate the full content to Simplified Chinese. Output only the translation."
            else -> "List any tasks, dates, deadlines, amounts or actions the reader needs to do, as short bullets."
        }
        ask(label, q)
    }

    private fun sendInput() {
        val q = input.text.toString().trim(); if (q.isEmpty()) return
        input.setText(""); ask(q, q)
    }

    private fun ask(show: String, q: String) {
        if (busy) return
        if (text.isBlank()) { a.toast(L.t("Espera a que termine de leer el archivo", "Wait until the file is read")); return }
        busy = true
        bubble(true, show)
        val thinking = bubble(false, "...")
        val dots = ValueAnimator.ofInt(0, 3).apply { duration = 900; repeatCount = ValueAnimator.INFINITE; addUpdateListener { thinking.text = L.t("Pensando", "Thinking") + ".".repeat(1 + it.animatedValue as Int) }; start() }
        msgs.add("user" to q)
        Thread {
            val r = Ai.chat(system(), msgs.takeLast(8))
            Ops.main.post {
                dots.cancel(); busy = false
                if (r == null) { msgs.removeAt(msgs.size - 1); thinking.text = L.t("La IA no respondió. Revisa el internet y vuelve a intentar.", "The AI didn't answer. Check the internet and try again."); return@post }
                msgs.add("assistant" to r)
                thinking.text = clean(r)
                addTools(thinking, r)
                sv.post { sv.smoothScrollTo(0, thinking.top) }
            }
        }.start()
    }

    private fun clean(s: String): CharSequence {
        val b = SpannableStringBuilder()
        s.replace(Regex("^#+\\s*", RegexOption.MULTILINE), "").lines().forEach { line ->
            var l = line
            val start = b.length
            val bold = Regex("\\*\\*(.+?)\\*\\*").containsMatchIn(l)
            l = l.replace(Regex("\\*\\*(.+?)\\*\\*"), "$1").replace(Regex("^\\s*[*•]\\s+"), "- ")
            b.append(l).append("\n")
            if (bold && l.length < 80) b.setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, b.length - 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return b.trim()
    }

    private fun bubble(me: Boolean, t: String): TextView {
        val tv = a.label(t, 15f, if (me) Color.WHITE else Pal.text).apply {
            setLineSpacing(0f, 1.25f); setTextIsSelectable(!me)
            background = round(if (me) Pal.accent else Pal.card, 18f); setPadding(16.dp, 12.dp, 16.dp, 16.dp)
        }
        val wrap = FrameLayout(a)
        wrap.addView(tv, FrameLayout.LayoutParams(WRAP, WRAP, if (me) Gravity.END else Gravity.START).apply { if (me) leftMargin = 50.dp else rightMargin = 20.dp })
        chat.addView(wrap, lp(MATCH, WRAP).m(t = 10.dp))
        wrap.popIn(0, 10f)
        sv.post { sv.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    private fun addTools(tv: TextView, r: String) {
        val row = a.hbox()
        fun b(icon: String, t: String, f: () -> Unit) = row.addView(a.hbox().apply {
            setPadding(10.dp, 6.dp, 12.dp, 6.dp); background = ripple(null, 12f); setOnClickListener { f() }
            addView(ImageView(a).apply { setImageDrawable(Ic(icon, Pal.sub)) }, lp(16.dp, 16.dp).m(r = 6.dp))
            addView(a.label(t, 12.5f, Pal.sub))
        })
        b("copy", L.t("Copiar", "Copy")) { (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("ia", tv.text)); a.toast(L.t("Copiado", "Copied")) }
        b("share", L.t("Compartir", "Share")) { a.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, tv.text.toString()), null)) }
        b("text", L.t("Guardar .txt", "Save .txt")) {
            val dir = file.parentFile ?: Storage.root
            val f = Ops.unique(dir, file.nameWithoutExtension + L.t(" (IA).txt", " (AI).txt"))
            f.writeText(tv.text.toString()); Ops.scan(a, listOf(f))
            Snack.show(view, L.t("Guardado: ", "Saved: ") + f.name, L.t("Abrir", "Open")) { ViewerActivity.open(a, f) }
        }
        (tv.parent as FrameLayout).let { p ->
            val idx = chat.indexOfChild(p)
            chat.addView(row, idx + 1, lp(MATCH, WRAP).m(t = 2.dp))
        }
        if (r.isEmpty()) Unit
    }
}
