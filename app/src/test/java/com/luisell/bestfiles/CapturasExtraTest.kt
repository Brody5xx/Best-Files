package com.luisell.bestfiles

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class CapturasExtraTest {
    @Test fun limpiezaYTv() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx)
        val r = Storage.root; r.mkdirs()
        File(r, "A").mkdirs(); File(r, "B/C").mkdirs(); File(r, "Vacia/Sub/Sub2").mkdirs(); File(r, "Llena/VaciaDentro").mkdirs()
        val data = ByteArray(5_000_000) { (it % 211).toByte() }
        File(r, "A/foto.jpg").writeBytes(data); File(r, "B/C/foto copia.jpg").writeBytes(data)
        File(r, "Llena/otra.jpg").writeBytes(ByteArray(5_000_000) { (it % 199).toByte() })
        val d = Finder.load(ctx, Find.DUPES) { false }
        println("DUPES " + d.map { it.name + "#" + it.extra })
        check(d.size == 2 && d.all { it.extra == 1 })
        val e = Finder.load(ctx, Find.EMPTY) { false }
        println("EMPTY " + e.map { it.path.removePrefix(r.absolutePath) })
        check(e.map { it.name }.toSet() == setOf("Vacia", "VaciaDentro"))
        Cast.testIp = "127.0.0.1"
        Cast.play(ctx, Cast.Tv("TV prueba", "http://127.0.0.1:8777/ctl"), File(r, "A/foto.jpg"))
        Thread.sleep(1500)
        Cast.stop()
        println("TV OK")
    }
}
