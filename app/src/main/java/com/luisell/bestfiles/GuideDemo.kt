package com.luisell.bestfiles

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Animación de la guía: un teléfono dibujado con un dedo que muestra dónde tocar.
 * Cada paso: el dedo va a un lugar, hace un gesto (tocar, mantener o deslizar) y la pantalla cambia.
 */
class GuideDemo(c: Context, private val demo: Demo) : View(c) {

    enum class G { TAP, HOLD, SWIPE_L, SWIPE_R, SWIPE_U }
    class Step(val target: String, val g: G, val caption: String, val then: (S) -> Unit = {})
    /** Lo que se ve en la pantallita */
    class S {
        var screen = "list"     // list, home, remote
        var checks = HashSet<Int>()
        var bar = false; var paste = false; var menu: List<String>? = null; var snack: String? = null; var dialog: String? = null
        var title = ""; var search = ""; var rowsAlt = false
    }
    class Demo(val title: String, val bar: List<String>, val steps: List<Step>, val start: (S) -> Unit = {})

    private var s = S()
    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply { interpolator = LinearInterpolator(); repeatCount = ValueAnimator.INFINITE }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val rects = HashMap<String, RectF>()
    private var stepIdx = 0
    private var fx = 0f; private var fy = 0f
    private val stepMs = 2600L
    private var caption = ""

    init {
        val total = stepMs * (demo.steps.size + 1)
        anim.duration = total
        anim.addUpdateListener { t = it.animatedValue as Float * total; invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onMeasure(w: Int, h: Int) { val wd = MeasureSpec.getSize(w); setMeasuredDimension(wd, (wd * 1.05f).toInt()) }

    private fun reset() { s = S().also { it.title = demo.title; demo.start(it) }; stepIdx = 0; caption = "" }

    override fun onDraw(cv: Canvas) {
        // tiempo -> paso
        val idx = (t / stepMs).toInt()
        val local = (t % stepMs) / stepMs
        if (rects.isEmpty() || idx < stepIdx) { reset(); fx = 0f }
        // aplicar los pasos ya terminados
        while (stepIdx < idx && stepIdx < demo.steps.size) { demo.steps[stepIdx].then(s); stepIdx++ }
        layoutPhone()
        drawPhone(cv)
        val step = demo.steps.getOrNull(idx)
        if (step != null) {
            caption = "${idx + 1}. ${step.caption}"
            val r = rects[step.target] ?: rects["screen"]!!
            val tx = r.centerX(); val ty = r.centerY()
            if (local < 0.01f || fx == 0f) { if (fx == 0f) { fx = width * 0.8f; fy = height * 0.9f } }
            val move = (local / 0.35f).coerceIn(0f, 1f)
            val e = 1 - (1 - move) * (1 - move)
            var x = fx + (tx - fx) * e; var y = fy + (ty - fy) * e
            val g = (local - 0.35f) / 0.4f
            if (g in 0f..1f) when (step.g) {
                G.TAP -> ring(cv, tx, ty, 12f.dp + 26f.dp * g, (1 - g))
                G.HOLD -> { p.style = Paint.Style.STROKE; p.strokeWidth = 4f.dp; p.color = Pal.accent; cv.drawArc(RectF(tx - 26f.dp, ty - 26f.dp, tx + 26f.dp, ty + 26f.dp), -90f, 360f * g, false, p) }
                G.SWIPE_L -> x = tx - 60f.dp * g
                G.SWIPE_R -> x = tx + 60f.dp * g
                G.SWIPE_U -> y = ty - 60f.dp * g
            }
            if (local >= 0.75f) { if (step.g == G.SWIPE_L) x = tx - 60f.dp; if (step.g == G.SWIPE_R) x = tx + 60f.dp; if (step.g == G.SWIPE_U) y = ty - 60f.dp }
            finger(cv, x, y, g in 0f..1f)
            if (local > 0.97f) { fx = x; fy = y }
        } else {
            caption = L.t("Listo. Se repite solo.", "Done. It repeats.")
        }
        // texto del paso
        tp.color = Pal.text; tp.textSize = 14f.dp * 0.95f; tp.textAlign = Paint.Align.CENTER
        drawWrapped(cv, caption, width / 2f, phone.bottom + 26f.dp, width - 30f.dp)
    }

    private fun drawWrapped(cv: Canvas, text: String, cx: Float, y0: Float, maxW: Float) {
        val words = text.split(" "); var line = ""; var y = y0
        for (w in words) { val tst = if (line.isEmpty()) w else "$line $w"; if (tp.measureText(tst) > maxW && line.isNotEmpty()) { cv.drawText(line, cx, y, tp); y += tp.textSize * 1.3f; line = w } else line = tst }
        if (line.isNotEmpty()) cv.drawText(line, cx, y, tp)
    }

    private fun ring(cv: Canvas, x: Float, y: Float, r: Float, a: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f.dp; p.color = Pal.accent; p.alpha = (255 * a).toInt().coerceIn(0, 255); cv.drawCircle(x, y, r, p); p.alpha = 255
    }

    private fun finger(cv: Canvas, x: Float, y: Float, pressed: Boolean) {
        p.style = Paint.Style.FILL; p.color = 0x55000000; cv.drawCircle(x + 2f.dp, y + 3f.dp, 15f.dp, p)
        p.color = if (pressed) Pal.accent else 0xFFFFC9A8.toInt(); cv.drawCircle(x, y, 14f.dp, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2.5f.dp; p.color = Color.WHITE; cv.drawCircle(x, y, 14f.dp, p)
    }

    private val phone = RectF()
    private fun layoutPhone() {
        val w = width * 0.56f; val h = height * 0.82f
        phone.set((width - w) / 2, 6f.dp, (width + w) / 2, 6f.dp + h)
        rects.clear()
        val sc = RectF(phone.left + 8f.dp, phone.top + 14f.dp, phone.right - 8f.dp, phone.bottom - 14f.dp)
        rects["screen"] = sc
        val bar = 26f.dp
        rects["back"] = RectF(sc.left, sc.top, sc.left + bar, sc.top + bar)
        for (i in 0 until 3) rects["top$i"] = RectF(sc.right - bar * (i + 1), sc.top, sc.right - bar * i, sc.top + bar)
        when (s.screen) {
            "home" -> {
                rects["search"] = RectF(sc.left + 6f.dp, sc.top + bar + 4f.dp, sc.right - 6f.dp, sc.top + bar + 22f.dp)
                rects["storage"] = RectF(sc.left + 6f.dp, sc.top + bar + 28f.dp, sc.right - 6f.dp, sc.top + bar + 62f.dp)
                val tw = (sc.width() - 12f.dp) / 3
                for (i in 0 until 6) { val cx = sc.left + 6f.dp + (i % 3) * tw; val cy = sc.top + bar + 70f.dp + (i / 3) * (tw + 4f.dp); rects["tile$i"] = RectF(cx + 2f.dp, cy, cx + tw - 2f.dp, cy + tw) }
            }
            "remote" -> {
                val cx = sc.centerX(); val cy = sc.top + sc.height() * 0.5f; val r = sc.width() * 0.34f
                rects["pad"] = RectF(cx - r, cy - r, cx + r, cy + r)
                rects["ok"] = RectF(cx - r * 0.4f, cy - r * 0.4f, cx + r * 0.4f, cy + r * 0.4f)
                rects["kb"] = RectF(sc.left + 6f.dp, sc.bottom - 26f.dp, sc.right - 6f.dp, sc.bottom - 6f.dp)
            }
            else -> {
                rects["search"] = RectF(sc.left + 6f.dp, sc.top + bar + 2f.dp, sc.right - 6f.dp, sc.top + bar + 20f.dp)
                val rh = 26f.dp
                for (i in 0 until 6) rects["row$i"] = RectF(sc.left + 4f.dp, sc.top + bar + 24f.dp + i * rh, sc.right - 4f.dp, sc.top + bar + 24f.dp + (i + 1) * rh - 3f.dp)
                val bw = (sc.width() - 8f.dp) / maxOf(1, demo.bar.size)
                demo.bar.forEachIndexed { i, _ -> rects["bar$i"] = RectF(sc.left + 4f.dp + i * bw, sc.bottom - 30f.dp, sc.left + 4f.dp + (i + 1) * bw, sc.bottom - 4f.dp) }
                rects["paste"] = RectF(sc.right - 60f.dp, sc.bottom - 28f.dp, sc.right - 8f.dp, sc.bottom - 8f.dp)
                rects["snackbtn"] = RectF(sc.right - 56f.dp, sc.bottom - 30f.dp, sc.right - 8f.dp, sc.bottom - 8f.dp)
                s.menu?.forEachIndexed { i, _ -> rects["menu$i"] = RectF(sc.right - 110f.dp, sc.top + bar + 10f.dp + i * 22f.dp, sc.right - 6f.dp, sc.top + bar + 30f.dp + i * 22f.dp) }
                rects["fab"] = RectF(sc.right - 34f.dp, sc.bottom - 34f.dp, sc.right - 8f.dp, sc.bottom - 8f.dp)
            }
        }
        rects["dlg"] = RectF(sc.left + 10f.dp, sc.centerY() - 40f.dp, sc.right - 10f.dp, sc.centerY() + 40f.dp)
        rects["dlgok"] = RectF(sc.right - 66f.dp, sc.centerY() + 14f.dp, sc.right - 16f.dp, sc.centerY() + 34f.dp)
    }

    private fun rr(cv: Canvas, r: RectF, rad: Float, color: Int) { p.style = Paint.Style.FILL; p.color = color; cv.drawRoundRect(r, rad, rad, p) }
    private fun txt(cv: Canvas, t: String, x: Float, y: Float, size: Float, color: Int, center: Boolean = false, bold: Boolean = false) {
        tp.textSize = size; tp.color = color; tp.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        tp.typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL); cv.drawText(t, x, y, tp)
    }

    private fun drawPhone(cv: Canvas) {
        p.style = Paint.Style.FILL; p.color = if (Pal.dark) 0xFF2A2F3A.toInt() else 0xFF1F2430.toInt()
        cv.drawRoundRect(phone, 22f.dp, 22f.dp, p)
        val sc = rects["screen"]!!
        rr(cv, sc, 14f.dp, Pal.bg)
        cv.save(); cv.clipRect(sc)
        val ic = { name: String, r: RectF, col: Int -> Ic(name, col, 2f).apply { val m = r.width() * 0.22f; setBounds((r.left + m).toInt(), (r.top + m).toInt(), (r.right - m).toInt(), (r.bottom - m).toInt()); draw(cv) } }
        ic("back", rects["back"]!!, Pal.text)
        txt(cv, s.title, rects["back"]!!.right, rects["back"]!!.centerY() + 4f.dp, 10f.dp, Pal.text, bold = true)
        when (s.screen) {
            "home" -> {
                rr(cv, rects["search"]!!, 8f.dp, Pal.card); txt(cv, L.t("Buscar", "Search"), rects["search"]!!.left + 8f.dp, rects["search"]!!.centerY() + 3f.dp, 8f.dp, Pal.sub)
                p.style = Paint.Style.FILL; p.shader = android.graphics.LinearGradient(0f, 0f, sc.width(), 0f, Pal.accent, Pal.accent2, android.graphics.Shader.TileMode.CLAMP)
                cv.drawRoundRect(rects["storage"]!!, 10f.dp, 10f.dp, p); p.shader = null
                txt(cv, L.t("Almacenamiento", "Storage"), rects["storage"]!!.left + 8f.dp, rects["storage"]!!.top + 14f.dp, 8.5f.dp, Color.WHITE, bold = true)
                val icons = listOf("image" to 0xFF22B07D.toInt(), "video" to 0xFFE5484D.toInt(), "audio" to 0xFF9B5CF6.toInt(), "doc" to 0xFF3D7BFF.toInt(), "apk" to 0xFF16A34A.toInt(), "zip" to 0xFFF97316.toInt())
                for (i in 0 until 6) { val r = rects["tile$i"]!!; rr(cv, r, 8f.dp, Pal.card); ic(icons[i].first, RectF(r.left, r.top, r.left + r.width() * 0.6f, r.top + r.width() * 0.6f), icons[i].second) }
            }
            "remote" -> {
                p.style = Paint.Style.FILL; p.color = Pal.card; cv.drawOval(rects["pad"]!!, p)
                p.color = Pal.accent; cv.drawOval(rects["ok"]!!, p)
                txt(cv, "OK", rects["ok"]!!.centerX(), rects["ok"]!!.centerY() + 4f.dp, 11f.dp, Color.WHITE, center = true, bold = true)
                rr(cv, rects["kb"]!!, 8f.dp, Pal.card); txt(cv, s.search.ifEmpty { L.t("Escribe aquí", "Type here") }, rects["kb"]!!.left + 8f.dp, rects["kb"]!!.centerY() + 3f.dp, 8f.dp, if (s.search.isEmpty()) Pal.sub else Pal.text)
            }
            else -> {
                ic("more", rects["top0"]!!, Pal.text); ic("grid", rects["top1"]!!, Pal.text); ic("search", rects["top2"]!!, Pal.text)
                if (s.search.isNotEmpty()) { rr(cv, rects["search"]!!, 8f.dp, Pal.card); txt(cv, s.search, rects["search"]!!.left + 8f.dp, rects["search"]!!.centerY() + 3f.dp, 8f.dp, Pal.text) }
                val names = if (s.rowsAlt) listOf("Fotos", "Trabajo", "Música", "Notas.txt", "Recibo.pdf", "Video.mp4") else listOf("Download", "Documentos", "Foto.jpg", "Contrato.pdf", "Canción.mp3", "Lista.txt")
                val kinds = listOf("folderfill", "folderfill", "image", "pdf", "audio", "text")
                val cols = listOf(Kind.FOLDER.color, Kind.FOLDER.color, Kind.IMAGE.color, Kind.PDF.color, Kind.AUDIO.color, Kind.TEXT.color)
                for (i in 0 until 6) {
                    val r = rects["row$i"]!!
                    if (i in s.checks) rr(cv, r, 6f.dp, Pal.accentSoft)
                    val icR = RectF(r.left + 2f.dp, r.top + 2f.dp, r.left + r.height() - 2f.dp, r.bottom - 2f.dp)
                    rr(cv, icR, 5f.dp, cols[i] and 0x00FFFFFF or 0x26000000); ic(kinds[i], icR, cols[i])
                    txt(cv, names[i], icR.right + 6f.dp, r.centerY() - 1f.dp, 8.5f.dp, Pal.text)
                    p.color = Pal.line; cv.drawRect(icR.right + 6f.dp, r.centerY() + 3f.dp, icR.right + 46f.dp, r.centerY() + 5.5f.dp, p)
                    if (s.bar) { val cr = RectF(r.right - 16f.dp, r.centerY() - 6f.dp, r.right - 4f.dp, r.centerY() + 6f.dp); if (i in s.checks) { p.color = Pal.accent; cv.drawOval(cr, p); ic("check", cr, Color.WHITE) } else { p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f.dp; p.color = Pal.sub; cv.drawOval(cr, p); p.style = Paint.Style.FILL } }
                }
                if (!s.bar && !s.paste && s.snack == null) { val f = rects["fab"]!!; rr(cv, f, 8f.dp, Pal.accent); ic("newfolder", f, Color.WHITE) }
                if (s.bar) {
                    val sc2 = RectF(sc.left + 2f.dp, sc.bottom - 32f.dp, sc.right - 2f.dp, sc.bottom - 2f.dp); rr(cv, sc2, 10f.dp, Pal.card)
                    val icons = mapOf("Copiar" to "copy", "Copy" to "copy", "Mover" to "move", "Move" to "move", "Renombrar" to "edit", "Rename" to "edit", "Borrar" to "trash", "Delete" to "trash", "Más" to "more", "More" to "more")
                    demo.bar.forEachIndexed { i, n -> val r = rects["bar$i"]!!; ic(icons[n] ?: "more", RectF(r.centerX() - 8f.dp, r.top + 1f.dp, r.centerX() + 8f.dp, r.top + 17f.dp), if (n == "Borrar" || n == "Delete") Pal.danger else Pal.text); txt(cv, n, r.centerX(), r.bottom - 2f.dp, 6.5f.dp, Pal.text, center = true) }
                }
                if (s.paste) { val pr = RectF(sc.left + 4f.dp, sc.bottom - 32f.dp, sc.right - 4f.dp, sc.bottom - 4f.dp); rr(cv, pr, 10f.dp, Pal.card); txt(cv, L.t("1 elemento", "1 item"), pr.left + 8f.dp, pr.centerY() + 3f.dp, 7.5f.dp, Pal.text); rr(cv, rects["paste"]!!, 8f.dp, Pal.accent); txt(cv, L.t("Pegar aquí", "Paste here"), rects["paste"]!!.centerX(), rects["paste"]!!.centerY() + 3f.dp, 7f.dp, Color.WHITE, center = true, bold = true) }
                s.snack?.let { m -> val sr = RectF(sc.left + 4f.dp, sc.bottom - 32f.dp, sc.right - 4f.dp, sc.bottom - 6f.dp); rr(cv, sr, 8f.dp, 0xFF1F2430.toInt()); txt(cv, m, sr.left + 8f.dp, sr.centerY() + 3f.dp, 7.5f.dp, Color.WHITE); txt(cv, L.t("Deshacer", "Undo"), rects["snackbtn"]!!.centerX(), sr.centerY() + 3f.dp, 7.5f.dp, 0xFF8FB2FF.toInt(), center = true, bold = true) }
                s.menu?.let { items ->
                    val mr = RectF(sc.right - 112f.dp, sc.top + 30f.dp, sc.right - 4f.dp, sc.top + 32f.dp + items.size * 22f.dp + 4f.dp)
                    p.color = 0x33000000; cv.drawRoundRect(RectF(mr.left + 2f.dp, mr.top + 3f.dp, mr.right + 2f.dp, mr.bottom + 3f.dp), 10f.dp, 10f.dp, p)
                    rr(cv, mr, 10f.dp, Pal.card)
                    items.forEachIndexed { i, n -> val r = rects["menu$i"]!!; txt(cv, n, r.left + 8f.dp, r.centerY() + 3f.dp, 7.5f.dp, Pal.text) }
                }
            }
        }
        s.dialog?.let { d ->
            p.color = 0x66000000; cv.drawRect(sc, p)
            val r = rects["dlg"]!!; rr(cv, r, 12f.dp, Pal.card)
            txt(cv, d, r.left + 10f.dp, r.top + 18f.dp, 9f.dp, Pal.text, bold = true)
            rr(cv, rects["dlgok"]!!, 8f.dp, Pal.accent); txt(cv, "OK", rects["dlgok"]!!.centerX(), rects["dlgok"]!!.centerY() + 3f.dp, 8f.dp, Color.WHITE, center = true, bold = true)
        }
        cv.restore()
    }

    companion object {
        private val es get() = L.es
        private fun bar() = if (es) listOf("Copiar", "Mover", "Renombrar", "Borrar", "Más") else listOf("Copy", "Move", "Rename", "Delete", "More")
        private fun more(vararg items: String) = items.toList()

        /** Animación para cada tema de la guía (si tiene) */
        fun forTopic(id: String): Demo? {
            val folder = L.t("Download", "Download")
            fun hold(i: Int) = Step("row$i", G.HOLD, L.t("Mantén presionado un archivo", "Press and hold a file")) { it.checks.add(i); it.bar = true }
            return when (id) {
                "basic" -> Demo("Best Files", bar(), listOf(
                    Step("storage", G.TAP, L.t("Toca Almacenamiento interno", "Tap Internal storage")) { it.screen = "list"; it.title = L.t("Almacenamiento", "Storage") },
                    Step("row0", G.TAP, L.t("Toca una carpeta para entrar", "Tap a folder to open it")) { it.title = folder; it.rowsAlt = true },
                    Step("back", G.TAP, L.t("La flecha te regresa", "The arrow takes you back")) { it.rowsAlt = false; it.title = L.t("Almacenamiento", "Storage") },
                )) { it.screen = "home" }
                "cats" -> Demo("Best Files", bar(), listOf(
                    Step("tile0", G.TAP, L.t("Toca una categoría, por ejemplo Imágenes", "Tap a category, e.g. Images")) { it.screen = "list"; it.title = L.t("Imágenes", "Images") },
                )) { it.screen = "home" }
                "select" -> Demo(folder, bar(), listOf(hold(2),
                    Step("row3", G.TAP, L.t("Toca otros para agregarlos", "Tap others to add them")) { it.checks.add(3) },
                    Step("bar4", G.TAP, L.t("Abajo eliges qué hacer", "Choose what to do at the bottom")),
                ))
                "copy" -> Demo(folder, bar(), listOf(hold(2),
                    Step("bar0", G.TAP, L.t("Toca Copiar (o Mover)", "Tap Copy (or Move)")) { it.bar = false; it.checks.clear(); it.paste = true },
                    Step("row1", G.TAP, L.t("Entra a la carpeta de destino", "Open the destination folder")) { it.rowsAlt = true; it.title = L.t("Documentos", "Documents") },
                    Step("paste", G.TAP, L.t("Toca Pegar aquí", "Tap Paste here")) { it.paste = false },
                ))
                "delete" -> Demo(folder, bar(), listOf(hold(3),
                    Step("bar3", G.TAP, L.t("Toca Borrar", "Tap Delete")) { it.dialog = L.t("¿Borrar 1 elemento?", "Delete 1 item?") },
                    Step("dlgok", G.TAP, L.t("Confirma. Va a la papelera", "Confirm. It goes to the trash")) { it.dialog = null; it.bar = false; it.checks.clear(); it.snack = L.t("A la papelera", "Moved to trash") },
                    Step("snackbtn", G.TAP, L.t("¿Te equivocaste? Toca Deshacer", "Mistake? Tap Undo")) { it.snack = null },
                ))
                "search" -> Demo(folder, bar(), listOf(
                    Step("top2", G.TAP, L.t("Toca la lupa", "Tap the magnifier")) { it.search = L.t("contrato", "contract") },
                    Step("row3", G.TAP, L.t("Escribe y toca el resultado", "Type and tap the result")),
                ))
                "zip" -> Demo(folder, bar(), listOf(hold(1),
                    Step("bar4", G.TAP, L.t("Toca Más", "Tap More")) { it.menu = more(L.t("Comprimir (ZIP)", "Compress (ZIP)"), L.t("Compartir", "Share"), L.t("Detalles", "Details")) },
                    Step("menu0", G.TAP, L.t("Toca Comprimir (ZIP)", "Tap Compress (ZIP)")) { it.menu = null; it.bar = false; it.checks.clear(); it.dialog = L.t("Nombre del ZIP", "ZIP name") },
                    Step("dlgok", G.TAP, L.t("Ponle nombre y listo", "Name it and done")) { it.dialog = null },
                ))
                "favs" -> Demo(folder, bar(), listOf(
                    Step("top0", G.TAP, L.t("Dentro de la carpeta, toca los tres puntos", "Inside the folder, tap the three dots")) { it.menu = more(L.t("Carpeta nueva", "New folder"), L.t("Ordenar", "Sort"), L.t("Agregar a favoritos", "Add to favorites")) },
                    Step("menu2", G.TAP, L.t("Toca Agregar a favoritos", "Tap Add to favorites")) { it.menu = null },
                ))
                "lock", "tags", "phone2phone", "ai", "rename", "mediatools" -> {
                    val item = when (id) {
                        "lock" -> L.t("Cifrar con contraseña", "Encrypt"); "tags" -> L.t("Etiqueta y nota", "Tag and note")
                        "phone2phone" -> L.t("Enviar a otro teléfono", "Send to phone"); "ai" -> L.t("Preguntar a la IA", "Ask the AI")
                        "rename" -> L.t("Renombrar varios", "Batch rename"); else -> L.t("Reducir tamaño", "Reduce size")
                    }
                    Demo(folder, bar(), listOf(hold(3),
                        Step("bar4", G.TAP, L.t("Toca Más", "Tap More")) { it.menu = more(L.t("Compartir", "Share"), item, L.t("Detalles", "Details")) },
                        Step("menu1", G.TAP, L.t("Toca ", "Tap ") + item) { it.menu = null; it.bar = false; it.checks.clear() },
                    ))
                }
                "tvctl" -> Demo("TV", emptyList(), listOf(
                    Step("pad", G.SWIPE_R, L.t("Panel táctil: desliza para moverte", "Touchpad: swipe to move")),
                    Step("ok", G.TAP, L.t("Toca para OK", "Tap for OK")),
                    Step("kb", G.TAP, L.t("Escribe abajo y sale en la TV", "Type below and it shows on the TV")) { it.search = "Netflix" },
                )) { it.screen = "remote" }
                else -> null
            }
        }
    }
}
