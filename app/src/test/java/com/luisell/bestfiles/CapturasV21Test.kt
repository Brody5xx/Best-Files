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
class CapturasV21Test {
    private fun idle(ms: Long = 2500) { repeat(5) { Thread.sleep(400); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms / 5)) } }
    private fun shot(v: View, name: String) {
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE && x.width > 80) x.alpha = 1f; x.translationY = 0f; x.scaleX = 1f; x.scaleY = 1f; if (x is android.view.ViewGroup) for (i in 0 until x.childCount) clr(x.getChildAt(i)) }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        Scenes.add(Scenes.Scene("Noticias", true, 2, true, "", 12, "", "", ""))
        Timers.save(act, Timers.Plan(1, 7, 0, 31, "Noticias", true))
        Timers.save(act, Timers.Plan(2, 23, 30, 127, Timers.OFF, false))
        Timers.startSleep(act, 45)
        act.push(TimersScreen(act), false); idle(); shot(act.window.decorView, "103_timers")
        act.pop(); idle()
        // papelera con una foto
        val img = File(Storage.root, "Playa.jpg")
        val bm = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888); val c = Canvas(bm)
        c.drawColor(0xFF3D7BFF.toInt()); c.drawCircle(900f, 250f, 140f, android.graphics.Paint().apply { color = 0xFFFFD54F.toInt() }); c.drawRect(0f, 560f, 1200f, 800f, android.graphics.Paint().apply { color = 0xFFF4D7A1.toInt() })
        img.outputStream().use { bm.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        Trash.put(listOf(img), Job())
        val fs = FilesScreen(act, Mode.TrashBin); act.push(fs, false); idle()
        val m = FilesScreen::class.java.getDeclaredMethod("trashPreview", FItem::class.java).apply { isAccessible = true }
        val e = Trash.load().first()
        m.invoke(fs, FItem(e.file, e.name, false, e.size, e.time, extra = e)); idle()
        shot(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "104_papelera")
        org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss()
        act.pop(); idle()
        act.push(CleanerScreen(act), false); idle(8000); shot(act.window.decorView, "105_limpiador")
    }
}
