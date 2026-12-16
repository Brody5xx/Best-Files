package com.luisell.bestfiles

import android.os.Looper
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
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
class PruebaExtraerTest {
    private fun idle() { repeat(12) { Thread.sleep(200); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) } }
    private fun find(v: View, t: String): View? { if (v is TextView && v.text.toString() == t) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), t)?.let { return it }; return null }
    private fun rv(v: View): RecyclerView? { if (v is RecyclerView) return v; if (v is ViewGroup) for (i in 0 until v.childCount) rv(v.getChildAt(i))?.let { return it }; return null }
    private fun clickUp(v: View) { var x: View? = v; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; x?.performClick() }
    @Test fun extraer() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply(); L.update()
        val dl = File(Storage.root, "Download").apply { mkdirs() }
        File("/home/claude/best-files/app/build/outputs/apk/release/app-release.apk").copyTo(File(dl, "Bloons-Blitz.apk"), true)
        File("/tmp/arc/doc.docx").copyTo(File(dl, "Contrato.docx"), true)
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        val fs = FilesScreen(act, Mode.Folder(dl)); act.push(fs, false); idle()
        val r = rv(fs.view)!!; r.measure(1080, 2000); r.layout(0, 0, 1080, 2000); idle()
        val ad = r.adapter as FileAdapter
        // un APK
        r.findViewHolderForAdapterPosition(ad.items.indexOfFirst { it.name == "Bloons-Blitz.apk" })!!.itemView.performLongClick(); idle()
        clickUp(find(fs.view, "Más")!!); idle()
        val sh = ShadowDialog.getLatestDialog().window!!.decorView
        println("con un APK: Extraer aquí=${find(sh, "Extraer aquí") != null}, Extraer a=${find(sh, "Extraer a...") != null}")
        clickUp(find(sh, "Extraer aquí")!!); idle(); idle()
        val out = File(dl, "Bloons-Blitz")
        println("extraído: ${out.isDirectory} -> ${out.list()?.sorted()?.take(8)}")
        assertTrue(File(out, "AndroidManifest.xml").exists() && File(out, "classes.dex").exists())
        out.deleteRecursively(); fs.javaClass.getDeclaredMethod("refresh").apply { isAccessible = true }.invoke(fs); idle()
        // los dos a la vez
        r.measure(1080, 2000); r.layout(0, 0, 1080, 2000); idle()
        r.findViewHolderForAdapterPosition(ad.items.indexOfFirst { it.name == "Bloons-Blitz.apk" })!!.itemView.performLongClick(); idle()
        r.findViewHolderForAdapterPosition(ad.items.indexOfFirst { it.name == "Contrato.docx" })!!.itemView.performClick(); idle()
        clickUp(find(fs.view, "Más")!!); idle()
        clickUp(find(ShadowDialog.getLatestDialog().window!!.decorView, "Extraer aquí")!!); idle(); idle()
        println("los dos: APK=${File(dl, "Bloons-Blitz/classes.dex").exists()}  Word=${File(dl, "Contrato/word/document.xml").exists()}")
        assertTrue(File(dl, "Bloons-Blitz/classes.dex").exists() && File(dl, "Contrato/word/document.xml").exists())
    }
}
