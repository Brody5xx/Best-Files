package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
class PruebaCambiarControlTest {
    private fun idle() { repeat(8) { Thread.sleep(200); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)) } }
    private fun find(v: View, t: String): View? { if (v is TextView && v.text.toString() == t) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), t)?.let { return it }; return null }
    private fun shot(v: View, name: String) {
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE && x.width > 80) x.alpha = 1f; x.translationY = 0f; if (x is ViewGroup) for (i in 0 until x.childCount) clr(x.getChildAt(i)) }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun cambiar() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).putInt("night", 2).apply(); L.update()
        Adb.dadb = object : dadb.Dadb {
            override fun open(destination: String): dadb.AdbStream = throw java.io.IOException()
            override fun shell(command: String): dadb.AdbShellResponse = dadb.AdbShellResponse(if (command.contains("dumpsys power")) "mWakefulness=Awake\nmCurrentFocus=Window{1 u0 com.google.android.youtube.tv/x.Y}" else "", "", 0)
            override fun supportsFeature(feature: String) = true
            override fun close() {}
        }
        Adb.device = Adb.Device("TV de la sala", "10.0.0.5")
        Samsung.link(Samsung.info("127.0.0.1")!!); Soundbar.link(Soundbar.probe("127.0.0.2")!!)
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        act.push(TvScreen(act), false); act.push(RemoteCtlScreen(act), false); idle()
        shot(act.window.decorView, "110_control_android")
        val n0 = act.stack.size
        find(act.stack.last().view, "Samsung 7 Series (55)")!!.let { (it.parent as View).performClick() }; idle()
        println("tocar Samsung -> arriba: ${act.stack.last().javaClass.simpleName} (pantallas: ${act.stack.size})")
        shot(act.window.decorView, "111_control_samsung")
        find(act.stack.last().view, "TV de la sala")!!.let { (it.parent as View).performClick() }; idle()
        println("tocar TV de la sala -> arriba: ${act.stack.last().javaClass.simpleName} (pantallas: ${act.stack.size})")
        find(act.stack.last().view, "Barra de sonido")!!.let { (it.parent as View).performClick() }; idle()
        println("tocar Barra -> arriba: ${act.stack.last().javaClass.simpleName} (pantallas: ${act.stack.size})")
        assertTrue(act.stack.last() is SoundbarScreen && act.stack.size == n0)
        
        Samsung.disconnect()
    }
}
