package com.luisell.bestfiles.cursor

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Muestra un cursor encima de todo en la TV.
 * Best Files (en el teléfono) le manda órdenes por la conexión de depuración:
 *   M dx dy  = mover      C = clic      L = clic largo
 *   S dx dy  = desplazar  H = esconder  P = mostrar
 *   Q = ¿dónde está? (responde "x y ancho alto")   K = animación de clic
 */
class CursorService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var cursor: CursorView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var x = 0f; private var y = 0f; private var w = 1920; private var h = 1080
    @Volatile private var server: ServerSocket? = null
    @Volatile private var alive = false
    private val hide = Runnable { cursor?.animate()?.alpha(0f)?.setDuration(300)?.start() }

    override fun onServiceConnected() {
        alive = true
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        measure()
        x = w / 2f; y = h / 2f
        val size = (28 * resources.displayMetrics.density).toInt().coerceAtLeast(36)
        val v = CursorView(this).apply { alpha = 0f }
        val p = WindowManager.LayoutParams(size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START }
        try { wm?.addView(v, p); cursor = v; lp = p; place() } catch (_: Exception) {}
        Thread { serve() }.start()
    }

    private fun measure() {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION") wm?.defaultDisplay?.getRealMetrics(m)
        if (m.widthPixels > 0) { w = m.widthPixels; h = m.heightPixels }
    }

    private fun serve() {
        while (alive) {
            try {
                ServerSocket(7790, 4, InetAddress.getByName("127.0.0.1")).use { ss ->
                    server = ss
                    while (alive) { val s = ss.accept(); Thread { client(s) }.start() }
                }
            } catch (_: Exception) { if (alive) Thread.sleep(1000) }
        }
    }

    private fun client(s: Socket) = try {
        s.use {
            s.tcpNoDelay = true
            s.getOutputStream().apply { write("ok\n".toByteArray()); flush() }
            val r = s.getInputStream().bufferedReader()
            val out = s.getOutputStream()
            while (alive) {
                val line = r.readLine()?.trim() ?: break
                if (line == "Q") {
                    // dice dónde está la flechita (después de terminar los movimientos que llegaron antes)
                    val l = java.util.concurrent.CountDownLatch(1)
                    main.post { measure(); show(); l.countDown() }
                    l.await(2, java.util.concurrent.TimeUnit.SECONDS)
                    out.write("${x.toInt()} ${y.toInt()} $w $h\n".toByteArray()); out.flush()
                } else main.post { cmd(line) }
            }
        }
    } catch (_: Exception) {}

    private fun cmd(line: String) {
        val p = line.split(' ')
        val unit = w / 1000f
        when (p[0]) {
            "M" -> { measure(); x = (x + (p.getOrNull(1)?.toFloatOrNull() ?: 0f) * unit).coerceIn(0f, w - 2f); y = (y + (p.getOrNull(2)?.toFloatOrNull() ?: 0f) * unit).coerceIn(0f, h - 2f); show(); place() }
            "C" -> { show(); pulse(); tap(60) }
            "L" -> { show(); pulse(); tap(800) }
            "S" -> { show(); swipe((p.getOrNull(1)?.toFloatOrNull() ?: 0f) * unit, (p.getOrNull(2)?.toFloatOrNull() ?: 0f) * unit) }
            "P" -> { show() }
            "K" -> { show(); pulse() }
            "H" -> { main.removeCallbacks(hide); hide.run() }
        }
    }

    private fun show() {
        cursor?.let { if (it.alpha < 1f) it.animate().alpha(1f).setDuration(120).start() }
        main.removeCallbacks(hide); main.postDelayed(hide, 8000)
    }
    private fun place() { val v = cursor ?: return; val p = lp ?: return; p.x = x.toInt(); p.y = y.toInt(); try { wm?.updateViewLayout(v, p) } catch (_: Exception) {} }
    private fun pulse() { cursor?.animate()?.scaleX(0.75f)?.scaleY(0.75f)?.setDuration(80)?.withEndAction { cursor?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120)?.start() }?.start() }

    private fun tap(ms: Long) {
        if (Build.VERSION.SDK_INT < 24) return
        val path = Path().apply { moveTo(x + 1, y + 1) }
        try { dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build(), null, null) } catch (_: Exception) {}
    }

    private fun swipe(dx: Float, dy: Float) {
        if (Build.VERSION.SDK_INT < 24) return
        val sx = x.coerceIn(10f, w - 10f); val sy = y.coerceIn(10f, h - 10f)
        val ex = (sx + dx).coerceIn(1f, w - 1f); val ey = (sy + dy).coerceIn(1f, h - 1f)
        val path = Path().apply { moveTo(sx, sy); lineTo(ex, ey) }
        try { dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 160)).build(), null, null) } catch (_: Exception) {}
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() {
        alive = false
        try { server?.close() } catch (_: Exception) {}
        try { cursor?.let { wm?.removeView(it) } } catch (_: Exception) {}
        super.onDestroy()
    }

    /** La flechita del ratón: blanca con borde oscuro y sombra */
    class CursorView(c: Context) : View(c) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL; setShadowLayer(4f, 1f, 2f, 0x88000000.toInt()) }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1F2430.toInt(); style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
        init { setLayerType(LAYER_TYPE_SOFTWARE, null); pivotX = 0f; pivotY = 0f }
        override fun onDraw(cv: Canvas) {
            val s = width / 24f
            line.strokeWidth = 1.6f * s
            val p = Path().apply {
                moveTo(2f * s, 2f * s); lineTo(2f * s, 19f * s); lineTo(6.5f * s, 15f * s); lineTo(9.5f * s, 21.5f * s)
                lineTo(12.5f * s, 20.2f * s); lineTo(9.6f * s, 13.8f * s); lineTo(15.5f * s, 13.8f * s); close()
            }
            cv.drawPath(p, fill); cv.drawPath(p, line)
        }
    }
}
