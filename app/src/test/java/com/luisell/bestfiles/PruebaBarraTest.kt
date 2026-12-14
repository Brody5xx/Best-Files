package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaBarraTest {
    private fun espera() { val l = java.util.concurrent.CountDownLatch(1); val f = Soundbar::class.java.getDeclaredField("ex").apply { isAccessible = true }.get(Soundbar) as java.util.concurrent.ExecutorService; f.execute { l.countDown() }; l.await() }
    @Test fun barra() {
        if (System.getenv("CAPTURAS") == null) return
        Prefs.init(org.robolectric.RuntimeEnvironment.getApplication())
        val nueva = Soundbar.probe("127.0.0.2")!!
        println("nueva: ${nueva.name} tipo=${nueva.type}")
        Soundbar.link(nueva)
        Soundbar.volUp(); Soundbar.volUp(); Soundbar.input("HDMI_IN1"); Soundbar.setVolume(15); espera()
        var v: Int? = null; Soundbar.volume { v = it }; espera(); Thread.sleep(200); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        println("volumen nueva = $v")
        assertTrue(v == 15)
        val vieja = Soundbar.probe("127.0.0.3")!!
        println("vieja: ${vieja.name} tipo=${vieja.type} puerto=${vieja.port}")
        Soundbar.link(vieja); Soundbar.volUp(); Soundbar.input("D_IN"); Soundbar.power(false); espera()
        println(File("/tmp/sam/bar.txt").readText().lines().filter { it.isNotBlank() }.joinToString("\n") { it.take(150) })
        assertTrue(vieja.name == "Sala Soundbar" && File("/tmp/sam/bar.txt").readText().contains("val=\"13\""))
    }

    @Test fun fotosParecidas() {
        if (System.getenv("CAPTURAS") == null) return
        fun photo(seed: Int, w: Int, h: Int): Bitmap {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val r = java.util.Random(seed.toLong())
            c.drawColor(Color.rgb(r.nextInt(255), r.nextInt(255), r.nextInt(255)))
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            repeat(12) { p.color = Color.rgb(r.nextInt(255), r.nextInt(255), r.nextInt(255)); c.drawCircle(r.nextFloat() * w, r.nextFloat() * h, (0.05f + r.nextFloat() * 0.3f) * w, p) }
            return b
        }
        val m = Similar::class.java.getDeclaredMethod("dhash", Bitmap::class.java).apply { isAccessible = true }
        fun hash(b: Bitmap) = m.invoke(Similar, b) as Long
        val a = photo(1, 1200, 900)
        val chica = Bitmap.createScaledBitmap(a, 400, 300, true)                       // la misma, reenviada más pequeña
        val editada = a.copy(Bitmap.Config.ARGB_8888, true).also { Canvas(it).drawRect(0f, 0f, 120f, 90f, Paint().apply { color = Color.WHITE }) } // con una marquita
        val otra = photo(2, 1200, 900)
        val d1 = java.lang.Long.bitCount(hash(a) xor hash(chica)); val d2 = java.lang.Long.bitCount(hash(a) xor hash(editada)); val d3 = java.lang.Long.bitCount(hash(a) xor hash(otra))
        println("diferencias: misma más chica=$d1, con marquita=$d2, otra foto=$d3")
        assertTrue(d1 <= 4 && d2 <= 8 && d3 > 12)
    }
}
