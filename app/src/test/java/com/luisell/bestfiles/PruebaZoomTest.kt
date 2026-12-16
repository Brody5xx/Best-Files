package com.luisell.bestfiles

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PruebaZoomTest {
    private var t0 = SystemClock.uptimeMillis()
    private fun ev(action: Int, vararg pts: Pair<Float, Float>): MotionEvent {
        val props = pts.indices.map { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
        val coords = pts.map { MotionEvent.PointerCoords().apply { x = it.first; y = it.second; pressure = 1f; size = 1f } }.toTypedArray()
        t0 += 16
        return MotionEvent.obtain(t0 - 500, t0, action, pts.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }
    @Test fun zoom() {
        val act = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val z = ZoomFrame(act)
        val rv = RecyclerView(act).apply { layoutManager = LinearLayoutManager(act)
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = 20
                override fun onCreateViewHolder(p: android.view.ViewGroup, t: Int) = object : RecyclerView.ViewHolder(View(act).apply { layoutParams = RecyclerView.LayoutParams(-1, 800) }) {}
                override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {}
            } }
        z.addView(rv, FrameLayout.LayoutParams(-1, -1))
        var settledAt = 0f; z.onSettled = { settledAt = it }
        act.setContentView(z)
        z.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY)); z.layout(0, 0, 1000, 2000)
        // pellizcar: dos dedos que se separan
        z.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 400f to 1000f))
        z.dispatchTouchEvent(ev(MotionEvent.ACTION_POINTER_DOWN or (1 shl 8), 400f to 1000f, 600f to 1000f))
        for (k in 1..12) z.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, (400f - k * 20) to 1000f, (600f + k * 20) to 1000f))
        z.dispatchTouchEvent(ev(MotionEvent.ACTION_POINTER_UP or (1 shl 8), 160f to 1000f, 840f to 1000f))
        z.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, 160f to 1000f))
        repeat(5) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }
        println("después de pellizcar: zoom ${"%.1f".format(z.scale)}x, avisó para dibujar nítido en ${"%.1f".format(settledAt)}x")
        assertTrue(z.scale > 2.5f && settledAt > 2.5f)
        // mover con un dedo hacia arriba: primero mueve la vista, luego la lista
        val before = rv.computeVerticalScrollOffset()
        z.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 500f to 1500f))
        for (k in 1..40) z.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, 500f to (1500f - k * 60)))
        z.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, 500f to -900f))
        shadowOf(Looper.getMainLooper()).idle()
        println("mover un dedo: la vista se movió ${(-rv.translationY).toInt()} px y la lista bajó ${rv.computeVerticalScrollOffset() - before} px")
        assertTrue(rv.computeVerticalScrollOffset() > before)
        // doble toque para volver a normal
        for (k in 0..1) { z.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 500f to 900f)); z.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, 500f to 900f)); t0 += 80 }
        repeat(5) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }
        println("doble toque: zoom ${"%.1f".format(z.scale)}x")
        assertTrue(z.scale == 1f)
    }
}
