package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.DragEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaV39Test {
    private fun idle() { repeat(6) { Thread.sleep(120); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    private fun shot(v: View, name: String, h: Int = 2340) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, h)
        val bm = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.text.isNotBlank()) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }
    private fun rv(v: View): RecyclerView? { if (v is RecyclerView) return v; if (v is ViewGroup) for (i in 0 until v.childCount) rv(v.getChildAt(i))?.let { return it }; return null }

    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()
        val root = Storage.root

        // ---------- 5) Comparar ----------
        val A = File(root, "Fotos viaje").apply { mkdirs() }; val B = File(root, "Respaldo viaje").apply { mkdirs() }
        File(A, "playa.jpg").writeText("aaaa"); File(A, "dia2/cena.jpg").apply { parentFile!!.mkdirs(); writeText("cena") }
        File(A, "notas.txt").writeText("version nueva!"); File(A, "lista.txt").writeText("igual")
        File(B, "notas.txt").writeText("version vieja"); File(B, "notas.txt").setLastModified(System.currentTimeMillis() - 86_400_000)
        File(B, "lista.txt").writeText("igual"); File(B, "lista.txt").setLastModified(File(A, "lista.txt").lastModified())
        File(B, "solo_b.jpg").writeText("bbb")
        val rows = Compare.run(A, B, Job())
        val g = rows.groupBy { it.kind }.mapValues { e -> e.value.map { it.rel } }
        println("comparar: $g")
        assertEquals(setOf("playa.jpg", "dia2/cena.jpg"), g[Compare.Kind.ONLY_A]!!.toSet()); assertEquals(listOf("solo_b.jpg"), g[Compare.Kind.ONLY_B]); assertEquals(listOf("notas.txt"), g[Compare.Kind.DIFF]); assertEquals(listOf("lista.txt"), g[Compare.Kind.SAME])
        val cs = CompareScreen(act, A, B); act.push(cs, false); idle(); Thread.sleep(500); idle()
        shot(cs.view, "140_comparar")
        val btn = texts(cs.view).firstOrNull { it.startsWith("Copiar 2 a B") }
        println("botón: $btn")
        fun find(v: View, t: String): View? { if (v is TextView && v.text.toString().startsWith(t)) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), t)?.let { return it }; return null }
        find(cs.view, "Copiar 2 a B")!!.performClick(); idle(); Thread.sleep(600); idle()
        println("después de copiar: B tiene dia2/cena.jpg=${File(B, "dia2/cena.jpg").exists()} playa.jpg=${File(B, "playa.jpg").exists()}")
        assertTrue(File(B, "dia2/cena.jpg").exists() && File(B, "playa.jpg").exists())
        act.pop(); idle()

        // ---------- 9) Buscar dentro ----------
        PDFBoxResourceLoader.init(ctx); ContentIndex.init(ctx)
        val docs = File(root, "Documents").apply { mkdirs() }
        val pdf = File(docs, "recibo.pdf")
        PDDocument().use { d -> val p = PDPage(); d.addPage(p); PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(PDType1Font.HELVETICA, 12f); c.newLineAtOffset(72f, 700f); c.showText("Factura de enero: cables y tornillos para la oficina"); c.endText() }; d.save(pdf) }
        File("/tmp/arc/doc.docx").takeIf { it.exists() }?.copyTo(File(docs, "contrato.docx"), true)
        File(docs, "apuntes.md").writeText("Lista de compras\nComprar TORNILLOS y cinta")
        val t0 = System.currentTimeMillis(); val t1 = ContentIndex.text(pdf); val first = System.currentTimeMillis() - t0
        val t2s = System.currentTimeMillis(); ContentIndex.text(pdf); val second = System.currentTimeMillis() - t2s
        println("pdf: '${t1?.trim()}'  primera vez ${first}ms, segunda ${second}ms")
        println("palabras en otro orden: " + ContentIndex.match(t1!!, ContentIndex.normText("enero factura").split(" ")))
        assertNotNull(ContentIndex.match(t1, listOf("enero", "factura")))
        Prefs.sp.edit().putBoolean("searchInside", true).apply()
        val sc = FilesScreen(act, Mode.Search); act.push(sc, false); idle()
        FilesScreen::class.java.getDeclaredMethod("search", String::class.java).apply { isAccessible = true }.invoke(sc, "tornillos")
        repeat(5) { Thread.sleep(400); idle() }
        val r = rv(sc.view)!!; r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.EXACTLY)); r.layout(0, 0, 1080, 1800)
        val found = (r.adapter as FileAdapter).items.map { it.name + " → " + it.extra }
        println("buscar 'tornillos': $found")
        assertTrue(found.any { it.startsWith("recibo.pdf") }); assertTrue(found.any { it.startsWith("apuntes.md") })
        shot(sc.view, "141_buscar_dentro")
        act.pop(); idle()

        // ---------- 4) Vista rápida ----------
        val pics = File(root, "Pictures").apply { mkdirs() }
        File(pics, "atardecer.png").outputStream().use { Bitmap.createBitmap(800, 500, Bitmap.Config.ARGB_8888).apply { Canvas(this).apply { drawColor(0xFFFF8A3D.toInt()); drawCircle(400f, 330f, 120f, android.graphics.Paint().apply { color = 0xFFFFE066.toInt() }) } }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val fs = FilesScreen(act, Mode.Folder(pics)); act.push(fs, false); idle()
        val r2 = rv(fs.view)!!; r2.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.EXACTLY)); r2.layout(0, 0, 1080, 1800); idle()
        val ad = r2.adapter as FileAdapter
        val i = ad.items.indexOfFirst { it.name == "atardecer.png" }
        val vh = r2.findViewHolderForAdapterPosition(i)!!
        fun thumbBox(v: View): View? { if (v is ViewGroup) { for (k in 0 until v.childCount) { val c = v.getChildAt(k); if (c.hasOnClickListeners() && c !== vh.itemView) return c; thumbBox(c)?.let { return it } } }; return null }
        thumbBox(vh.itemView)!!.performClick(); idle(); Thread.sleep(500); idle()
        val dlg = ShadowDialog.getLatestDialog()
        println("vista rápida: " + texts(dlg.window!!.decorView).take(8) + "  sigue sin selección: ${!ad.selecting}")
        assertTrue(texts(dlg.window!!.decorView).contains("atardecer.png")); assertFalse(ad.selecting)
        shot(dlg.window!!.decorView, "142_vista_rapida")
        dlg.dismiss(); act.pop(); idle()

        // ---------- 8) Arrastrar entre paneles ----------
        val dual = DualScreen(act, pics, docs); act.push(dual, false); idle()
        val panes = ReflectionHelpers.getField<FilesScreen>(dual, "p1") to ReflectionHelpers.getField<FilesScreen>(dual, "p2")
        val p1 = panes.first; val p2 = panes.second
        val ad1 = ReflectionHelpers.getField<FileAdapter>(p1, "adapter")
        ad1.selecting = true; ad1.selected.add(File(pics, "atardecer.png").absolutePath)
        val ev = ReflectionHelpers.callStaticMethod<DragEvent>(DragEvent::class.java, "obtain",
            ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, DragEvent.ACTION_DROP), ReflectionHelpers.ClassParameter.from(Float::class.javaPrimitiveType, 10f), ReflectionHelpers.ClassParameter.from(Float::class.javaPrimitiveType, 10f),
            ReflectionHelpers.ClassParameter.from(Any::class.java, p1), ReflectionHelpers.ClassParameter.from(android.content.ClipDescription::class.java, null), ReflectionHelpers.ClassParameter.from(android.content.ClipData::class.java, null),
            ReflectionHelpers.ClassParameter.from(Class.forName("com.android.internal.view.IDragAndDropPermissions"), null), ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        val li = ReflectionHelpers.getField<Any>(p2.view, "mListenerInfo")
        val dl = ReflectionHelpers.getField<View.OnDragListener>(li, "mOnDragListener")
        dl.onDrag(p2.view, ev); idle()
        val dd = ShadowDialog.getLatestDialog()
        val opts = texts(dd.window!!.decorView)
        println("al soltar en el otro panel: $opts")
        fun findIn(v: View, t: String): View? { if (v is TextView && v.text.toString() == t) return v.parent as View; if (v is ViewGroup) for (k in 0 until v.childCount) findIn(v.getChildAt(k), t)?.let { return it }; return null }
        findIn(dd.window!!.decorView, "Copiar aquí")!!.performClick(); idle(); Thread.sleep(600); idle()
        println("copiado a Documents: ${File(docs, "atardecer.png").exists()}")
        assertTrue(File(docs, "atardecer.png").exists())
    }
}
