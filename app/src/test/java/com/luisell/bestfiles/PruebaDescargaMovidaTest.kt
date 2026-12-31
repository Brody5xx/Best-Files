package com.luisell.bestfiles

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PruebaDescargaMovidaTest {
    @Test fun movida() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); Prefs.sp.edit().putInt("lang", 1).putString("fdl_jobs", "[]").apply(); L.update()
        Sorter.downloads.mkdirs(); FastDl.load()
        val f = File(Sorter.downloads, "app-de-prueba.apk").apply { writeBytes(ByteArray(5000)) }
        val j = FastDl.Job("m1", "http://x/app.apk").apply { st = FastDl.St.DONE; path = f.absolutePath; size = 5000; name = f.name }
        synchronized(FastDl) { FastDl.jobs.add(j) }
        // 1) el ordenador de descargas la mueve
        val rule = Sorter.rules.first { Kind.APK in it.kinds }
        val moved = Sorter.sort(ctx, listOf(f to rule))
        println("el ordenador la movió a: ${moved.firstOrNull()?.second?.absolutePath?.substringAfter("0/")}")
        println("la descarga ahora apunta a: ${j.path.substringAfter("0/")}  existe=${File(j.path).exists()}")
        assertTrue(File(j.path).exists())
        // 2) la mueven a mano a otra carpeta dentro de Descargas: se busca por nombre y tamaño
        val otra = File(Sorter.downloads, "Mis cosas").apply { mkdirs() }
        val g = File(otra, f.name); File(j.path).renameTo(g)
        val found = FastDl.locate(j)
        println("movida a mano, la encontró en: ${found?.absolutePath?.substringAfter("0/")}")
        assertEquals(g.absolutePath, found?.absolutePath)
    }
}
