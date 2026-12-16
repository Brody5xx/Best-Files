package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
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
class PruebaDeslizarTest {
    private var t = SystemClock.uptimeMillis()
    private fun ev(a: Int, x: Float, y: Float): MotionEvent { t += 16; return MotionEvent.obtain(t - 400, t, a, x, y, 0) }
    private fun idle() { repeat(6) { Thread.sleep(120); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    private fun rv(v: View): RecyclerView? { if (v is RecyclerView) return v; if (v is ViewGroup) for (i in 0 until v.childCount) rv(v.getChildAt(i))?.let { return it }; return null }
    private fun center(r: RecyclerView, pos: Int): Pair<Float, Float> { val v = r.findViewHolderForAdapterPosition(pos)!!.itemView; return (v.left + v.width / 2f) to (v.top + v.height / 2f) }
    private fun swipe(r: RecyclerView, pts: List<Pair<Float, Float>>) {
        r.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, pts[0].first, pts[0].second))
        for (i in 1 until pts.size) { val (x0, y0) = pts[i - 1]; val (x1, y1) = pts[i]; for (k in 1..6) r.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * k / 6, y0 + (y1 - y0) * k / 6)) }
        r.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, pts.last().first, pts.last().second)); idle()
    }
    @Test fun deslizar() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val d = File(Storage.root, "Videos").apply { mkdirs() }
        for (i in 0 until 40) File(d, "Screen_Recording_%02d.txt".format(i)).writeText("x")
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        val fs = FilesScreen(act, Mode.Folder(d)); act.push(fs, false); idle()
        val tg = FilesScreen::class.java.getDeclaredMethod("toggleGrid", android.widget.ImageView::class.java).apply { isAccessible = true }
        tg.invoke(fs, android.widget.ImageView(act)); idle()
        val r = rv(fs.view)!!; r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.EXACTLY)); r.layout(0, 0, 1080, 1800); idle()
        val ad = r.adapter as FileAdapter
        fun sel() = ad.items.indices.filter { ad.items[it].path in ad.selected }
        // 1) mantener presionado el 0 y, sin soltar, arrastrar hasta el 7
        r.findViewHolderForAdapterPosition(0)!!.itemView.performLongClick()
        val (x0, y0) = center(r, 0); val (x7, y7) = center(r, 7)
        for (k in 1..10) r.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, x0 + (x7 - x0) * k / 10, y0 + (y7 - y0) * k / 10))
        r.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, x7, y7)); idle()
        println("mantener y arrastrar del 0 al 7: marcados ${sel()}")
        assertTrue(sel() == (0..7).toList())
        // 2) deslizar hacia un lado desde el 9 hasta el 14 (con cosas marcadas)
        swipe(r, listOf(center(r, 9), center(r, 10), center(r, 14)))
        println("deslizar de lado del 9 al 14: marcados ${sel()}")
        assertTrue(sel().containsAll((9..14).toList()))
        // 3) deslizar de lado empezando en uno marcado: desmarca
        swipe(r, listOf(center(r, 3), center(r, 4), center(r, 5)))
        println("empezar sobre uno marcado (3 a 5): marcados ${sel()}")
        assertTrue(sel().none { it in 3..5 })
        // 4) deslizar hacia arriba: mueve la lista, no marca
        val before = sel().size
        val (cx, cy) = center(r, 12)
        swipe(r, listOf(cx to cy, cx to cy - 200, cx to cy - 600))
        println("deslizar hacia arriba: marcados ${sel().size} (antes $before), la lista se movió ${r.computeVerticalScrollOffset()} px")
        assertTrue(sel().size == before)
        // Apps
        val apps = AppsScreen(act); act.push(apps, false); idle()
        val ar = rv(apps.view)!!; ar.measure(1080, 1800); ar.layout(0, 0, 1080, 1800); idle()
        println("apps en la lista: ${ar.adapter?.itemCount}")
        if ((ar.adapter?.itemCount ?: 0) > 0) {
            ar.findViewHolderForAdapterPosition(0)!!.itemView.performLongClick(); idle()
            fun find(v: View, tx: String): View? { if (v is TextView && v.text.toString() == tx) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), tx)?.let { return it }; return null }
            println("barra de apps: " + listOf("Compartir", "Guardar APK", "A la TV", "Desinstalar").map { it + if (find(apps.view, it) != null) " ✓" else " ✗" } + "  título: " + (find(apps.view, "1 seleccionada") != null))
            val v = act.window.decorView
            v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
            val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }
            File("/tmp/capturas/115_apps.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
