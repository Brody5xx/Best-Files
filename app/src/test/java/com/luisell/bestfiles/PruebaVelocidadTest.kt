package com.luisell.bestfiles

import android.os.Looper
import androidx.recyclerview.widget.RecyclerView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w411dp-h891dp-xxhdpi")
class PruebaVelocidadTest {
    private fun rv(v: android.view.View): RecyclerView? { if (v is RecyclerView) return v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) rv(v.getChildAt(i))?.let { return it }; return null }
    private fun waitList(s: FilesScreen, n: Int): Long {
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 60000) { shadowOf(Looper.getMainLooper()).idle(); val a = rv(s.view)?.adapter; if (a != null && a.itemCount >= n) break; Thread.sleep(20) }
        return System.currentTimeMillis() - t0
    }
    @Test fun velocidad() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply(); L.update()
        val big = File(Storage.root, "Muchas").apply { mkdirs() }
        for (i in 0 until 3000) File(big, "foto_%04d.jpg".format(i)).writeBytes(ByteArray(10))
        val deep = File(Storage.root, "Arbol")
        for (i in 0 until 50) { val d = File(deep, "c$i/sub").apply { mkdirs() }; for (j in 0 until 40) File(d, "doc_${i}_$j.txt").writeText("hola $i $j") }
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        var t = System.currentTimeMillis(); val s = FilesScreen(act, Mode.Folder(big)); act.push(s, false)
        println("abrir carpeta con 3000 archivos: ${waitList(s, 3000)} ms (crear pantalla ${System.currentTimeMillis() - t} ms)")
        t = System.currentTimeMillis()
        val fs = FilesScreen::class.java.getDeclaredMethod("refresh").apply { isAccessible = true }
        fs.invoke(s); println("volver a cargar: ${waitList(s, 3000)} ms")
        act.pop()
        val q = FilesScreen(act, Mode.Search); act.push(q, false)
        (FilesScreen::class.java.getDeclaredField("searchField").apply { isAccessible = true }.get(q) as android.widget.EditText).setText("doc_7")
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }
        println("buscar 'doc_7' entre 5000 archivos: ${waitList(q, 40)} ms, encontrados ${rv(q.view)?.adapter?.itemCount}")
        act.pop()
        t = System.currentTimeMillis()
        val cl = CleanerScreen(act); act.push(cl, false)
        repeat(100) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) }
        println("limpiador abierto sin trabarse: ${System.currentTimeMillis() - t} ms")
    }
}
