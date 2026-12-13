package com.luisell.bestfiles

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class CapturasTvTest {
    @Test fun llaves() {
        if (System.getenv("CAPTURAS") == null) return
        val d = File(System.getProperty("java.io.tmpdir"), "k").apply { deleteRecursively(); mkdirs() }
        dadb.AdbKeyPair.generate(File(d, "adbkey"), File(d, "adbkey.pub"))
        val kp = dadb.AdbKeyPair.read(File(d, "adbkey"), File(d, "adbkey.pub"))
        println("LLAVES OK " + File(d, "adbkey.pub").readText().take(30))
        // sin TV: debe fallar con error claro y rápido
        val t = System.currentTimeMillis()
        try { dadb.Dadb.create("127.0.0.1", 5599, kp, 2000, 0).shell("echo ok"); println("??") } catch (e: Exception) { println("SIN TV -> " + e.javaClass.simpleName + " en " + (System.currentTimeMillis() - t) + " ms") }
        println("ESCAPE " + Adb.q("a'b c"))
    }
}
