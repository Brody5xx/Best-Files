package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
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
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaMasTest {
    private fun idle() { repeat(8) { Thread.sleep(150); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) } }
    private fun find(v: View, t: String): View? { if (v is TextView && v.text.toString() == t) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), t)?.let { return it }; return null }
    private fun findEt(v: View): EditText? { if (v is EditText) return v; if (v is ViewGroup) for (i in 0 until v.childCount) findEt(v.getChildAt(i))?.let { return it }; return null }
    private fun rv(v: View): RecyclerView? { if (v is RecyclerView) return v; if (v is ViewGroup) for (i in 0 until v.childCount) rv(v.getChildAt(i))?.let { return it }; return null }
    private fun clickUp(v: View) { var x: View? = v; while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; x?.performClick() }
    private fun shot(v: View, w: Int, name: String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.AT_MOST)); v.layout(0, 0, w, v.measuredHeight)
        val bm = Bitmap.createBitmap(w, v.measuredHeight, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun mas() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val dl = File(Storage.root, "Download").apply { mkdirs() }; File(Storage.root, "Documents").mkdirs()
        for (n in listOf("Xuper_4.34.4.apk", "Xuper_6.2.2.apk", "BestFiles (26).apk", "foto.jpg", "nota.txt", "zeta.pdf")) File(dl, n).writeText("x")
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        val fs = FilesScreen(act, Mode.Folder(dl)); act.push(fs, false); idle()
        val r = rv(fs.view)!!; r.measure(1080, 2000); r.layout(0, 0, 1080, 2000)
        val ad = r.adapter as FileAdapter
        findEt(fs.view)!!.setText("xup"); idle()
        println("buscar 'xup' en Download: ${ad.items.map { it.name }} (de ${ad.all.size})")
        assertTrue(ad.items.size == 2 && ad.all.size == 6)
        findEt(fs.view)!!.setText(""); idle()
        r.measure(1080, 2000); r.layout(0, 0, 1080, 2000); idle()
        // marcar zeta.pdf y fijarla arriba (Prioridad)
        val zi = ad.items.indexOfFirst { it.name == "zeta.pdf" }
        r.findViewHolderForAdapterPosition(zi)!!.itemView.performLongClick(); idle()
        clickUp(find(fs.view, "Más")!!); idle()
        val sheet = ShadowDialog.getLatestDialog()
        shot(sheet.window!!.decorView, 1000, "113_mas")
        clickUp(find(sheet.window!!.decorView, "Prioridad (arriba)")!!); idle()
        println("orden con prioridad: ${ad.items.map { it.name }}")
        assertTrue(ad.items.first().name == "zeta.pdf")
        // Copiar a... Documents
        val xi = ad.items.indexOfFirst { it.name == "Xuper_6.2.2.apk" }
        r.measure(1080, 2000); r.layout(0, 0, 1080, 2000); idle()
        r.findViewHolderForAdapterPosition(xi)!!.itemView.performLongClick(); idle()
        clickUp(find(fs.view, "Más")!!); idle()
        val sh2 = ShadowDialog.getLatestDialog()
        println("opciones con un APK: " + listOf("Abrir", "Abrir con...", "Abrir como", "Instalar", "Compartir", "Compartir por Wi-Fi", "Agregar al escritorio", "Copiar a...", "Mover a...", "Agregar marcador", "Prioridad (arriba)", "Comprimir", "Cifrar", "Propiedades", "Búsqueda web").map { it + (if (find(sh2.window!!.decorView, it) != null) " ✓" else " ✗") })
        clickUp(find(sh2.window!!.decorView, "Copiar a...")!!); idle()
        val picker = ShadowDialog.getLatestDialog()
        shot(picker.window!!.decorView, 1000, "114_elegir")
        clickUp(find(picker.window!!.decorView, "Documents")!!); idle()
        clickUp(find(picker.window!!.decorView, "Elegir aquí")!!); idle(); idle(); idle()
        println("copiado a Documents: ${File(Storage.root, "Documents/Xuper_6.2.2.apk").exists()}")
        assertTrue(File(Storage.root, "Documents/Xuper_6.2.2.apk").exists())
        // acceso directo
        val sm = ctx.getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(sm).setIsRequestPinShortcutSupported(true)
        HomeShortcut.add(act, File(dl, "nota.txt")); idle()
        println("acceso directo: ${sm.pinnedShortcuts.map { it.shortLabel }}")
    }
}
