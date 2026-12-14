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
@Config(sdk = [29], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CapturasV13Test {
    private fun idle(ms: Long = 1500) { val l = java.util.concurrent.CountDownLatch(1); Ops.io.execute { l.countDown() }; l.await(); Thread.sleep(300); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms)) }
    private fun shot(v: View, name: String) {
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE && x.tag == null) x.alpha = 1f; x.translationY = 0f; x.translationX = 0f; if (x is android.view.ViewGroup) { x.layoutAnimation = null; for (i in 0 until x.childCount) clr(x.getChildAt(i)) } }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas").mkdirs(); File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putBoolean("tvTouch", true).apply(); L.update()
        val r = Storage.root.apply { mkdirs() }
        listOf("Facturas", "Fotos viaje", "Trabajo").forEach { File(r, it).mkdirs() }
        Tags.set(File(r, "Facturas").absolutePath, 0, "Pagar antes del 5")
        Tags.set(File(r, "Trabajo").absolutePath, 4, "")
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle()
        act.push(FilesScreen(act, Mode.Folder(r)), false); idle()
        shot(act.window.decorView, "80_etiquetas")
        act.push(RemoteCtlScreen(act), false); idle()
        shot(act.window.decorView, "81_panel")
    }
}
