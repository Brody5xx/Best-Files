package com.luisell.bestfiles

import android.os.Looper
import android.widget.FrameLayout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PruebaVozTest {
    @Test fun voz() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); L.update()
        val cmds = Collections.synchronizedList(ArrayList<String>())
        Adb.dadb = object : dadb.Dadb {
            override fun open(destination: String): dadb.AdbStream = throw java.io.IOException()
            override fun shell(command: String): dadb.AdbShellResponse {
                cmds.add(command)
                val out = if (command.contains("query-activities") && command.contains("LEANBACK")) "com.google.android.youtube.tv/com.google.android.apps.youtube.tv.activity.ShellActivity\ncom.netflix.ninja/com.netflix.ninja.MainActivity\ncom.mlb.atbat/com.mlb.atbat.MainActivity" else ""
                return dadb.AdbShellResponse(out, "", 0)
            }
            override fun supportsFeature(feature: String) = true
            override fun close() {}
        }
        Adb.device = Adb.Device("TV", "10.0.0.9")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val root = FrameLayout(a)
        for (frase in listOf("sube el volumen 4", "pausa", "abre Netflix", "pon YouTube", "busca recetas de pollo en YouTube", "escribe Hola mundo", "inicio")) {
            cmds.clear()
            Voice.handle(a, listOf(frase), { root })
            Thread.sleep(1200); shadowOf(Looper.getMainLooper()).idle()
            val l = java.util.concurrent.CountDownLatch(1); Adb.ex.execute { l.countDown() }; l.await()
            println("\"$frase\" -> " + cmds.filter { !it.contains("query-activities") && !it.contains("pm list") })
        }
    }
}
