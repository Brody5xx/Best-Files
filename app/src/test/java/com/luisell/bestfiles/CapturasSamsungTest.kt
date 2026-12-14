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
class CapturasSamsungTest {
    private fun idle(ms: Long = 2500) { repeat(4) { Thread.sleep(300); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms / 4)) } }
    private fun shot(v: View, name: String) {
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE && x.tag == null && x.width > 80) x.alpha = 1f; x.translationY = 0f; x.scaleX = 1f; x.scaleY = 1f; if (x is android.view.ViewGroup) for (i in 0 until x.childCount) clr(x.getChildAt(i)) }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas").mkdirs(); File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle(); shot(act.window.decorView, "96_inicio")
        Samsung.link(Samsung.info("127.0.0.1")!!)
        act.push(SamsungScreen(act), false); idle()
        shot(act.window.decorView, "97_samsung")
        Adb.device = Adb.Device("TV de la sala", "10.0.0.5")
        act.push(RemoteCtlScreen(act), false); idle()
        shot(act.window.decorView, "98_control")
        Soundbar.link(Soundbar.probe("127.0.0.2")!!)
        Scenes.add(Scenes.Scene("Ver película", true, 2, true, "D_IN", 15, "com.netflix.ninja", "", "Netflix"))
        act.push(RemoteCtlScreen(act), false); idle()
        shot(act.window.decorView, "99_control2")
        act.push(SoundbarScreen(act), false); idle()
        shot(act.window.decorView, "100_barra")
        Scenes.edit(act, Scenes.all().first()) {}; idle()
        val dlgs = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        shot(dlgs.window!!.decorView, "101_escena")
        Samsung.disconnect()
    }
}
