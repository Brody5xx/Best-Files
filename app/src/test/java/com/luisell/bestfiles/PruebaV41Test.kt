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
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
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
class PruebaV41Test {
    private fun idle() { repeat(6) { Thread.sleep(120); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    private fun shot(v: View, name: String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.text.isNotBlank() && v.isShown) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }
    private fun rvs(v: View, out: MutableList<RecyclerView> = ArrayList()): List<RecyclerView> { if (v is RecyclerView) out += v; if (v is ViewGroup) for (i in 0 until v.childCount) rvs(v.getChildAt(i), out); return out }
    private fun lay(r: RecyclerView) { r.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.EXACTLY)); r.layout(0, 0, 1000, 1500) }
    private fun pdf(f: File, n: Int, word: String) { PDDocument().use { d -> repeat(n) { i -> val p = PDPage(); d.addPage(p); PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(PDType1Font.HELVETICA, 20f); c.newLineAtOffset(72f, 700f); c.showText("$word ${i + 1}"); c.endText() } }; d.save(f) } }

    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()
        val root = Storage.root
        val pics = File(root, "Pictures").apply { mkdirs() }
        val thumbs = File(pics, "Vacaciones").apply { mkdirs() }
        for (i in 1..5) File(thumbs, "foto$i.jpg").writeBytes(ByteArray(250_000))
        File(thumbs, "dentro/mas").apply { mkdirs() }; File(thumbs, "dentro/mas/video.mp4").writeBytes(ByteArray(1_000_000))
        File(thumbs, "dentro/nota.txt").writeText("hola desde adentro")

        // ---------- Peso de cada carpeta ----------
        val fs = FilesScreen(act, Mode.Folder(pics)); act.push(fs, false); idle(); Thread.sleep(600); idle()
        val r = rvs(fs.view).first(); lay(r); idle(); Thread.sleep(300); idle(); lay(r)
        val row = (0 until r.childCount).map { texts(r.getChildAt(it)).joinToString(" | ") }.first { it.startsWith("Vacaciones") }
        println("en la lista: $row")
        assertTrue(row.contains("2,1 MB"))

        // ---------- Vista rápida: entrar a la carpeta y a un archivo ----------
        val ad = r.adapter as FileAdapter
        val i = ad.items.indexOfFirst { it.name == "Vacaciones" }
        val q = QuickLook(act, ad.items.toList(), i, {}) {}
        idle(); Thread.sleep(500); idle()
        val dlg = ShadowDialog.getLatestDialog(); val dv = dlg.window!!.decorView
        println("panel de la carpeta: " + texts(dv).take(5))
        val inner = rvs(dv).first(); lay(inner); idle()
        val names = (0 until inner.childCount).map { texts(inner.getChildAt(it)).joinToString(" · ") }
        println("adentro: $names")
        assertTrue(names.any { it.startsWith("dentro") && it.contains("1 MB") || it.startsWith("dentro") && it.contains("KB") })
        shot(dv, "160_vista_carpeta")
        // tocar "dentro" (carpeta) y luego "nota.txt"
        (0 until inner.childCount).map { inner.getChildAt(it) }.first { texts(it).firstOrNull() == "dentro" }.performClick(); idle(); Thread.sleep(400); idle()
        println("entré a: " + texts(dv).take(3))
        val inner2 = rvs(dv).first(); lay(inner2); idle()
        (0 until inner2.childCount).map { inner2.getChildAt(it) }.first { texts(it).firstOrNull() == "nota.txt" }.performClick(); idle(); Thread.sleep(500); idle()
        val now = texts(dv)
        println("viendo: " + now.take(6))
        assertTrue(now.contains("nota.txt") && now.any { it.contains("hola desde adentro") })
        assertTrue(now.contains("Más"))
        shot(dv, "161_vista_dentro")
        ReflectionHelpers.callInstanceMethod<Unit>(q, "up"); idle(); Thread.sleep(300); idle()
        println("atrás: " + texts(dv).take(2))
        assertTrue(texts(dv).contains("dentro"))
        dlg.dismiss(); act.pop(); idle()

        // ---------- 7) Unir y dividir PDF ----------
        PDFBoxResourceLoader.init(ctx)
        val docs = File(root, "Documents").apply { mkdirs() }
        val a1 = File(docs, "capitulo1.pdf").apply { pdf(this, 3, "Uno") }; val a2 = File(docs, "capitulo2.pdf").apply { pdf(this, 2, "Dos") }
        val merged = File(docs, "libro.pdf"); PdfTools.merge(ctx, listOf(a1, a2), merged, Job())
        val mt = PDDocument.load(merged).use { d -> d.numberOfPages to PDFTextStripper().getText(d).replace("\n", " ").trim() }
        println("unido: ${mt.first} páginas → ${mt.second}")
        assertEquals(5, mt.first)
        val re = File(docs, "reordenado.pdf"); PdfTools.write(ctx, merged, listOf(4 to 0, 0 to 90, 2 to 0), re)
        val rt = PDDocument.load(re).use { d -> Triple(d.numberOfPages, PDFTextStripper().getText(d).replace("\n", " ").trim(), d.getPage(1).rotation) }
        println("páginas sacadas y ordenadas: ${rt.first} → ${rt.second}, la 2ª girada ${rt.third}°")
        assertEquals(3, rt.first); assertTrue(rt.second.startsWith("Dos 2")); assertEquals(90, rt.third)
        val ps = PdfPagesScreen(act, merged); act.push(ps, false); idle()
        ReflectionHelpers.callInstanceMethod<Unit>(ps, "split", ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, 2)); idle(); Thread.sleep(800); idle()
        val parts = File(docs, "libro (dividido)").list()?.sorted()
        println("dividido de 2 en 2: $parts")
        assertEquals(listOf("libro - parte 01.pdf", "libro - parte 02.pdf", "libro - parte 03.pdf"), parts)
        act.pop(); idle()

        // ---------- 12) Modo invitado ----------
        Vault.setPin("1234")
        Prefs.sp.edit().putStringSet("guest_dirs", setOf(thumbs.absolutePath)).apply(); GuestMode.on = true
        println("modo invitado: se ve Vacaciones=${FolderLock.visible(thumbs)} se ve foto1=${FolderLock.visible(File(thumbs, "foto1.jpg"))} se ve Documents=${FolderLock.visible(docs)} bóveda bloqueada=${GuestMode.block(act)}")
        assertFalse(FolderLock.visible(thumbs)); assertTrue(FolderLock.visible(docs))
        val fs2 = FilesScreen(act, Mode.Folder(pics)); act.push(fs2, false); idle(); Thread.sleep(500); idle()
        val r2 = rvs(fs2.view).first(); lay(r2); idle()
        println("Pictures en modo invitado: " + (r2.adapter as FileAdapter).items.map { it.name })
        assertTrue((r2.adapter as FileAdapter).items.none { it.name == "Vacaciones" })
        act.pop(); idle()
        val home = act.stack.first()
        val h = HomeScreen(act); act.stack.clear(); act.push(h, false); idle()
        shot(h.view, "162_modo_invitado")
        GuestMode.on = false
    }
}
