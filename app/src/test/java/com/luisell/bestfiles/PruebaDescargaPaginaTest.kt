package com.luisell.bestfiles

import android.os.Looper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es")
class PruebaDescargaPaginaTest {
    @Test fun pagina() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).putString("fdl_jobs", "[]").apply(); L.update()
        Sorter.downloads.mkdirs()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        FastDl.load()
        val sc = FastDlScreen(act); act.push(sc, false)
        // un enlace que es la página: se marca como página y se abre sola
        val j = FastDl.Job("p1", "http://127.0.0.1:8765/pagina"); synchronized(FastDl) { FastDl.jobs.add(0, j) }
        FastDl.run(ctx, j)
        repeat(6) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }
        println("página: estado=${j.st} page=${j.page}  pantalla arriba=${act.stack.last().javaClass.simpleName}")
        assertTrue(j.page); assertEquals("FastDlBrowser", act.stack.last().javaClass.simpleName)
        // un archivo que pide la sesión (cookie) de la página: sin cookie falla, con la cookie que da la página baja
        val sin = FastDl.Job("p2", "http://127.0.0.1:8765/privado"); FastDl.run(ctx, sin)
        println("sin la sesión: ${sin.st}  ${sin.err.take(60)}")
        val con = FastDl.add(ctx, "http://127.0.0.1:8765/privado", cookie = "sesion=abc", referer = "http://127.0.0.1:8765/pagina")
        con.st = FastDl.St.WAIT; FastDl.conns = 16; FastDl.run(ctx, con)
        println("con la sesión de la página: ${con.st}  ${File(con.path).name}  ${File(con.path).length()} bytes")
        assertEquals(FastDl.St.DONE, con.st)
    }
}
