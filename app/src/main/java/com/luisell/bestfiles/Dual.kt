package com.luisell.bestfiles

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import java.io.File

/** Doble panel: dos carpetas a la vez para pasar archivos de una a otra */
class DualScreen(a: MainActivity, top: File, bottom: File) : Screen(a) {
    override val view = a.vbox()
    private val p1 = FilesScreen(a, Mode.Folder(top), dual = true)
    private val p2 = FilesScreen(a, Mode.Folder(bottom), dual = true)
    private var active = p1
    private val w1 = Pane(a) { setActive(p1) }
    private val w2 = Pane(a) { setActive(p2) }
    private val line1 = View(a)
    private val line2 = View(a)

    private class Pane(c: Context, val onTouch: () -> Unit) : FrameLayout(c) {
        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean { if (ev.actionMasked == MotionEvent.ACTION_DOWN) onTouch(); return false }
    }

    init {
        view.setBackgroundColor(Pal.bg)
        p1.other = p2; p2.other = p1
        p1.enableDrop(); p2.enableDrop()
        w1.addView(p1.view, FrameLayout.LayoutParams(MATCH, MATCH))
        w2.addView(p2.view, FrameLayout.LayoutParams(MATCH, MATCH))
        view.addView(line1, lp(MATCH, 3.dp))
        view.addView(w1, lp(MATCH, 0, 1f))
        view.addView(View(a).apply { setBackgroundColor(Pal.line) }, lp(MATCH, 1.dp))
        view.addView(line2, lp(MATCH, 3.dp))
        view.addView(w2, lp(MATCH, 0, 1f))
        setActive(p1)
    }

    private fun setActive(p: FilesScreen) {
        active = p
        line1.setBackgroundColor(if (p == p1) Pal.accent else Pal.bg)
        line2.setBackgroundColor(if (p == p2) Pal.accent else Pal.bg)
        w1.animate().alpha(if (p == p1) 1f else 0.82f).setDuration(150).start()
        w2.animate().alpha(if (p == p2) 1f else 0.82f).setDuration(150).start()
    }

    override fun back(): Boolean = active.back()
    override fun resume() { p1.resume(); p2.resume() }
}
