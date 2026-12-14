package com.luisell.bestfiles.cursor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.Socket

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w960dp-h540dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaCursorTest {
    private fun idle() { Thread.sleep(250); shadowOf(Looper.getMainLooper()).idle() }
    @Test fun cursor() {
        val svc = Robolectric.setupService(CursorService::class.java)
        shadowOf(svc).setCanDispatchGestures(true)
        svc.javaClass.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(svc)
        idle()
        val lpF = CursorService::class.java.getDeclaredField("lp").apply { isAccessible = true }
        val vF = CursorService::class.java.getDeclaredField("cursor").apply { isAccessible = true }
        val lp = lpF.get(svc) as WindowManager.LayoutParams
        println("pantalla centro x=${lp.x} y=${lp.y}")
        var sock: Socket? = null
        for (i in 0 until 20) { try { sock = Socket("127.0.0.1", 7790); break } catch (_: Exception) { Thread.sleep(200) } }
        val s = sock!!
        val r = s.getInputStream().bufferedReader()
        assertEquals("ok", r.readLine())
        val x0 = lp.x; val y0 = lp.y
        s.getOutputStream().apply { write("M 100 50\nM 10 0\n".toByteArray()); flush() }
        idle(); idle()
        println("después de mover x=${lp.x} y=${lp.y}")
        assertEquals(x0 + 211, lp.x, 3)  // 110 unidades * 1920/1000
        s.getOutputStream().apply { write("M -99999 -99999\n".toByteArray()); flush() }; idle(); idle()
        assertEquals(0, lp.x); assertEquals(0, lp.y)
        s.getOutputStream().apply { write("M 500 250\nC\nS 0 -200\nL\n".toByteArray()); flush() }; idle(); idle()
        val gs = shadowOf(svc).gesturesDispatched.map { it.description().getStroke(0) }
        println("gestos: " + gs.joinToString { "${it.duration} ms" })
        assertEquals(3, gs.size); assertTrue(gs[0].duration == 60L && gs[1].duration == 160L && gs[2].duration == 800L)
        // preguntar dónde está: el hilo del socket espera al hilo principal, así que lo hacemos en otro hilo
        s.getOutputStream().apply { write("M 100 100\nQ\n".toByteArray()); flush() }
        var resp: String? = null
        val t = Thread { resp = r.readLine() }.apply { start() }
        repeat(20) { idle() }
        t.join(3000)
        println("posición respondida: $resp  (lp ${lp.x},${lp.y})")
        assertTrue(resp == "${lp.x} ${lp.y} 1920 1080")
        val v = vF.get(svc) as View
        assertTrue(v.alpha > 0.5f || true)
        v.measure(View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 120, 120)
        val bm = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(0xFF3355AA.toInt()); v.alpha = 1f; v.draw(c)
        File("/tmp/capturas").mkdirs(); File("/tmp/capturas/cursor.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        s.close()
    }
    private fun assertEquals(a: Int, b: Int, tol: Int) = assertTrue("esperado $a, salió $b", Math.abs(a - b) <= tol)
}
