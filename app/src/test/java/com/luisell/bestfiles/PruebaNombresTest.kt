package com.luisell.bestfiles
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaNombresTest {
    private fun idle() { repeat(6) { Thread.sleep(120); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    @Test fun nombres() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()
        val home = act.stack.first()
        fun sv(v: View): ScrollView? { if (v is ScrollView) return v; if (v is ViewGroup) for (i in 0 until v.childCount) sv(v.getChildAt(i))?.let { return it }; return null }
        val col = sv(home.view)!!.getChildAt(0)
        col.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); col.layout(0, 0, 1080, col.measuredHeight); idle()
        col.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); col.layout(0, 0, 1080, col.measuredHeight)
        val cut = ArrayList<String>()
        fun walk(v: View) { if (v is TextView && v.layout != null) { val l = v.layout; for (i in 0 until l.lineCount) if (l.getEllipsisCount(i) > 0) cut += v.text.toString(); if (v.maxLines == 2 && v.paint.measureText(v.text.toString().split(' ').maxByOrNull { it.length } ?: "") > v.width - v.paddingLeft - v.paddingRight + 1) cut += "partida: " + v.text }; if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
        walk(col)
        println("nombres cortados: $cut"); fun dbg(v: View) { if (v is TextView && (v.text == "Documentos" || v.text == "Comprimidos")) println("dbg ${v.text} size=${v.textSize} w=${v.width} need=${v.paint.measureText(v.text.toString())} pad=${v.paddingLeft}"); if (v is ViewGroup) for (i in 0 until v.childCount) dbg(v.getChildAt(i)) }; dbg(col)
        val bm = Bitmap.createBitmap(1080, col.measuredHeight, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); col.draw(it) }
        File("/tmp/capturas/130_inicio_completo.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(cut.none { !it.contains("…") && it.length < 40 })
    }
}
