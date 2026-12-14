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
class PruebaTemporalesTest {
    private fun idle(n: Int = 6) { repeat(n) { Thread.sleep(200); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)) } }
    private fun shot(v: View, w: Int, h: Int, name: String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST)); v.layout(0, 0, w, v.measuredHeight)
        val bm = Bitmap.createBitmap(w, v.measuredHeight + 60, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(0xFF2A2F3A.toInt()); v.draw(c)
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun find(v: View, text: String): View? { if (v is TextView && v.text.toString() == text) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), text)?.let { return it }; return null }

    @Test fun temporales() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        for ((p, v) in listOf("/storage/emulated/0/DCIM/Screenshots/Screenshot_20261214_151700.jpg" to false, "/storage/emulated/0/Pictures/Screenshots/Screenshot_x.png" to false,
                "/storage/emulated/0/DCIM/Screen recordings/Screen_Recording_20261214_141610.mp4" to true, "/storage/emulated/0/Movies/ScreenRecorder/rec.mp4" to true,
                "/storage/emulated/0/DCIM/Camera/IMG_20261214_151700.jpg" to false, "/storage/emulated/0/DCIM/Camera/VID_20261214_151700.mp4" to true,
                "/storage/emulated/0/Pictures/WhatsApp/IMG-1.jpg" to false, "/storage/emulated/0/Download/foto.jpg" to false))
            println("  ${p.substringAfter("/0/")} -> ${TempMedia.classify(p, v)?.title ?: "(no pregunta)"}")
        // una captura de prueba
        val dir = File(Storage.root, "DCIM/Screenshots").apply { mkdirs() }
        val f = File(dir, "Screenshot_20261214_151700.jpg")
        val bm = Bitmap.createBitmap(540, 1170, Bitmap.Config.ARGB_8888); Canvas(bm).apply { drawColor(0xFFF4F6FA.toInt()); drawRect(40f, 200f, 500f, 420f, android.graphics.Paint().apply { color = 0xFF3D7BFF.toInt() }) }
        f.outputStream().use { bm.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        // el servicio y su panel
        TempMedia.enabled = true
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val svc = Robolectric.buildService(MediaWatchService::class.java).create().get()
        val show = MediaWatchService::class.java.getDeclaredMethod("showPanel", File::class.java, TempMedia.Type::class.java).apply { isAccessible = true }
        show.invoke(svc, f, TempMedia.Type.SHOT)
        val panel = MediaWatchService::class.java.getDeclaredField("panel").apply { isAccessible = true }.get(svc) as View
        fun stop(x: View) { x.animate().cancel(); if (x is ViewGroup) for (i in 0 until x.childCount) stop(x.getChildAt(i)) }; stop(panel)
        (panel as ViewGroup).getChildAt(0).apply { translationY = 0f; alpha = 1f }
        shot(panel, 1080, 1200, "106_panel")
        find(panel, "10 min")!!.performClick()
        val it = TempMedia.all().first()
        println("elegido: ${it.path.substringAfter("files/")} (antes en ${it.orig.substringAfter("files/")}) se borra en ${TempMedia.left(it.until)}")
        assertTrue(it.path.contains("/Pictures/Temporales/") && !f.exists())
        // guardar para siempre: vuelve a su carpeta
        TempMedia.keepForever(ctx, it.path)
        println("guardar -> volvió: ${f.exists()}")
        assertTrue(f.exists())
        TempMedia.keepFor(ctx, f.absolutePath, 10, TempMedia.Type.SHOT)
        val it2 = TempMedia.all().first()
        assertTrue(it2.until - System.currentTimeMillis() in 590_000..600_000)
        // como si pasaran los 10 minutos
        Prefs.sp.edit().putString("tmp_list", "[{\"p\":\"${it2.path}\",\"u\":${System.currentTimeMillis() - 1000},\"t\":\"shot\"}]").apply()
        TempMedia.expire(ctx)
        println("después de vencerse: existe=${File(it2.path).exists() || f.exists()}  en la papelera=${Trash.load().map { it.name }}  pendientes=${TempMedia.all().size}")
        assertTrue(!f.exists() && Trash.load().any { it.name == f.name })
        // la pantalla de temporales con uno pendiente
        val f2 = File(dir, "Screenshot_20261214_152000.jpg"); f.parentFile!!.mkdirs(); f2.outputStream().use { bm.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        TempMedia.keepFor(ctx, f2.absolutePath, 60, TempMedia.Type.SHOT)
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        act.push(TempScreen(act), false); idle(10)
        val v = act.window.decorView
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE && x.width > 80) x.alpha = 1f; x.translationY = 0f; if (x is ViewGroup) for (i in 0 until x.childCount) clr(x.getChildAt(i)) }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val b2 = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c2 = Canvas(b2); c2.drawColor(Pal.bg); v.draw(c2)
        File("/tmp/capturas/107_temporales.png").outputStream().use { b2.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
