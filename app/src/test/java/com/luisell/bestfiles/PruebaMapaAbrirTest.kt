package com.luisell.bestfiles

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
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
class PruebaMapaAbrirTest {
    private fun idle() { repeat(8) { Thread.sleep(150); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    private fun rvs(v: View, out: MutableList<RecyclerView> = ArrayList()): List<RecyclerView> { if (v is RecyclerView) out += v; if (v is ViewGroup) for (i in 0 until v.childCount) rvs(v.getChildAt(i), out); return out }
    @Test fun abrir() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()
        val cam = File(Storage.root, "DCIM/Camera").apply { mkdirs() }
        for (i in 0 until 8) File(cam, "20251129_17113$i.jpg").outputStream().use { Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF888888.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        val f = File(cam, "20251129_171137.jpg")
        val p = GeoIndex.P(f.absolutePath, 40.7, -73.6, f.lastModified())
        val ms = PhotoMapScreen(act); act.push(ms, false); idle()
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(ms, "gallery", org.robolectric.util.ReflectionHelpers.ClassParameter.from(String::class.java, "1 foto aquí"), org.robolectric.util.ReflectionHelpers.ClassParameter.from(List::class.java, listOf(p)))
        idle()
        val fs = act.stack.last() as FilesScreen
        val r = rvs(fs.view).first(); r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.EXACTLY)); r.layout(0, 0, 1080, 1500); idle()
        r.findViewHolderForAdapterPosition(0)!!.itemView.performClick(); idle()
        run { fun click(v: View, t: String): Boolean { if (v is android.widget.TextView && v.text == t) { var x: View? = v; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; x?.performClick(); return true }; if (v is android.view.ViewGroup) for (k in 0 until v.childCount) if (click(v.getChildAt(k), t)) return true; return false }
            click(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "Abrir") }; idle()
        val i: Intent = shadowOf(act).nextStartedActivity
        println("abre: ${i.component?.shortClassName} ${i.extras?.keySet()}")
        val va = Robolectric.buildActivity(ViewerActivity::class.java, i).setup().visible().get()
        repeat(6) { Thread.sleep(500); idle() }
        println("visor abierto sin cerrarse: ${!va.isFinishing}")
        // pestaña "Por lugar"
        val ms2 = PhotoMapScreen(act); act.push(ms2, false); idle()
        org.robolectric.util.ReflectionHelpers.setField(ms2, "pts", (0 until 8).map { k -> GeoIndex.P(File(cam, "20251129_17113$k.jpg").absolutePath, 40.7 + k * 0.3, -73.6, System.currentTimeMillis()) })
        org.robolectric.util.ReflectionHelpers.setField(ms2, "tab", 1)
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(ms2, "places")
        val pl = org.robolectric.util.ReflectionHelpers.getField<RecyclerView>(ms2, "placesList")
        pl.visibility = View.VISIBLE
        ms2.view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); ms2.view.layout(0, 0, 1080, 2340)
        repeat(4) { Thread.sleep(300); idle() }
        println("por lugar: ${pl.adapter?.itemCount} lugares, filas dibujadas=${pl.childCount}")
        // como en el teléfono: llegan los nombres de los lugares y la lista se actualiza (antes aquí se cerraba)
        val names = org.robolectric.util.ReflectionHelpers.getField<HashMap<String, String>>(ms2, "placeNames")
        for (k in 0 until 8) names[String.format(java.util.Locale.US, "%.1f,%.1f", 40.7 + k * 0.3, -73.6)] = "Lugar de prueba $k"
        repeat(3) { pl.adapter!!.notifyDataSetChanged(); pl.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY)); pl.layout(0, 0, 1080, 2000); Thread.sleep(300); idle() }
        println("con nombres: " + (0 until pl.childCount).map { ((pl.getChildAt(it) as ViewGroup).getChildAt(1) as ViewGroup).getChildAt(0).let { t -> (t as android.widget.TextView).text } })
        // foto gigante (como las de 50 megapíxeles): antes se cargaba completa y cerraba la app
        val big = File(cam, "gigante.jpg"); big.outputStream().use { Bitmap.createBitmap(8160, 6120, Bitmap.Config.RGB_565).apply { eraseColor(0xFF336699.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 70, it) }
        val b = Thumbs.decodeSampled(big, 2160, 4096)!!
        println("foto gigante 8160x6120 se abre como ${b.width}x${b.height} (${b.byteCount / 1024 / 1024} MB en memoria)")
        org.junit.Assert.assertTrue(b.byteCount < 60 * 1024 * 1024)
    }
}
