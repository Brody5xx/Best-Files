package com.luisell.bestfiles

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaGaleriaTest {
    private fun idle() { repeat(8) { Thread.sleep(150); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)) } }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.text.isNotBlank()) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }
    private fun find(v: View): RecyclerView? { if (v is RecyclerView) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }; return null }

    @Test fun galeria() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()
        val cam = File(Storage.root, "DCIM/Camera").apply { mkdirs() }
        val colors = intArrayOf(0xFF4F7CFF.toInt(), 0xFFFF8A3D.toInt(), 0xFF2BB673.toInt(), 0xFFE0457B.toInt(), 0xFF8E5CF7.toInt(), 0xFFF2C94C.toInt(), 0xFF26A69A.toInt())
        val day = 86_400_000L; val t0 = 1_765_000_000_000L
        val pts = (0 until 10).map { i ->
            val f = File(cam, "IMG_$i.jpg")
            val bm = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888); Canvas(bm).drawColor(colors[i % colors.size])
            f.outputStream().use { bm.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            GeoIndex.P(f.absolutePath, 40.7, -73.6, t0 - (if (i < 4) 0 else if (i < 8) day else 5 * day) - i * 60_000L)
        }
        val g = PlaceGallery(act, "Pueblo de Ejemplo, Estado, País", pts); act.push(g, false); idle()
        val v = g.view
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340); idle()
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val rv = find(v)!!
        println("filas: ${rv.adapter!!.itemCount}  textos: ${texts(v)}")
        assertEquals(13, rv.adapter!!.itemCount) // 3 días + 10 fotos
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }
        File("/tmp/capturas/182_galeria_lugar.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // tocar la 3a foto del segundo día: sale el panel con opciones
        val vh = rv.findViewHolderForAdapterPosition(7)!!
        vh.itemView.performClick(); idle()
        val dlg = org.robolectric.shadows.ShadowDialog.getLatestDialog(); val dv = dlg.window!!.decorView
        val tx = texts(dv)
        println("panel: ${tx.filter { it in listOf("Abrir", "Compartir", "Marcar", "Más") }}  nombre: ${tx.firstOrNull { it.endsWith(".jpg") }}")
        assertTrue(tx.containsAll(listOf("Abrir", "Compartir", "Marcar", "Más")))
        fun click(v: View, t: String): Boolean { if (v is TextView && v.text == t) { var x: View? = v; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; x?.performClick(); return true }; if (v is ViewGroup) for (k in 0 until v.childCount) if (click(v.getChildAt(k), t)) return true; return false }
        click(dv, "Abrir"); idle()
        val i: Intent = shadowOf(act).nextStartedActivity
        val va = Robolectric.buildActivity(ViewerActivity::class.java, i).setup().visible().get(); idle()
        val sib = ReflectionHelpers.getField<List<File>>(va, "siblings")
        println("abrió: ${i.getStringExtra("path")?.substringAfterLast('/')}  para deslizar: ${sib.size} fotos  contador: ${texts(va.window.decorView).firstOrNull { it.contains(" / ") }}")
        assertEquals(10, sib.size)
    
        // Marcar: se abren como archivos, con esa foto marcada
        vh.itemView.performClick(); idle()
        click(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "Marcar"); idle()
        val fs = act.stack.last() as FilesScreen
        val ad = ReflectionHelpers.getField<FileAdapter>(fs, "adapter")
        println("Marcar -> pantalla de archivos, marcadas: ${ad.selected.size}")
        assertEquals(1, ad.selected.size)
    }
}
