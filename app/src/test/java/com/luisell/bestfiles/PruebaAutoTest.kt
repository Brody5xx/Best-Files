package com.luisell.bestfiles

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PruebaAutoTest {
    private fun sha(f: File) = MessageDigest.getInstance("SHA-1").digest(f.readBytes()).joinToString("") { "%02x".format(it) }.take(12)
    @Test fun auto() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); Prefs.sp.edit().putInt("lang", 1).putString("fdl_jobs", "[]").apply(); L.update()
        Sorter.downloads.mkdirs(); FastDl.load()
        val want = sha(File("/tmp/fdl/big.bin"))
        fun go(c: Int): Pair<Double, FastDl.Job> {
            FastDl.conns = c
            val j = FastDl.Job("a" + System.nanoTime(), "http://127.0.0.1:8765/archivo"); synchronized(FastDl) { FastDl.jobs.add(j) }
            val levels = ArrayList<Int>()
            val w = Thread { while (j.st != FastDl.St.DONE && j.st != FastDl.St.ERROR) { if (levels.lastOrNull() != j.conns) levels += j.conns; Thread.sleep(200) } }.apply { start() }
            val t = System.currentTimeMillis(); FastDl.run(ctx, j); w.join()
            val s = (System.currentTimeMillis() - t) / 1000.0
            println("  conexiones=${if (c == 0) "Auto" else c}: ${s}s  subió así: $levels  igual=${sha(File(j.path)) == want}")
            assertEquals(want, sha(File(j.path)))
            return s to j
        }
        println("Servidor que limita cada conexión a 500 KB/s (60 MB):")
        val (t4, _) = go(4)
        val (ta, ja) = go(0)
        assertTrue(ja.conns >= 16); assertTrue(ta < t4 / 2)
        println("Servidor con límite total de 3 MB/s (más conexiones no ayudan):")
        File("/tmp/fdl/cap").writeText("3000000")
        val (_, jb) = go(0)
        println("  Auto se quedó en ${jb.conns} conexiones")
        assertTrue(jb.conns <= 16)
        File("/tmp/fdl/cap").delete()
    }
}
