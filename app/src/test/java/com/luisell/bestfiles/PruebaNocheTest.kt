package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaNocheTest {
    private fun idle() { repeat(8) { Thread.sleep(250); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)) } }
    @Test fun noche() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).putInt("theme", 1).putInt("night", 1).apply(); L.update()
        Adb.dadb = object : dadb.Dadb {
            override fun open(destination: String): dadb.AdbStream = throw java.io.IOException()
            override fun shell(command: String): dadb.AdbShellResponse = dadb.AdbShellResponse(if (command.contains("dumpsys power")) "mWakefulness=Awake\nmCurrentFocus=Window{1 u0 com.google.android.youtube.tv/x.Y}" else "", "", 0)
            override fun supportsFeature(feature: String) = true
            override fun close() {}
        }
        Adb.device = Adb.Device("TV de la sala", "10.0.0.5")
        Samsung.link(Samsung.info("127.0.0.1")!!); Soundbar.link(Soundbar.probe("127.0.0.2")!!)
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        println("antes: oscuro=${Pal.dark} brillo=${act.window.attributes.screenBrightness}")
        act.push(RemoteCtlScreen(act), false); idle()
        println("en el control: oscuro=${Pal.dark} brillo=${act.window.attributes.screenBrightness}")
        val v = act.window.decorView
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE && x.width > 80) x.alpha = 1f; x.translationY = 0f; if (x is android.view.ViewGroup) for (i in 0 until x.childCount) clr(x.getChildAt(i)) }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas/109_noche.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        act.push(SamsungScreen(act), false); idle()
        act.pop(); println("volví al control: oscuro=${Pal.dark}")
        act.onBackPressed(); idle()
        println("salí del control: oscuro=${Pal.dark} brillo=${act.window.attributes.screenBrightness}")
        assertTrue(!Pal.dark && act.window.attributes.screenBrightness < 0)
        Samsung.disconnect()
    }
}
