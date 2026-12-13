package com.luisell.bestfiles

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.ScrollView
import java.io.File

/** Gráfico de dona animado */
class Donut(c: Context) : View(c) {
    var parts: List<Pair<Long, Int>> = emptyList()
    private var prog = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    fun animateIn() = ValueAnimator.ofFloat(0f, 1f).apply { duration = 1100; interpolator = DecelerateInterpolator(2f); addUpdateListener { prog = it.animatedValue as Float; invalidate() }; start() }
    override fun onDraw(cv: Canvas) {
        val sw = width * 0.13f
        p.strokeWidth = sw
        val r = RectF(sw / 2, sw / 2, width - sw / 2, height - sw / 2)
        p.color = Pal.card2; cv.drawArc(r, 0f, 360f, false, p)
        val total = parts.sumOf { it.first }.toFloat()
        if (total <= 0) return
        var start = -90f
        for ((v, col) in parts) {
            val sweep = 360f * v / total * prog
            p.color = col; cv.drawArc(r, start, maxOf(sweep - 1.2f, 0f), false, p)
            start += 360f * v / total * prog
        }
    }
}

/** Analizar espacio: qué carpetas y archivos ocupan más */
class AnalyzerScreen(a: MainActivity, val dir: File) : Screen(a) {
    override val view = FrameLayout(a)
    private val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 30.dp) }
    private val sub = a.label(L.t("Calculando...", "Calculating..."), 12.5f, Pal.sub, lines = 1)
    private val listBox = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
    private val spin = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
    private val isRoot = dir.absolutePath == Storage.rootOf(dir, a).absolutePath
    private var gen = 0

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox()
        tc.addView(a.label(if (isRoot) L.t("Analizar espacio", "Storage analyzer") else dir.name, 20f, Pal.text, true, 1), lp(MATCH, WRAP))
        tc.addView(sub, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("folder") { a.push(FilesScreen(a, Mode.Folder(dir))) })
        outer.addView(bar, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        if (isRoot) col.addView(donutCard(), lp(MATCH, WRAP).m(b = 16.dp))
        col.addView(a.label(L.t("Lo que más ocupa", "What uses the most"), 17f, Pal.text, true), lp(MATCH, WRAP).m(4.dp, 4.dp, 0, 10.dp))
        val box = FrameLayout(a)
        box.addView(listBox, FrameLayout.LayoutParams(MATCH, WRAP))
        box.addView(spin, FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.CENTER_HORIZONTAL).apply { topMargin = 30.dp })
        col.addView(box, lp(MATCH, WRAP))
        load()
    }

    private fun donutCard(): View {
        val card = a.hbox().apply { background = round(Pal.card, 22f); setPadding(18.dp, 18.dp, 18.dp, 18.dp) }
        val donut = Donut(a)
        val center = FrameLayout(a)
        center.addView(donut, FrameLayout.LayoutParams(MATCH, MATCH))
        val st = try { StatFs(dir.absolutePath) } catch (_: Exception) { null }
        val total = st?.totalBytes ?: 0L; val used = total - (st?.availableBytes ?: 0L)
        val mid = a.vbox().apply { gravity = Gravity.CENTER }
        mid.addView(a.label(fmtSize(used), 15f, Pal.text, true).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP))
        mid.addView(a.label(L.t("usados", "used"), 11.5f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).m(t = 2.dp))
        center.addView(mid, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        card.addView(center, lp(130.dp, 130.dp).m(r = 18.dp))
        val legend = a.vbox()
        card.addView(legend, lp(0, WRAP, 1f))
        Ops.io.execute {
            val cats = listOf(Cat.IMAGES, Cat.VIDEOS, Cat.AUDIO, Cat.DOCS, Cat.APKS, Cat.ZIPS)
            val vals = cats.map { it to Cats.stats(a, it).second }
            val apps = Cats.stats(a, Cat.APPS).second
            val other = maxOf(used - vals.sumOf { it.second } - apps, 0L)
            val parts = vals.map { (c, v) -> Triple(c.title, v, c.color) } + Triple(L.t("Apps", "Apps"), apps, 0xFF64748B.toInt()) +
                Triple(L.t("Otros y sistema", "Other & system"), other, if (Pal.dark) 0xFF4B5262.toInt() else 0xFFC9CFDA.toInt())
            Ops.main.post {
                donut.parts = parts.map { it.second to it.third }; donut.animateIn()
                parts.forEachIndexed { i, (n, v, c) ->
                    val r = a.hbox()
                    r.addView(View(a).apply { background = round(c, 5f) }, lp(10.dp, 10.dp).m(r = 8.dp))
                    r.addView(a.label(n, 12.5f, Pal.text, lines = 1), lp(0, WRAP, 1f))
                    r.addView(a.label(fmtSize(v), 12.5f, Pal.sub), lp(WRAP, WRAP))
                    legend.addView(r, lp(MATCH, WRAP).m(t = if (i == 0) 0 else 6.dp))
                    r.popIn(40L * i, 8f)
                }
            }
        }
        return card
    }

    private fun load() {
        val g = ++gen
        spin.visibility = View.VISIBLE
        Ops.io.execute {
            val items = (dir.listFiles() ?: emptyArray()).filter { !it.absolutePath.startsWith(Vault.path) && (Prefs.hidden || !it.name.startsWith(".")) }
                .map { it to Ops.sizeOf(it) }.sortedByDescending { it.second }
            Ops.main.post {
                if (g != gen) return@post
                spin.visibility = View.GONE
                listBox.removeAllViews()
                val total = items.sumOf { it.second }.coerceAtLeast(1)
                sub.text = fmtSize(total) + "  ·  " + fmtItems(items.size)
                items.take(150).forEachIndexed { i, (f, s) -> listBox.addView(row(f, s, total, i)) }
            }
        }
    }

    private fun row(f: File, size: Long, total: Long, i: Int): View {
        val k = kindOf(f.name, f.isDirectory)
        val r = a.vbox().apply { setPadding(12.dp, 11.dp, 12.dp, 11.dp); background = ripple(null, 16f) }
        val top = a.hbox()
        val ic = FrameLayout(a).apply { background = round(k.color and 0x00FFFFFF or 0x24000000, 11f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic(if (k == Kind.FOLDER) "folderfill" else k.icon, k.color)) }, FrameLayout.LayoutParams(19.dp, 19.dp, Gravity.CENTER))
        top.addView(ic, lp(36.dp, 36.dp).m(r = 12.dp))
        val tc = a.vbox()
        tc.addView(a.label(f.name, 15f, Pal.text, lines = 1), lp(MATCH, WRAP))
        val pct = size * 100.0 / total
        tc.addView(a.label(fmtSize(size) + "  ·  " + (if (pct < 1) "<1" else "%.0f".format(pct)) + "%", 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 3.dp))
        top.addView(tc, lp(0, WRAP, 1f))
        if (f.isDirectory) top.addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(16.dp, 16.dp))
        r.addView(top, lp(MATCH, WRAP))
        val track = FrameLayout(a).apply { background = round(Pal.card2, 4f) }
        val fill = View(a).apply { background = round(k.color, 4f); pivotX = 0f; scaleX = 0f }
        track.addView(fill, FrameLayout.LayoutParams(MATCH, MATCH))
        r.addView(track, lp(MATCH, 6.dp).m(l = 48.dp, t = 8.dp))
        fill.animate().scaleX((size.toFloat() / total).coerceIn(0.01f, 1f)).setStartDelay(60L * minOf(i, 12)).setDuration(700).setInterpolator(DecelerateInterpolator(2f)).start()
        r.setOnClickListener {
            if (f.isDirectory) a.push(AnalyzerScreen(a, f))
            else when (k) { Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.TEXT -> ViewerActivity.open(a, f); else -> Open.with(a, f) }
        }
        r.popIn(30L * minOf(i, 12), 10f)
        return r
    }

    override fun resume() { load() }
}
