package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.*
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
class PruebaV42Test {
    private fun idle() { repeat(6) { Thread.sleep(120); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    private fun shot(v: View, name: String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun rvs(v: View, out: MutableList<RecyclerView> = ArrayList()): List<RecyclerView> { if (v is RecyclerView) out += v; if (v is ViewGroup) for (i in 0 until v.childCount) rvs(v.getChildAt(i), out); return out }

    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()
        val root = Storage.root
        val docs = File(root, "Documents").apply { mkdirs() }

        // ---------- 9 y 10) Colores y favoritos ----------
        val trabajo = File(docs, "Trabajo").apply { mkdirs() }; val casa = File(docs, "Casa").apply { mkdirs() }; File(docs, "Viajes").mkdirs()
        val nota = File(docs, "lista.txt").apply { writeText("pan\nleche\nhuevos") }
        Tags.set(trabajo.absolutePath, 4, ""); Tags.set(casa.absolutePath, 3, ""); Tags.set(nota.absolutePath, 0, "")
        Favs.add(casa); Favs.add(nota)
        val fs = FilesScreen(act, Mode.Folder(docs)); act.push(fs, false); idle(); Thread.sleep(400); idle()
        val fr = rvs(fs.view).first(); fr.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY)); fr.layout(0, 0, 1080, 900); idle(); fr.layout(0, 0, 1080, 900)
        // se arman las filas a mano (la lista real tiene una animación de entrada)
        val ad = fr.adapter as FileAdapter
        val box = android.widget.LinearLayout(act).apply { orientation = android.widget.LinearLayout.VERTICAL }
        for (i in 0 until ad.itemCount) { val vh = ad.onCreateViewHolder(fr, ad.getItemViewType(i)); ad.onBindViewHolder(vh, i); box.addView(vh.itemView); println("fila ${ad.items[i].name}: " + vh.name.compoundDrawablesRelative.map { it?.bounds?.toShortString() } + " tag=" + Tags.get(ad.items[i].path)?.color + " fav=" + Favs.has(ad.items[i].file)); if (i == 3) { val t = vh.name; t.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY)); t.layout(0, 0, 600, 100); val b2 = Bitmap.createBitmap(600, 100, Bitmap.Config.ARGB_8888); Canvas(b2).also { it.drawColor(android.graphics.Color.WHITE); t.draw(it) }; File("/tmp/capturas/173_nombre.png").outputStream().use { b2.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
        box.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.AT_MOST)); box.layout(0, 0, 1080, box.measuredHeight)
        val bm = Bitmap.createBitmap(1080, box.measuredHeight, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); box.draw(it) }
        File("/tmp/capturas/170_colores_favoritos.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("favoritos: " + Favs.list().map { it.name } + "  estrella en Casa=${Favs.has(casa)}")
        act.pop(); idle()
        val fav = FavsScreen.make(act); act.push(fav, false); idle(); Thread.sleep(300); idle()
        val r = rvs(fav.view).first(); r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.EXACTLY)); r.layout(0, 0, 1080, 1500)
        println("pantalla favoritos: " + (r.adapter as FileAdapter).items.map { it.name })
        assertEquals(listOf("Casa", "lista.txt"), (r.adapter as FileAdapter).items.map { it.name })
        act.pop(); idle()

        // ---------- 5) Convertir a PDF ----------
        PDFBoxResourceLoader.init(ctx)
        val inputs = ArrayList<File>()
        File("/tmp/arc/doc.docx").takeIf { it.exists() }?.let { inputs += it.copyTo(File(docs, "contrato.docx"), true) }
        File("/tmp/arc/hoja.xlsx").takeIf { it.exists() }?.let { inputs += it.copyTo(File(docs, "gastos.xlsx"), true) }
        inputs += File(docs, "inventario.csv").apply { writeText("Producto,Cantidad,Precio\n" + (1..120).joinToString("\n") { "Tornillo $it,${it * 3},${"%.2f".format(java.util.Locale.US, it * 0.25)}" }) }
        inputs += File(docs, "notas.md").apply { writeText((1..140).joinToString("\n") { "Línea $it: pendientes de la semana, revisar cables y cámaras." }) }
        // cada hoja se guarda como imagen para revisarla (en el teléfono es un PDF de verdad)
        class Img(val name: String) : DocPdf.Sink {
            val pages = ArrayList<Bitmap>(); var cur: Bitmap? = null
            override fun page(w: Int, h: Int, n: Int): Canvas { val b = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.WHITE); cur = b; return Canvas(b).apply { scale(2f, 2f) } }
            override fun done() { cur?.let { pages += it } }
            override fun save(out: File) { pages.forEachIndexed { i, b -> File("/tmp/capturas/172_${name}_$i.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }; out.writeText("ok") }
            override fun close() {}
        }
        for (f in inputs) {
            val o = File(docs, f.nameWithoutExtension + ".pdf")
            val sink = Img(f.nameWithoutExtension)
            DocPdf.testSink = { sink }
            DocPdf.convert(act, f, o, Job())
            println("${f.name} → ${sink.pages.size} hojas (${sink.pages.firstOrNull()?.let { "${it.width / 2}x${it.height / 2}" }})")
            assertTrue(sink.pages.isNotEmpty())
        }
        DocPdf.testSink = null

        // ---------- 6) Fotos en el mapa ----------
        val pics = File(root, "DCIM/Camera").apply { mkdirs() }
        val pts = listOf(40.7580 to -73.9855, 40.7590 to -73.9845, 40.7127 to -74.0059, 40.6892 to -74.0445, 40.7484 to -73.9857).mapIndexed { i, (la, lo) ->
            val f = File(pics, "IMG_$i.jpg"); f.outputStream().use { Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(listOf(0xFF3D7BFF, 0xFFF97316, 0xFF22B07D, 0xFFE5484D, 0xFF8B5CF6)[i].toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            GeoIndex.P(f.absolutePath, la, lo, System.currentTimeMillis() - i * 86_400_000L)
        }
        val ms = PhotoMapScreen(act); act.push(ms, false); idle()
        val mv = org.robolectric.util.ReflectionHelpers.getField<MapView>(ms, "map")
        mv.points = pts
        ms.view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); ms.view.layout(0, 0, 1080, 2340)
        mv.fit(); repeat(10) { Thread.sleep(500); idle() }
        shot(ms.view, "171_mapa")
        println("mapa: ${pts.size} fotos dibujadas")
    }
}
