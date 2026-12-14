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
class CapturasV11Test {
    private fun idle(ms: Long = 1500) { val l = java.util.concurrent.CountDownLatch(1); Ops.io.execute { l.countDown() }; l.await(); Thread.sleep(300); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms)) }
    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply(); L.update()
        val t = TextOut.plain(File("/tmp/arc/contrato.pdf")); println("PDF [$t]"); check(t!!.contains("900 dolares"))
        val d = TextOut.plain(File("/tmp/arc/doc.docx")); check(d!!.contains("viernes")); println("BUSCAR DENTRO OK")
        Vault.setPin("2468"); AppLock.on = true; AppLock.need = true
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle()
        val v = act.window.decorView
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f) x.alpha = 1f; x.scaleX = 1f; x.scaleY = 1f; if (x is android.view.ViewGroup) for (i in 0 until x.childCount) clr(x.getChildAt(i)) }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); v.draw(Canvas(bm))
        File("/tmp/capturas").mkdirs(); File("/tmp/capturas/70_bloqueo.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        AppLock.on = false
    }
}
