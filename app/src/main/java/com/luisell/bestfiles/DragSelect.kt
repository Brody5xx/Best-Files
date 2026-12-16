package com.luisell.bestfiles

import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.recyclerview.widget.RecyclerView

/**
 * Marcar deslizando el dedo (como en Google Fotos):
 *  - Mantener presionado y, sin soltar, deslizar: marca todo por donde pasas.
 *  - Con cosas ya marcadas: deslizar hacia un lado (o desde la bolita, en lista) empieza a marcar.
 *  - Deslizar hacia arriba o abajo sigue moviendo la lista.
 *  - Si empiezas sobre algo marcado, desmarca.
 *  - Cerca del borde de arriba o de abajo, la lista se mueve sola.
 */
class DragSelect(
    private val rv: RecyclerView,
    private val selecting: () -> Boolean,
    private val isSel: (Int) -> Boolean,
    private val setSel: (Int, Boolean) -> Unit,
    private val changed: () -> Unit,
    private val checkColumn: () -> Boolean = { false },   // en lista: la bolita está a la derecha
) : RecyclerView.OnItemTouchListener {
    private val slop = ViewConfiguration.get(rv.context).scaledTouchSlop
    private var active = false; private var armed = false; private var decided = false
    private var anchor = -1; private var last = -1; private var target = true
    private var snapshot: Map<Int, Boolean> = emptyMap()
    private var downX = 0f; private var downY = 0f; private var downPos = -1
    private var lastX = 0f; private var lastY = 0f
    private var scrollSpeed = 0

    private fun posAt(x: Float, y: Float): Int {
        val v = rv.findChildViewUnder(x, y) ?: return -1
        return rv.getChildAdapterPosition(v)
    }

    /** Lo llama el "mantener presionado" que empieza la selección: si el dedo sigue y se mueve, marca */
    fun armFrom(pos: Int) { if (pos < 0) return; armed = true; start(pos, true) }

    private fun start(pos: Int, tgt: Boolean) {
        val n = rv.adapter?.itemCount ?: 0
        anchor = pos; last = pos; target = tgt; active = true
        snapshot = (0 until n).associateWith { isSel(it) }
        rv.parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun applyRange(to: Int) {
        if (to < 0 || to == last) return
        val lo = minOf(anchor, to, last); val hi = maxOf(anchor, to, last)
        val a = minOf(anchor, to); val b = maxOf(anchor, to)
        for (i in lo..hi) {
            val want = if (i in a..b) target else snapshot[i] ?: false
            if (isSel(i) != want) { setSel(i, want); rv.adapter?.notifyItemChanged(i, "sel") }
        }
        last = to
        rv.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        changed()
    }

    private val autoScroll = object : Runnable {
        override fun run() {
            if (!active || scrollSpeed == 0) return
            rv.scrollBy(0, scrollSpeed)
            applyRange(posAt(lastX, lastY.coerceIn(1f, rv.height - 1f)))
            rv.postOnAnimation(this)
        }
    }

    private fun stop() {
        active = false; armed = false; decided = false; scrollSpeed = 0
        rv.removeCallbacks(autoScroll)
    }

    override fun onInterceptTouchEvent(r: RecyclerView, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (armed && !active) armed = false; downX = e.x; downY = e.y; downPos = posAt(e.x, e.y); decided = false; if (!armed) active = false }
            MotionEvent.ACTION_MOVE -> {
                if (armed && active) return true
                if (!selecting() || decided || downPos < 0) return false
                val dx = e.x - downX; val dy = e.y - downY
                if (Math.hypot(dx.toDouble(), dy.toDouble()) < slop) return false
                decided = true
                val fromCheck = checkColumn() && downX > rv.width - 72 * rv.resources.displayMetrics.density
                if (Math.abs(dx) > Math.abs(dy) * 1.2f || fromCheck) {
                    start(downPos, !isSel(downPos))
                    setSel(downPos, target); rv.adapter?.notifyItemChanged(downPos, "sel"); changed()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> stop()
        }
        return false
    }

    override fun onTouchEvent(r: RecyclerView, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                lastX = e.x; lastY = e.y
                applyRange(posAt(e.x, e.y.coerceIn(1f, rv.height - 1f)))
                val edge = 70 * rv.resources.displayMetrics.density
                val sp = when { e.y < edge -> -((edge - e.y) / 4).toInt().coerceAtLeast(4); e.y > rv.height - edge -> ((e.y - (rv.height - edge)) / 4).toInt().coerceAtLeast(4); else -> 0 }
                if (sp != 0 && scrollSpeed == 0) { scrollSpeed = sp; rv.postOnAnimation(autoScroll) } else scrollSpeed = sp
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> stop()
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallow: Boolean) {}
}
