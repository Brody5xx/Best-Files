package com.luisell.bestfiles

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PruebaFallosTest {
    @Test fun fallos() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); L.update()
        Soundbar.link(Soundbar.Bar("127.0.0.9", "Barra", 1, 1516))   // nadie contesta ahí
        Scenes.add(Scenes.Scene("Noticias", false, 0, true, "HDMI_IN1", 12, "", "", ""))
        val t0 = System.currentTimeMillis()
        SceneService.runScene(ctx, "Noticias") { println("  paso: $it") }
        val nm = shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java))
        val n = nm.allNotifications.firstOrNull()
        println("aviso (${(System.currentTimeMillis() - t0) / 1000} s): ${n?.extras?.getString("android.title")} | ${n?.extras?.getCharSequence("android.bigText")}")
        assertTrue(n != null && n.extras.getString("android.title")!!.contains("Noticias"))
        SceneService.runScene(ctx, "Escena borrada") {}
        println("escena borrada: " + nm.allNotifications.map { it.extras.getCharSequence("android.text") })
    }
}
