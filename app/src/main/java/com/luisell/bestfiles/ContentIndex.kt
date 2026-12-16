package com.luisell.bestfiles

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * El texto de adentro de los documentos, para buscar palabras dentro de ellos.
 * La primera vez se lee cada documento y se guarda su texto en la memoria de la app;
 * las siguientes búsquedas son rápidas (solo se vuelve a leer si el archivo cambió).
 */
object ContentIndex {
    const val MAX = 40_000
    val EXT = TEXT_EXT + setOf("pdf", "docx", "odt", "pptx", "xlsx", "ods", "odp", "epub", "rtf")
    private var dir: File? = null
    fun init(c: android.content.Context) { if (dir == null) dir = File(c.filesDir, "contenido").apply { mkdirs() } }

    private fun key(f: File): File? {
        val d = dir ?: return null
        val h = MessageDigest.getInstance("MD5").digest(f.absolutePath.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(d, "$h.txt")
    }

    /** ¿Ya está leído (y no cambió)? */
    fun cached(f: File): String? {
        val k = key(f) ?: return null
        if (!k.exists()) return null
        return try {
            val all = k.readText()
            val nl = all.indexOf('\n'); if (nl < 0) return null
            if (all.substring(0, nl) != "${f.lastModified()}|${f.length()}") null else all.substring(nl + 1)
        } catch (_: Exception) { null }
    }

    /** Texto del documento (de la memoria o leyéndolo ahora) */
    fun text(f: File): String? {
        cached(f)?.let { return it }
        val t = extract(f) ?: return null
        key(f)?.let { k -> try { k.writeText("${f.lastModified()}|${f.length()}\n$t") } catch (_: Exception) {} }
        return t
    }

    fun extract(f: File): String? = try {
        val e = extOf(f.name)
        when {
            f.length() > 60_000_000 -> null
            e == "html" || e == "htm" || e == "xml" && f.length() < 3_000_000 -> stripTags(f.readText()).take(MAX)
            e in TEXT_EXT -> f.inputStream().use { s -> String(s.readNBytes2(MAX * 2), Charsets.UTF_8) }.take(MAX)
            e == "pdf" -> pdf(f)
            e == "epub" -> zipXml(f) { it.endsWith(".xhtml") || it.endsWith(".html") || it.endsWith(".htm") }
            e == "ods" || e == "odp" -> zipXml(f) { it == "content.xml" }
            e == "rtf" -> f.readText().take(MAX * 3).replace(Regex("\\\\[a-z]+-?\\d* ?|[{}]"), " ").replace(Regex("\\s+"), " ").take(MAX)
            else -> TextOut.plain(f)?.take(MAX)
        }
    } catch (_: Throwable) { null }

    /** PDF: el texto que trae escrito (los escaneados no tienen texto) */
    private fun pdf(f: File): String? {
        try {
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(f).use { d ->
                val st = com.tom_roush.pdfbox.text.PDFTextStripper().apply { startPage = 1; endPage = minOf(d.numberOfPages, 60) }
                return st.getText(d).replace(Regex("[ \\t]+"), " ").take(MAX)
            }
        } catch (_: Throwable) {}
        return TextOut.pdfText(f)?.take(MAX)
    }

    private fun zipXml(f: File, pick: (String) -> Boolean): String = ZipFile(f).use { z ->
        val sb = StringBuilder()
        for (e in z.entries().toList().filter { !it.isDirectory && pick(it.name) }.sortedBy { it.name }) {
            sb.append(stripTags(z.getInputStream(e).bufferedReader().readText())).append('\n')
            if (sb.length > MAX) break
        }
        sb.toString().take(MAX)
    }

    private fun stripTags(x: String) = DocView.unesc(x.replace(Regex("(?s)<(script|style)[^>]*>.*?</\\1>"), " ").replace(Regex("</(p|div|h\\d|li|tr|text:p|br)>|<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), " "))
        .replace(Regex("[ \\t]+"), " ").replace(Regex("\n\\s*\n+"), "\n").trim()

    /** ¿El texto tiene todas las palabras? Devuelve un pedacito alrededor de la primera, o null */
    fun match(t: String, words: List<String>): String? {
        val n = normText(t)
        if (words.any { !n.contains(it) }) return null
        val at = n.indexOf(words[0])
        // norm() quita acentos sin cambiar el largo, así que las posiciones coinciden
        val from = maxOf(0, at - 40); val to = minOf(t.length, at + words[0].length + 60)
        val snip = t.substring(from, to).replace(Regex("\\s+"), " ").trim()
        return (if (from > 0) "…" else "") + snip + (if (to < t.length) "…" else "")
    }

    /** Sin mayúsculas ni acentos, letra por letra (el largo queda igual que el original) */
    fun normText(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) { val lo = ch.lowercaseChar(); sb.append(if (lo.code < 128) lo else java.text.Normalizer.normalize(lo.toString(), java.text.Normalizer.Form.NFD).firstOrNull() ?: lo) }
        return sb.toString()
    }

    fun clear() { dir?.listFiles()?.forEach { it.delete() } }
    fun size(): Long = dir?.listFiles()?.sumOf { it.length() } ?: 0L
}
