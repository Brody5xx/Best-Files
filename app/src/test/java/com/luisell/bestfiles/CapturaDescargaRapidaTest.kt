package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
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
class CapturaDescargaRapidaTest {
    @Test fun pantalla() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).putString("fdl_jobs", "[]").apply(); L.update()
        Sorter.downloads.mkdirs()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        FastDl.load()
        // una terminada
        val d = FastDl.Job("a1", "http://127.0.0.1:8765/archivo"); FastDl.conns = 16; FastDl.run(ctx, d); synchronized(FastDl) { FastDl.jobs.add(d) }
        // una bajando con 16 (servidor lento: se para a la mitad para la foto)
        FastDl.conns = 16
        val r = FastDl.Job("b2", "http://127.0.0.1:8765/archivo"); synchronized(FastDl) { FastDl.jobs.add(0, r) }
        val th = Thread { FastDl.run(ctx, r) }.apply { start() }
        Thread.sleep(700)
        val pg = FastDl.Job("c3", "http://127.0.0.1:8765/pagina"); FastDl.run(ctx, pg); pg.pageShown = true; synchronized(FastDl) { FastDl.jobs.add(0, pg) }
        val sc = FastDlScreen(act); act.push(sc, false)
        repeat(4) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }
        val v = sc.view
        repeat(2) { v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340) }
        fun still(x: View) { x.clearAnimation(); x.animate().cancel(); x.alpha = 1f; x.translationY = 0f; if (x is android.view.ViewGroup) for (i in 0 until x.childCount) still(x.getChildAt(i)) }
        still(v); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }
        File("/tmp/capturas/190_descarga_rapida.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FastDl.pause(r); th.join(5000)
    }
}
