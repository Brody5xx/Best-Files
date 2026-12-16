package com.luisell.bestfiles

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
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
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.text.isNotBlank() && v.isShown) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }
    private fun find(v: View): RecyclerView? { if (v is RecyclerView) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }; return null }
    private fun lay(v: View) { repeat(2) { v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340); idle() } }
    private fun still(v: View) { v.clearAnimation(); v.animation = null; if (v is ViewGroup) { v.layoutAnimation = null; for (i in 0 until v.childCount) still(v.getChildAt(i)) } }
    private fun shot(v: View, n: String) { lay(v); still(v); lay(v); val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }; File("/tmp/capturas/$n.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun click(v: View, t: String): Boolean { if (v is TextView && v.text == t) { var x: View? = v; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; x?.performClick(); return true }; if (v is ViewGroup) for (k in 0 until v.childCount) if (click(v.getChildAt(k), t)) return true; return false }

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
        val ms = PhotoMapScreen(act); act.push(ms, false); idle()
        ReflectionHelpers.callInstanceMethod<Unit>(ms, "gallery", ReflectionHelpers.ClassParameter.from(String::class.java, "10 fotos aquí"), ReflectionHelpers.ClassParameter.from(List::class.java, pts))
        idle()
        val fs = act.stack.last() as FilesScreen
        val v = fs.view; lay(v)
        val rv = find(v)!!
        println("galería: ${rv.adapter!!.itemCount} fotos  textos: ${texts(v)}")
        assertEquals(10, rv.adapter!!.itemCount)
        shot(v, "183_galeria")
        // tocar (sin marcar): panel de opciones
        rv.findViewHolderForAdapterPosition(5)!!.itemView.performClick(); idle()
        val dv = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        println("tocar: ${texts(dv).filter { it in listOf("Abrir", "Compartir", "Marcar", "Más") }}")
        org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss(); idle()
        // mantener presionado: marcar, y tocar otras para marcarlas también
        rv.findViewHolderForAdapterPosition(0)!!.itemView.performLongClick(); idle()
        rv.findViewHolderForAdapterPosition(2)!!.itemView.performClick(); idle()
        rv.findViewHolderForAdapterPosition(5)!!.itemView.performClick(); idle()
        val ad = ReflectionHelpers.getField<FileAdapter>(fs, "adapter")
        val t = texts(v)
        println("marcadas: ${ad.selected.size}  arriba: ${t.firstOrNull { it.contains("seleccionad") }}  barra: ${t.filter { it in listOf("Compartir", "Copiar", "Mover", "Renombrar", "Borrar", "Más") }}")
        assertEquals(3, ad.selected.size)
        shot(v, "184_galeria_marcadas")
        // desmarcar tocando de nuevo
        rv.findViewHolderForAdapterPosition(2)!!.itemView.performClick(); idle()
        assertEquals(2, ad.selected.size)
        fs.exitSelection(); idle()
        // Abrir desde el panel: grande y deslizando por todas
        rv.findViewHolderForAdapterPosition(5)!!.itemView.performClick(); idle()
        click(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "Abrir"); idle()
        val i: Intent = shadowOf(act).nextStartedActivity
        val va = Robolectric.buildActivity(ViewerActivity::class.java, i).setup().visible().get(); idle()
        val sib = ReflectionHelpers.getField<List<File>>(va, "siblings")
        println("abrir: ${texts(va.window.decorView).firstOrNull { it.contains(" / ") }}")
        assertEquals(10, sib.size)
    }
}
