package com.luisell.bestfiles

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import java.io.File

/** Pestañas: varias carpetas abiertas, como en el navegador */
class TabsScreen(a: MainActivity, start: File) : Screen(a) {
    override val view = a.vbox()
    private val tabs = ArrayList<FilesScreen>()
    private var cur = 0
    private val strip = a.hbox().apply { setPadding(10.dp, 8.dp, 10.dp, 4.dp) }
    private val stripScroll = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(strip) }
    private val body = FrameLayout(a)

    init {
        view.setBackgroundColor(Pal.bg)
        view.addView(stripScroll, lp(MATCH, WRAP))
        view.addView(body, lp(MATCH, 0, 1f))
        add(start)
    }

    fun add(dir: File) {
        val t = FilesScreen(a, Mode.Folder(dir))
        t.tabs = this
        t.onDir = { drawStrip() }
        tabs.add(t)
        select(tabs.size - 1)
        if (tabs.size > 1) Snack.show(t.view, L.t("Pestaña nueva abierta", "New tab opened"))
    }

    private fun select(i: Int) {
        cur = i
        body.removeAllViews()
        val v = tabs[i].view
        (v.parent as? FrameLayout)?.removeView(v)
        body.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        v.alpha = 0f; v.animate().alpha(1f).setDuration(180).start()
        drawStrip()
    }

    private fun close(i: Int) {
        if (tabs.size <= 1) { a.pop(); return }
        tabs.removeAt(i)
        select(minOf(if (i <= cur) maxOf(cur - 1, 0) else cur, tabs.size - 1))
    }

    private fun drawStrip() {
        strip.removeAllViews()
        tabs.forEachIndexed { i, t ->
            val on = i == cur
            val d = t.dir
            val name = if (d == null) "..." else if (d.absolutePath == Storage.rootOf(d, a).absolutePath) Storage.label(d, a) else d.name
            val chip = a.hbox().apply {
                background = ripple(round(if (on) Pal.accent else Pal.card, 14f), 14f)
                setPadding(14.dp, 8.dp, if (on) 6.dp else 14.dp, 8.dp)
                setOnClickListener { if (!on) select(i) }
            }
            chip.addView(ImageView(a).apply { setImageDrawable(Ic("folderfill", if (on) 0xFFFFFFFF.toInt() else Kind.FOLDER.color)) }, lp(16.dp, 16.dp).m(r = 8.dp))
            chip.addView(a.label(name, 13.5f, if (on) 0xFFFFFFFF.toInt() else Pal.text, on, 1).apply { maxWidth = 140.dp })
            if (on) chip.addView(ImageView(a).apply {
                setImageDrawable(Ic("close", 0xFFFFFFFF.toInt(), 2.2f)); setPadding(6.dp, 6.dp, 6.dp, 6.dp)
                setOnClickListener { close(i) }
            }, lp(26.dp, 26.dp).m(l = 4.dp))
            strip.addView(chip, lp(WRAP, WRAP).m(r = 8.dp))
        }
        val plus = FrameLayout(a).apply { background = ripple(round(Pal.card, 14f), 14f); setOnClickListener { add(tabs[cur].dir ?: Storage.root) } }
        plus.addView(ImageView(a).apply { setImageDrawable(Ic("plus", Pal.accent, 2.2f)) }, FrameLayout.LayoutParams(18.dp, 18.dp, Gravity.CENTER))
        strip.addView(plus, lp(36.dp, 36.dp))
        stripScroll.post { strip.getChildAt(cur)?.let { stripScroll.smoothScrollTo(maxOf(0, it.left - 40.dp), 0) } }
    }

    override fun back(): Boolean = tabs[cur].back()
    override fun resume() { tabs[cur].resume() }
}

@Suppress("unused") private fun LinearLayout.n() {}
@Suppress("unused") private fun View.n() {}
