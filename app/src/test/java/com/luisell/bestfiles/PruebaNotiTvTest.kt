package com.luisell.bestfiles

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PruebaNotiTvTest {
    @Test fun botones() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); Prefs.sp.edit().putInt("lang", 1).apply(); L.update()
        File("/tmp/sam/bar.txt").writeText("")
        Soundbar.link(Soundbar.probe("127.0.0.2")!!)
        println("el volumen va a: ${Vol.name()}")
        val svc = Robolectric.buildService(TvService::class.java).create().get()
        svc.onStartCommand(Intent(ctx, TvService::class.java).setAction("key").putExtra("k", 24), 0, 1)
        svc.onStartCommand(Intent(ctx, TvService::class.java).setAction("key").putExtra("k", 25), 0, 2)
        Thread.sleep(2500)
        val log = File("/tmp/sam/bar.txt").readText()
        println("la barra recibió: " + log.lines().filter { it.contains("VOL") }.map { it.substringAfter("VOL").take(6) })
        assertTrue(log.contains("VOL_UP") && log.contains("VOL_DOWN"))
    }
}
