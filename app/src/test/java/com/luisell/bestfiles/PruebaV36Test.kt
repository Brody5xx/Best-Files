package com.luisell.bestfiles

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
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
class PruebaV36Test {
    private fun idle() { repeat(6) { Thread.sleep(120); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    private fun shot(v: View, name: String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }
        File("/tmp/capturas").mkdirs(); File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }

    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()
        val docs = File(Storage.root, "Documents").apply { mkdirs() }

        // ---------- 11) Llenar y firmar PDF ----------
        PDFBoxResourceLoader.init(ctx)
        val pdf = File(docs, "Solicitud.pdf")
        PDDocument().use { d ->
            val p1 = PDPage(PDRectangle.LETTER); d.addPage(p1)
            val p2 = PDPage(PDRectangle.LETTER).apply { rotation = 90 }; d.addPage(p2)
            PDPageContentStream(d, p1).use { cs -> cs.beginText(); cs.setFont(PDType1Font.HELVETICA_BOLD, 20f); cs.newLineAtOffset(72f, 700f); cs.showText("Solicitud de prueba"); cs.endText() }
            val form = PDAcroForm(d); d.documentCatalog.acroForm = form
            form.defaultResources = com.tom_roush.pdfbox.pdmodel.PDResources().apply { put(com.tom_roush.pdfbox.cos.COSName.getPDFName("Helv"), PDType1Font.HELVETICA) }
            form.defaultAppearance = "/Helv 12 Tf 0 g"
            val tf = PDTextField(form); tf.partialName = "Nombre_completo"
            val w = PDAnnotationWidget(); w.rectangle = PDRectangle(72f, 600f, 300f, 20f); w.page = p1; tf.widgets = listOf(w); p1.annotations.add(w)
            form.fields.add(tf)
            d.save(pdf)
        }
        val sign = Bitmap.createBitmap(300, 100, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawLine(10f, 50f, 290f, 60f, android.graphics.Paint().apply { color = Color.BLUE; strokeWidth = 6f }) }
        val out = File(docs, "Solicitud (firmado).pdf")
        PdfSignScreen.write(pdf, out, listOf(
            PdfSignScreen.Item(PdfSignScreen.Item.TEXT, 0, 0.1f, 0.3f, "Luisell Peña"),
            PdfSignScreen.Item(PdfSignScreen.Item.TEXT, 1, 0.1f, 0.2f, "Página girada"),
            PdfSignScreen.Item(PdfSignScreen.Item.CHECK, 0, 0.5f, 0.5f, w = 0.03f),
            PdfSignScreen.Item(PdfSignScreen.Item.SIGN, 0, 0.5f, 0.7f, w = 0.3f)), mapOf("Nombre_completo" to "Juan Pérez"), sign)
        PDDocument.load(out).use { d ->
            val txt = PDFTextStripper().getText(d)
            val v = (d.documentCatalog.acroForm.getField("Nombre_completo") as PDTextField).value
            val imgs = d.getPage(0).resources.xObjectNames.count()
            println("PDF firmado: texto=${txt.replace("\n", " | ").take(120)}  campo=$v  imágenes=$imgs  páginas=${d.numberOfPages}")
            assertTrue(txt.contains("Luisell Peña")); assertTrue(txt.contains("Página girada")); assertEquals("Juan Pérez", v); assertEquals(1, imgs)
        }
        val ps = PdfSignScreen(act, pdf); act.push(ps, false); idle(); Thread.sleep(1500); idle()
        println("pantalla firmar: " + texts(ps.view).filter { it.isNotBlank() }.take(12))
        shot(ps.view, "120_firmar_pdf")
        act.pop(); idle()

        // ---------- 7) Convertir ----------
        val pics = File(Storage.root, "Pictures").apply { mkdirs() }
        val png = File(pics, "dibujo.png").apply { outputStream().use { Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val jpg = Convert.image(png, Convert.Img.JPG); val webp = Convert.image(png, Convert.Img.WEBP)
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }; android.graphics.BitmapFactory.decodeFile(jpg.absolutePath, o)
        println("convertir: ${jpg.name} ${jpg.length()} bytes ${o.outWidth}x${o.outHeight} (${o.outMimeType}), ${webp.name} ${webp.length()} bytes")
        assertEquals(400, o.outWidth); assertEquals("image/jpeg", o.outMimeType)

        // ---------- 8) Editor ----------
        val kt = File(docs, "ejemplo.kt").apply { writeText((1..60).joinToString("\n") { i -> if (i % 7 == 0) "// comentario $i" else "val nombre$i = \"hola\" + $i  // fin" }) }
        val va = Robolectric.buildActivity(ViewerActivity::class.java, Intent(ctx, ViewerActivity::class.java).putExtra("path", kt.absolutePath)).setup().visible().get(); idle()
        fun find(v: View): CodeEdit? { if (v is CodeEdit) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }; return null }
        val ce = find(va.window.decorView)!!
        val spans = ce.text.getSpans(0, ce.text.length, CodeEdit.SynSpan::class.java).size
        val n = ce.find("hola")
        shot(va.window.decorView, "121_editor")
        ViewerActivity::class.java.getDeclaredMethod("startEdit").apply { isAccessible = true }.invoke(va); idle()
        val r = ce.replaceAll("adiós"); val after = ce.text.toString()
        ce.undo(); val undone = ce.text.toString(); ce.redo()
        println("editor: colores=$spans  encontrados=$n  reemplazados=$r  deshacer vuelve a 'hola': ${undone.contains("hola")}  rehacer: ${ce.text.toString() == after}  líneas=${ce.lineCount()}")
        assertTrue(spans > 50); assertEquals(52, n); assertEquals(52, Regex("hola").findAll(undone).count()); assertEquals(after, ce.text.toString())
        idle(); Thread.sleep(400); idle()
        println("colores después de editar: " + ce.text.getSpans(0, ce.text.length, CodeEdit.SynSpan::class.java).size)
        shot(va.window.decorView, "122_editor_editando")

        // ---------- 6) Video ----------
        val mp4 = File(File(Storage.root, "Movies").apply { mkdirs() }, "paseo.mp4").apply { writeBytes(ByteArray(2000)) }
        File(mp4.parentFile, "paseo.srt").writeText("1\n00:00:01,000 --> 00:00:03,000\nHola\n")
        Prefs.sp.edit().putLong("vpos_" + mp4.absolutePath.hashCode(), 65_000).apply()
        val vv = Robolectric.buildActivity(ViewerActivity::class.java, Intent(ctx, ViewerActivity::class.java).putExtra("path", mp4.absolutePath)).setup().visible().get(); idle()
        println("video: " + texts(vv.window.decorView).filter { it.isNotBlank() }.take(10))
        shot(vv.window.decorView, "123_video")
        vv.finish()

        // ---------- 12) Carpeta protegida ----------
        Vault.setPin("1234")
        val secreta = File(Storage.root, "Privado").apply { mkdirs() }; File(secreta, "foto.jpg").writeBytes(ByteArray(10))
        FolderLock.lock(listOf(secreta))
        println("carpeta protegida: necesita PIN=${FolderLock.needs(File(secreta, "foto.jpg"))}  se ve la carpeta=${FolderLock.visible(secreta)}  se ve lo de adentro=${FolderLock.visible(File(secreta, "foto.jpg"))}  .nomedia=${File(secreta, ".nomedia").exists()}")
        assertTrue(FolderLock.needs(secreta)); assertFalse(FolderLock.visible(File(secreta, "foto.jpg"))); assertTrue(File(secreta, ".nomedia").exists())
        val fsc = FilesScreen(act, Mode.Folder(secreta)); act.push(fsc, false); idle()
        val dlg = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        println("al entrar pide: " + (dlg?.window?.decorView?.let { texts(it).filter { t -> t.contains("protegida") || t == "Abrir" } } ?: "nada"))
        FolderLock.unlockForever(listOf(secreta))
        assertFalse(FolderLock.needs(secreta)); assertFalse(File(secreta, ".nomedia").exists())

        // ---------- 9) Memoria llena ----------
        println("poco espacio: 2GB de 128GB=${StorageAlert.low(2L shl 30, 128L shl 30)}  20GB de 128GB=${StorageAlert.low(20L shl 30, 128L shl 30)}")
        assertTrue(StorageAlert.low(2L shl 30, 128L shl 30)); assertFalse(StorageAlert.low(20L shl 30, 128L shl 30))

        // ---------- 1) Botones del panel ----------
        val tile = Robolectric.buildService(RemoteTile::class.java).create().get()
        tile.onStartListening(); tile.onClick()
        val started = shadowOf(ctx).nextStartedActivity
        println("botón Control TV abre: ${started?.component?.shortClassName} tvremote=${started?.getBooleanExtra("tvremote", false)}")
        assertTrue(started?.getBooleanExtra("tvremote", false) == true)

        // ---------- 3) Comprimidos ----------
        val z = File(docs, "fotos.zip"); java.util.zip.ZipOutputStream(z.outputStream()).use { zo -> zo.putNextEntry(java.util.zip.ZipEntry("a.txt")); zo.write("hola".toByteArray()); zo.closeEntry() }
        val ex = Extract.run(z, docs, Job())
        println("zip normal: ${ex.name} -> ${ex.list()?.toList()}")
        assertEquals("hola", File(ex, "a.txt").readText())
    }
}
