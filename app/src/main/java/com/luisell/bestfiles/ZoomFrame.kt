package com.luisell.bestfiles

import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView

/**
 * Zoom con dos dedos para cualquier contenido (PDF, Word, Excel...).
 *  - Pellizcar: acercar / alejar (1x a 5x)
 *  - Doble toque: acercar donde tocas, o volver a normal
 *  - Con zoom: un dedo mueve la página hacia cualquier lado
 */
class ZoomFrame(c: Context) : FrameLayout(c) {
    var scale = 1f; private set
    private var tx = 0f; private var ty = 0f
    private val maxScale = 5f
    /** Avisa cuando el zoom se queda quieto (para dibujar con más detalle) */
    var onSettled: ((Float) -> Unit)? = null
    private val child get() = if (childCount > 0) getChildAt(0) else null

    private fun scrollTarget(v: View? = child): View? {
        if (v == null) return null
        if (v is RecyclerView || v is ScrollView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) scrollTarget(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun apply() {
        val ch = child ?: return
        val w = width.toFloat(); val h = height.toFloat()
        tx = tx.coerceIn(minOf(0f, w - w * scale), 0f)
        ty = ty.coerceIn(minOf(0f, h - h * scale), 0f)
        ch.pivotX = 0f; ch.pivotY = 0f
        ch.scaleX = scale; ch.scaleY = scale
        ch.translationX = tx; ch.translationY = ty
    }

    private fun zoomTo(s: Float, fx: Float, fy: Float) {
        val ns = s.coerceIn(1f, maxScale)
        tx = fx - (fx - tx) * (ns / scale); ty = fy - (fy - ty) * (ns / scale)
        scale = ns
        if (scale <= 1.01f) { scale = 1f; tx = 0f; ty = 0f }
        apply()
    }

    private fun animateTo(s: Float, fx: Float, fy: Float) {
        val from = scale
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260; interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { zoomTo(from + (s - from) * (it.animatedValue as Float), fx, fy) }
            addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { settled() } })
            start()
        }
    }

    private fun settled() { removeCallbacks(settleR); postDelayed(settleR, 250) }
    private val settleR = Runnable { onSettled?.invoke(scale) }

    private val scaler = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomTo(scale * d.scaleFactor, d.focusX, d.focusY); return true }
        override fun onScaleEnd(d: ScaleGestureDetector) { settled() }
    })

    // mover con un dedo cuando hay zoom: primero se mueve la vista; lo que sobra baja o sube la lista
    private val mover = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scale <= 1f) return false
            tx -= dx
            val h = height.toFloat(); val minTy = minOf(0f, h - h * scale)
            val want = ty - dy
            ty = want.coerceIn(minTy, 0f)
            val left = ty - want           // lo que la vista no pudo mover
            if (left != 0f) scrollTarget()?.scrollBy(0, (left / scale).toInt())
            apply(); return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (scale <= 1f) return false
            when (val t = scrollTarget()) { is RecyclerView -> t.fling(0, (-vy / scale).toInt()); is ScrollView -> t.fling((-vy / scale).toInt()) }
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1.2f) animateTo(1f, e.x, e.y) else animateTo(2.5f, e.x, e.y)
            return true
        }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { performClick(); return true }
    })

    private var multi = false
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        // el doble toque y el pellizco se miran siempre; mover con un dedo solo si hay zoom
        mover.onTouchEvent(e); scaler.onTouchEvent(e)
        if (e.pointerCount > 1) { multi = true; return true }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) multi = false
        return scale > 1f && e.actionMasked == MotionEvent.ACTION_MOVE
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        if (!scaler.isInProgress && e.pointerCount == 1) mover.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) { multi = false; if (scale > 1f) settled() }
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); apply() }

    fun reset() { scale = 1f; tx = 0f; ty = 0f; apply() }
}
