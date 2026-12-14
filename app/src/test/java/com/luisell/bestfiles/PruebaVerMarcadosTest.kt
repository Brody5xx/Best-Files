package com.luisell.bestfiles

import android.graphics.Bitmap
import android.os.Looper
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w411dp-h891dp-xxhdpi")
class PruebaVerMarcadosTest {
    private fun idle() { repeat(4) { Thread.sleep(250); shadowOf(Looper.getMainLooper()).idle() } }
    @Test fun ver() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply(); L.update()
        val dir = File(Storage.root, "Fotos").apply { mkdirs() }
        for (n in listOf("a.jpg", "b.jpg", "c.jpg")) File(dir, n).outputStream().use { Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) }
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        val fs = FilesScreen(act, Mode.Folder(dir)); act.push(fs, false); idle()
        fun rv(v: android.view.View): RecyclerView? { if (v is RecyclerView) return v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) rv(v.getChildAt(i))?.let { return it }; return null }
        val r = rv(fs.view)!!
        r.measure(1080, 2000); r.layout(0, 0, 1080, 2000); idle()
        val ad = r.adapter as FileAdapter
        r.getChildAt(0).performLongClick(); idle()              // marcar a.jpg
        println("marcados: ${ad.selected.map { File(it).name }}")
        val vh = r.findViewHolderForAdapterPosition(1) as FileAdapter.VH
        vh.thumbBox.performClick(); idle()                         // tocar la foto de b.jpg
        val i1 = shadowOf(act).nextStartedActivity
        println("tocar la foto de b -> abre: ${i1?.component?.shortClassName} ${i1?.getStringExtra("path")?.substringAfterLast('/')} | marcados: ${ad.selected.map { File(it).name }}")
        r.getChildAt(2).performLongClick(); idle()                 // mantener c.jpg
        val i2 = shadowOf(act).nextStartedActivity
        println("mantener c -> abre: ${i2?.component?.shortClassName} ${i2?.getStringExtra("path")?.substringAfterLast('/')} | marcados: ${ad.selected.map { File(it).name }}")
        r.getChildAt(1).performClick(); idle()                     // tocar el nombre de b
        println("tocar el nombre de b -> marcados: ${ad.selected.map { File(it).name }}")
        assertTrue(i1?.getStringExtra("path")?.endsWith("b.jpg") == true && i2?.getStringExtra("path")?.endsWith("c.jpg") == true && ad.selected.size == 2)
    }
}
