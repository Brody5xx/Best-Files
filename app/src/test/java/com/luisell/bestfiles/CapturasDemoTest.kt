package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CapturasDemoTest {
    @Test fun demos() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); Prefs.sp.edit().putInt("lang", 1).apply(); L.update()
        File("/tmp/capturas").mkdirs()
        for ((id, times) in listOf("copy" to listOf(1500f, 4100f, 6700f, 9300f), "delete" to listOf(4100f, 6700f, 9200f), "basic" to listOf(1400f, 4000f), "tvctl" to listOf(1900f, 4300f))) {
            val d = GuideDemo(ctx, GuideDemo.forTopic(id)!!)
            d.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED); d.layout(0, 0, d.measuredWidth, d.measuredHeight)
            val f = GuideDemo::class.java.getDeclaredField("t").apply { isAccessible = true }
            val row = Bitmap.createBitmap(1000 * times.size, d.measuredHeight, Bitmap.Config.ARGB_8888); val cr = Canvas(row)
            // avanzar en orden para que los pasos se apliquen
            var x = 0f
            for (ms in generateSequence(0f) { it + 100f }.takeWhile { it <= times.last() }) {
                f.setFloat(d, ms)
                val bm = Bitmap.createBitmap(d.measuredWidth, d.measuredHeight, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); d.draw(c)
                if (times.any { Math.abs(it - ms) < 1f }) { cr.drawBitmap(bm, x, 0f, null); x += 1000f }
            }
            File("/tmp/capturas/demo_$id.png").outputStream().use { row.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
