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
class CapturasV8Test {
    private fun idle(ms: Long = 1500) { val l = java.util.concurrent.CountDownLatch(1); Ops.io.execute { l.countDown() }; l.await(); Thread.sleep(300); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms)) }
    private fun shot(v: View, name: String) {
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE) x.alpha = 1f; x.translationX = 0f; if (x is android.view.ViewGroup) { x.layoutAnimation = null; for (i in 0 until x.childCount) clr(x.getChildAt(i)) } }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas").mkdirs(); File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply(); L.update()
        val r = Storage.root.apply { mkdirs() }
        File("/tmp/arc/doc.docx").copyTo(File(r, "doc.docx"), true); File("/tmp/arc/hoja.xlsx").copyTo(File(r, "hoja.xlsx"), true); File("/tmp/arc/ver.zip").copyTo(File(r, "ver.zip"), true)
        val d = TextOut.read(ctx, File(r, "doc.docx")) {}; println("DOCX [" + d.replace("\n", " | ") + "]"); check(d.contains("120 dólares"))
        val x = TextOut.read(ctx, File(r, "hoja.xlsx")) {}; println("XLSX [" + x.replace("\n", " | ") + "]"); check(x.contains("Cable"))
        println("TEXTO OK")
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle()
        val z = ZipScreen(act, File(r, "ver.zip")); act.push(z, false); idle()
        shot(act.window.decorView, "60_zip")
        z.view.let { fun find(v: View): androidx.recyclerview.widget.RecyclerView? { if (v is androidx.recyclerview.widget.RecyclerView) return v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }; return null }; val rv = find(it)!!; rv.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY)); rv.layout(0, 0, 1080, 2000); rv.getChildAt(0).performClick() }
        idle(); shot(act.window.decorView, "61_zip_dentro")
        act.pop(); act.pop(); idle()
        act.push(AiScreen(act, File(r, "doc.docx")), false); idle(2000)
        shot(act.window.decorView, "62_ia")
        act.pop(); idle()
        act.push(MusicScreen(act), false); idle()
        shot(act.window.decorView, "63_musica")
    }
}
