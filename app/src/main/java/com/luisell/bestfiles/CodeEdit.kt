package com.luisell.bestfiles

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.widget.EditText

/**
 * Caja de texto para leer y editar archivos de texto y código:
 *  - Números de línea a la izquierda.
 *  - Colores para el código (palabras clave, textos, comentarios, números).
 *  - Deshacer y rehacer.
 *  - Buscar (marca lo encontrado) y reemplazar.
 */
class CodeEdit(c: Context, private val ext: String) : EditText(c) {
    var numbers = true
        set(v) { field = v; updatePad() }
    private val gutterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textAlign = Paint.Align.RIGHT }
    private val linePaint = Paint().apply { strokeWidth = 1f }
    private var gutterW = 0
    private var basePadL = 0
    private val code = Syntax.rulesFor(ext)

    // ---- deshacer / rehacer ----
    private class Change(val start: Int, val before: CharSequence, val after: CharSequence, val time: Long)
    private val undo = ArrayDeque<Change>(); private val redo = ArrayDeque<Change>()
    private var applying = false
    private var pendBefore: CharSequence = ""; private var pendStart = 0
    var onChanged: (() -> Unit)? = null

    // ---- buscar ----
    private val found = ArrayList<IntRange>()
    var current = -1; private set
    private var query = ""

    init {
        typeface = Typeface.MONOSPACE
        setHorizontallyScrolling(false)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                if (applying) return
                pendStart = start; pendBefore = s.subSequence(start, start + count).toString()
            }
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                if (applying) return
                val after = s.subSequence(start, start + count).toString()
                val now = System.currentTimeMillis()
                val last = undo.lastOrNull()
                // se juntan las letras seguidas escritas rápido en un solo "deshacer"
                if (last != null && now - last.time < 900 && pendBefore.isEmpty() && last.before.isEmpty() && start == last.start + last.after.length && !after.contains('\n') && after.length == 1) {
                    undo.removeLast(); undo.addLast(Change(last.start, "", last.after.toString() + after, now))
                } else undo.addLast(Change(pendStart, pendBefore, after, now))
                if (undo.size > 400) undo.removeFirst()
                redo.clear()
            }
            override fun afterTextChanged(s: Editable) {
                if (!applying) onChanged?.invoke()
                updatePad()
                removeCallbacks(colorize); postDelayed(colorize, 250)
            }
        })
    }

    fun canUndo() = undo.isNotEmpty()
    fun canRedo() = redo.isNotEmpty()
    fun undo() { val c = undo.removeLastOrNull() ?: return; applying = true; text.replace(c.start, c.start + c.after.length, c.before); applying = false; setSelection((c.start + c.before.length).coerceAtMost(text.length)); redo.addLast(c); onChanged?.invoke() }
    fun redo() { val c = redo.removeLastOrNull() ?: return; applying = true; text.replace(c.start, c.start + c.before.length, c.after); applying = false; setSelection((c.start + c.after.length).coerceAtMost(text.length)); undo.addLast(c); onChanged?.invoke() }
    fun resetHistory() { undo.clear(); redo.clear() }

    // ---- colores ----
    private val colorize = Runnable { paintSyntax() }
    fun paintSyntax() {
        val t = text ?: return
        t.getSpans(0, t.length, SynSpan::class.java).forEach { t.removeSpan(it) }
        if (code == null || t.length > 300_000) return
        val dark = Pal.dark
        for ((rx, kind) in code) for (m in rx.findAll(t)) {
            val col = Syntax.color(kind, dark)
            val g = if (m.groups.size > 1 && m.groups[1] != null) m.groups[1]!!.range else m.range
            t.setSpan(SynSpan(col), g.first, g.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    class SynSpan(c: Int) : ForegroundColorSpan(c)
    class FindSpan(c: Int) : BackgroundColorSpan(c)

    // ---- buscar y reemplazar ----
    fun find(q: String, caseSens: Boolean = false): Int {
        query = q; found.clear(); current = -1
        val t = text
        t.getSpans(0, t.length, FindSpan::class.java).forEach { t.removeSpan(it) }
        if (q.isEmpty()) return 0
        var i = 0
        while (true) {
            i = t.indexOf(q, i, !caseSens); if (i < 0) break
            found += i until i + q.length; i += q.length.coerceAtLeast(1)
            if (found.size > 5000) break
        }
        found.forEach { t.setSpan(FindSpan(if (Pal.dark) 0x66F5C518 else 0x88FFE066.toInt()), it.first, it.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }
        if (found.isNotEmpty()) { val cur = selectionStart; current = found.indexOfFirst { it.first >= cur }.let { if (it < 0) 0 else it }; jump() }
        return found.size
    }
    fun next(d: Int) { if (found.isEmpty()) return; current = (current + d + found.size) % found.size; jump() }
    private fun jump() { val r = found.getOrNull(current) ?: return; requestFocus(); setSelection(r.first, r.last + 1); bringPointIntoView(r.first) }
    fun count() = found.size

    fun replaceCurrent(with: String): Boolean {
        val r = found.getOrNull(current) ?: return false
        text.replace(r.first, r.last + 1, with)
        val keep = current; find(query); if (found.isNotEmpty()) { current = keep.coerceAtMost(found.size - 1); jump() }
        return true
    }
    fun replaceAll(with: String): Int {
        if (query.isEmpty()) return 0
        val n = found.size
        if (n == 0) return 0
        // se cambia todo de una vez: así "deshacer" lo regresa todo con un solo toque
        val sb = StringBuilder(); var last = 0
        for (r in found) { sb.append(text, last, r.first).append(with); last = r.last + 1 }
        sb.append(text, last, text.length)
        val keep = selectionStart
        text.replace(0, text.length, sb)
        setSelection(keep.coerceIn(0, text.length))
        find(query)
        return n
    }

    fun goToLine(n: Int) {
        val t = text; var line = 1; var pos = 0
        while (line < n) { val i = t.indexOf('\n', pos); if (i < 0) break; pos = i + 1; line++ }
        requestFocus(); setSelection(pos); bringPointIntoView(pos)
    }

    fun lineCount() = text.count { it == '\n' } + 1

    // ---- números de línea ----
    fun setBasePadding(l: Int, t: Int, r: Int, b: Int) { basePadL = l; setPadding(l, t, r, b); updatePad() }
    private fun updatePad() {
        gutterPaint.textSize = textSize * 0.78f
        val digits = lineCount().toString().length.coerceAtLeast(2)
        val w = if (numbers) (gutterPaint.measureText("9".repeat(digits)) + 18.dp).toInt() else 0
        if (w != gutterW) { gutterW = w; setPadding(basePadL + w, paddingTop, paddingRight, paddingBottom) }
    }

    private var cacheLen = -1; private var cacheOff = 0; private var cacheNum = 1
    override fun onDraw(canvas: Canvas) {
        if (numbers && layout != null) {
            gutterPaint.color = if (Pal.dark) 0x80FFFFFF.toInt() else 0x80000000.toInt()
            linePaint.color = if (Pal.dark) 0x22FFFFFF else 0x18000000
            val x = (basePadL + gutterW - 10.dp).toFloat()
            canvas.drawLine(x + 5.dp, 0f, x + 5.dp, (height + scrollY).toFloat().coerceAtLeast(layout.height + paddingTop + paddingBottom.toFloat()), linePaint)
            val t = text
            // solo las líneas que se ven
            val vis = canvas.clipBounds
            val first = layout.getLineForVertical((vis.top - paddingTop).coerceAtLeast(0))
            val last = layout.getLineForVertical((vis.bottom - paddingTop).coerceAtLeast(0))
            // número de la primera línea visible (contando los saltos de línea antes; se recuerda para ir rápido)
            val startOff = layout.getLineStart(first)
            var num: Int
            if (cacheLen == t.length && startOff >= cacheOff) { num = cacheNum; for (i in cacheOff until startOff) if (t[i] == '\n') num++ }
            else { num = 1; for (i in 0 until startOff) if (t[i] == '\n') num++ }
            cacheLen = t.length; cacheOff = startOff; cacheNum = num
            for (l in first..last) {
                val st = layout.getLineStart(l)
                val isNew = st == 0 || t[st - 1] == '\n'
                if (isNew) {
                    canvas.drawText(num.toString(), x, (layout.getLineBaseline(l) + paddingTop).toFloat(), gutterPaint)
                }
                val end = layout.getLineEnd(l)
                if (end > 0 && end <= t.length && t[end - 1] == '\n') num++
            }
        }
        super.onDraw(canvas)
    }
}

/** Reglas sencillas de colores según el tipo de archivo */
object Syntax {
    enum class K { KEY, STR, COM, NUM, TAG, ATTR }

    fun color(k: K, dark: Boolean) = when (k) {
        K.KEY -> if (dark) 0xFFC792EA.toInt() else 0xFF7C3AED.toInt()
        K.STR -> if (dark) 0xFFC3E88D.toInt() else 0xFF15803D.toInt()
        K.COM -> if (dark) 0xFF7F8C98.toInt() else 0xFF8A94A6.toInt()
        K.NUM -> if (dark) 0xFFF78C6C.toInt() else 0xFFC2410C.toInt()
        K.TAG -> if (dark) 0xFF82AAFF.toInt() else 0xFF1D4ED8.toInt()
        K.ATTR -> if (dark) 0xFFFFCB6B.toInt() else 0xFFB45309.toInt()
    }

    private fun kw(vararg w: String) = Regex("\\b(" + w.joinToString("|") + ")\\b")
    private val str = Regex("\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'")
    private val num = Regex("\\b(0x[0-9a-fA-F]+|\\d+(?:\\.\\d+)?)\\b")
    private val slashCom = Regex("//[^\\n]*|/\\*[\\s\\S]*?\\*/")
    private val hashCom = Regex("#[^\\n]*")

    fun rulesFor(ext: String): List<Pair<Regex, K>>? = when (ext.lowercase()) {
        "kt", "kts", "java", "js", "ts", "jsx", "tsx", "c", "h", "cpp", "hpp", "cs", "go", "rs", "swift", "dart", "php", "gradle" -> listOf(
            kw("fun", "val", "var", "class", "object", "interface", "if", "else", "when", "for", "while", "do", "return", "import", "package", "private", "public", "protected", "internal", "override", "open", "abstract", "data", "sealed", "enum", "true", "false", "null", "this", "super", "new", "try", "catch", "finally", "throw", "static", "final", "void", "int", "long", "float", "double", "boolean", "char", "string", "const", "let", "function", "async", "await", "export", "default", "extends", "implements", "switch", "case", "break", "continue", "in", "is", "as", "typeof", "struct", "fn", "pub", "use", "mut", "impl", "func", "go", "defer", "lateinit", "lazy", "by", "suspend", "undefined") to K.KEY,
            num to K.NUM, str to K.STR, slashCom to K.COM)
        "py" -> listOf(kw("def", "class", "if", "elif", "else", "for", "while", "return", "import", "from", "as", "with", "try", "except", "finally", "raise", "lambda", "pass", "break", "continue", "in", "is", "not", "and", "or", "None", "True", "False", "self", "yield", "async", "await", "global", "print") to K.KEY,
            num to K.NUM, str to K.STR, hashCom to K.COM)
        "sh", "bash", "zsh", "yml", "yaml", "toml", "ini", "conf", "cfg", "properties", "env" -> listOf(kw("if", "then", "else", "fi", "for", "do", "done", "while", "case", "esac", "function", "echo", "export", "return", "true", "false", "in") to K.KEY,
            Regex("^\\s*([\\w.\\-]+)\\s*[:=]", RegexOption.MULTILINE) to K.ATTR, num to K.NUM, str to K.STR, hashCom to K.COM)
        "json" -> listOf(Regex("(\"(?:\\\\.|[^\"\\\\])*\")\\s*:") to K.ATTR, Regex(":\\s*(\"(?:\\\\.|[^\"\\\\])*\")") to K.STR, num to K.NUM, kw("true", "false", "null") to K.KEY)
        "xml", "html", "htm", "svg", "xhtml" -> listOf(Regex("</?([\\w:.-]+)") to K.TAG, Regex("\\s([\\w:.-]+)=") to K.ATTR, str to K.STR, Regex("<!--[\\s\\S]*?-->") to K.COM)
        "css", "scss" -> listOf(Regex("([\\w-]+)\\s*:") to K.ATTR, Regex("^\\s*([^{\\n]+)\\{", RegexOption.MULTILINE) to K.TAG, num to K.NUM, str to K.STR, slashCom to K.COM)
        "md" -> listOf(Regex("^#{1,6} .*$", RegexOption.MULTILINE) to K.TAG, Regex("\\*\\*[^*\\n]+\\*\\*") to K.KEY, Regex("`[^`\\n]+`") to K.STR, Regex("\\[[^\\]\\n]+\\]\\([^)\\n]+\\)") to K.ATTR)
        "sql" -> listOf(Regex("(?i)\\b(select|from|where|insert|into|values|update|set|delete|create|table|drop|alter|join|left|right|inner|on|and|or|not|null|order|by|group|having|limit|as|primary|key|integer|text)\\b") to K.KEY, num to K.NUM, str to K.STR, Regex("--[^\\n]*") to K.COM)
        else -> null
    }
}
