package com.luisell.bestfiles

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PruebaDescargaRapidaTest {
    private fun sha(f: File) = MessageDigest.getInstance("SHA-1").digest(f.readBytes()).joinToString("") { "%02x".format(it) }.take(12)
    private fun job(url: String, conns: Int): FastDl.Job {
        FastDl.conns = conns
        val j = FastDl.Job("t" + System.nanoTime(), url); synchronized(FastDl) { FastDl.jobs.add(j) }; return j
    }

    @Test fun descargas() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); Prefs.sp.edit().putInt("lang", 1).apply(); L.update()
        Sorter.downloads.mkdirs()
        val want = sha(File("/tmp/fdl/big.bin"))

        // 1) una sola conexión (como Chrome)
        var j = job("http://127.0.0.1:8765/archivo", 1)
        var t = System.currentTimeMillis(); FastDl.run(ctx, j); val t1 = (System.currentTimeMillis() - t) / 1000.0
        println("1 conexión: ${t1}s  estado=${j.st}  nombre=${j.name}  igual=${sha(File(j.path)) == want}")
        assertEquals(FastDl.St.DONE, j.st); assertEquals(want, sha(File(j.path)))

        // 2) 16 conexiones
        j = job("http://127.0.0.1:8765/archivo", 16)
        t = System.currentTimeMillis(); FastDl.run(ctx, j); val t16 = (System.currentTimeMillis() - t) / 1000.0
        println("16 conexiones: ${t16}s  estado=${j.st}  archivo=${File(j.path).name}  igual=${sha(File(j.path)) == want}  (${"%.1f".format(t1 / t16)} veces más rápido)")
        assertEquals(want, sha(File(j.path)))
        assertTrue(t16 * 4 < t1)

        // 3) se cae el internet a la mitad y vuelve: sigue donde iba
        j = job("http://127.0.0.1:8765/archivo", 8)
        val down = File("/tmp/fdl/down")
        val th = Thread { FastDl.run(ctx, j) }.apply { start() }
        Thread.sleep(1500)
        val before = j.doneBytes(); down.writeText("x")
        println("se cayó en ${(before * 100 / 30_000_000)}%")
        Thread.sleep(4000); val during = j.doneBytes()
        down.delete()
        th.join(60_000)
        println("después de volver: estado=${j.st}  igual=${j.st == FastDl.St.DONE && sha(File(j.path)) == want}  (no empezó de cero: ${during >= before})")
        assertEquals(FastDl.St.DONE, j.st); assertEquals(want, sha(File(j.path)))

        // 4) pausar y seguir
        j = job("http://127.0.0.1:8765/archivo", 16)
        val th2 = Thread { FastDl.run(ctx, j) }.apply { start() }
        Thread.sleep(1200); FastDl.pause(j); th2.join(10_000)
        val paused = j.doneBytes()
        println("pausa en ${paused * 100 / 30_000_000}%  estado=${j.st}  pedazos guardados=${j.chunks.size}")
        FastDl.load()
        FastDl.run(ctx, j)
        println("al seguir: estado=${j.st}  igual=${sha(File(j.path)) == want}")
        assertEquals(want, sha(File(j.path)))

        // 5) servidor que no acepta pedazos
        j = job("http://127.0.0.1:8765/sinpedazos", 16)
        FastDl.run(ctx, j)
        println("sin pedazos: estado=${j.st}  conexiones=1  igual=${j.st == FastDl.St.DONE && sha(File(j.path)) == want}")
        assertEquals(want, sha(File(j.path)))

        // 6) una página en vez de un archivo
        j = job("http://127.0.0.1:8765/pagina", 16)
        FastDl.run(ctx, j)
        println("página: estado=${j.st}  mensaje=${j.err}")
        assertEquals(FastDl.St.ERROR, j.st)
    }
}
