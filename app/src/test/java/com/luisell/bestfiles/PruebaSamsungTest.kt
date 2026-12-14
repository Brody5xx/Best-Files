package com.luisell.bestfiles

import android.os.Looper
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PruebaSamsungTest {
    @Test fun samsung() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx)
        val t = Samsung.info("127.0.0.1")!!
        println("TV: ${t.name} mac=${t.mac}")
        Samsung.link(t)
        Samsung.key("KEY_VOLUP"); Samsung.key("KEY_SOURCE")
        repeat(40) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() }
        Samsung.openApp("111299001912")
        Samsung.text("hola")
        repeat(20) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() }
        println("estado=${Samsung.state} token=${Prefs.sp.getString("sam_token", null)} apps=${Samsung.apps.map { it.name }}")
        val log = File("/tmp/sam/log.txt").readText()
        println(log)
        assertTrue(Samsung.state == 3 && log.contains("KEY_VOLUP") && log.contains("KEY_SOURCE") && log.contains("ed.apps.launch") && Samsung.apps.size == 2)
        Samsung.disconnect()
        // la segunda vez entra con el permiso guardado
        Samsung.connect(); repeat(20) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() }
        println(File("/tmp/sam/log.txt").readLines().filter { it.startsWith("URL") })
    }
}
