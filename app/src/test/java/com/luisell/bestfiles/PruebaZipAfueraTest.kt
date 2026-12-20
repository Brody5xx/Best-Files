package com.luisell.bestfiles

import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es")
class PruebaZipAfueraTest {
    private fun idle() { repeat(10) { Thread.sleep(150); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) } }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.text.isNotBlank()) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }
    private fun click(v: View, t: String): Boolean { if (v is TextView && v.text == t) { var x: View? = v; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; x?.performClick(); return true }; if (v is ViewGroup) for (k in 0 until v.childCount) if (click(v.getChildAt(k), t)) return true; return false }
    private fun zip(f: File) { f.parentFile!!.mkdirs(); ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(ZipEntry("hola.txt")); z.write("hola".toByteArray()); z.closeEntry() } }

    @Test fun zipDesdeOtraApp() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()

        // 1) desde Drive: una copia en la carpeta temporal de la app
        val copia = File(ctx.cacheDir, "abiertos/Proyecto.zip"); zip(copia)
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(act, "onNewIntent", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Intent::class.java, Intent(ctx, MainActivity::class.java).putExtra("openPath", copia.absolutePath).putExtra("reveal", false))); idle()
        val d1 = ShadowDialog.getLatestDialog()!!.window!!.decorView
        println("desde Drive: ${texts(d1)}")
        assertTrue(texts(d1).contains("Extraer en Descargas"))
        click(d1, "Extraer en Descargas"); idle(); Thread.sleep(800); idle()
        val out = File(Sorter.downloads, "Proyecto/hola.txt")
        println("extraído en: ${out.absolutePath.substringAfter("0/")}  existe: ${out.exists()}  pantalla: ${act.stack.last().javaClass.simpleName}")
        assertTrue(out.exists())

        // 2) desde Mis archivos: el archivo real en su carpeta
        val real = File(Storage.root, "Documents/Fotos.zip"); zip(real)
        org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(act, "onNewIntent", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Intent::class.java, Intent(ctx, MainActivity::class.java).putExtra("openPath", real.absolutePath).putExtra("reveal", true))); idle()
        val d2 = ShadowDialog.getLatestDialog()!!.window!!.decorView
        println("desde Mis archivos: ${texts(d2)}  carpeta abierta: ${(act.stack.last() as FilesScreen).let { org.robolectric.util.ReflectionHelpers.getField<Any>(it, "mode") }.let { (it as? Mode.Folder)?.start?.name }}")
        assertTrue(texts(d2).containsAll(listOf("Ver contenido", "Extraer aquí", "Abrir con otra app")))
        click(d2, "Ver contenido"); idle()
        println("ver contenido -> ${act.stack.last().javaClass.simpleName}")
        assertEquals("ZipScreen", act.stack.last().javaClass.simpleName)
    }
}
