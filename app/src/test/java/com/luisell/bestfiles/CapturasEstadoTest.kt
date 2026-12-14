package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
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
class CapturasEstadoTest {
    private fun idle(ms: Long = 3000) { repeat(6) { Thread.sleep(500); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms / 6)) } }
    @Test fun estado() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        Adb.dadb = object : dadb.Dadb {
            override fun open(destination: String): dadb.AdbStream = throw java.io.IOException()
            override fun shell(command: String): dadb.AdbShellResponse = dadb.AdbShellResponse(
                if (command.contains("dumpsys power")) "  mWakefulness=Awake\n  mCurrentFocus=Window{8f1 u0 com.google.android.youtube.tv/com.google.android.apps.youtube.tv.activity.ShellActivity}" else "", "", 0)
            override fun supportsFeature(feature: String) = true
            override fun close() {}
        }
        Adb.device = Adb.Device("TV de la sala", "10.0.0.5")
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        Samsung.link(Samsung.info("127.0.0.1")!!)
        Soundbar.link(Soundbar.probe("127.0.0.2")!!)
        Samsung.connect(); idle()
        act.push(RemoteCtlScreen(act), false); idle(6000)
        val v = act.window.decorView
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE && x.width > 80) x.alpha = 1f; x.translationY = 0f; if (x is android.view.ViewGroup) for (i in 0 until x.childCount) clr(x.getChildAt(i)) }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas/102_estado.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Samsung.disconnect()
    }
}
