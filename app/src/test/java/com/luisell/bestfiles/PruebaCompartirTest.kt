package com.luisell.bestfiles

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaCompartirTest {
    private fun idle() { repeat(10) { Thread.sleep(150); shadowOf(Looper.getMainLooper()).idle() } }
    @Test fun compartir() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        // carpeta + archivo
        val d = File(Storage.root, "Viaje").apply { mkdirs() }; File(d, "a.jpg").writeText("1"); File(d, "b.jpg").writeText("2")
        val f = File(Storage.root, "nota.txt").apply { writeText("hola") }
        Open.share(act, listOf(d, f)); idle()
        val ch = shadowOf(act).nextStartedActivity
        val i = ch.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        val n = i.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM)?.map { it.lastPathSegment }
        println("compartir carpeta + archivo: ${i.action} tipo=${i.type} -> $n")
        assertTrue(n != null && n.any { it!!.endsWith("Viaje.zip") } && n.any { it!!.endsWith("nota.txt") })
        // app en varias partes -> .apks
        val dir = File(ctx.cacheDir, "fakeapp").apply { mkdirs() }
        val base = File(dir, "base.apk").apply { writeText("BASE") }; val s1 = File(dir, "split_config.arm64_v8a.apk").apply { writeText("ARM") }; val s2 = File(dir, "split_config.es.apk").apply { writeText("ES") }
        val ai = android.content.pm.ApplicationInfo().apply { packageName = "com.ejemplo.app"; sourceDir = base.absolutePath; splitSourceDirs = arrayOf(s1.absolutePath, s2.absolutePath) }
        val app = AppsScreen.App(ai, "Ejemplo", "1.0", 9, false)
        val scr = AppsScreen(act)
        val pack = AppsScreen::class.java.getDeclaredMethod("pack", AppsScreen.App::class.java, File::class.java, Job::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        val out = pack.invoke(scr, app, File(Storage.root, "Download").apply { mkdirs() }, Job(), true) as File
        val entries = ZipFile(out).use { z -> z.entries().toList().map { it.name } }
        println("app en partes -> ${out.name}: $entries")
        assertTrue(out.name.endsWith(".apks") && entries == listOf("base.apk", "split_config.arm64_v8a.apk", "split_config.es.apk"))
        // instalar el .apks en el teléfono
        shadowOf(ctx.packageManager).setCanRequestPackageInstalls(true)
        PhoneInstall.install(act, out); idle()
        val sessions = ctx.packageManager.packageInstaller.allSessions
        println("instalación: ${sessions.size} sesión(es) creadas")
        assertTrue(sessions.isNotEmpty())
        // barra de abajo con Compartir
        val fs = FilesScreen(act, Mode.Folder(Storage.root)); act.push(fs, false); idle()
        fun rv(v: View): RecyclerView? { if (v is RecyclerView) return v; if (v is android.view.ViewGroup) for (k in 0 until v.childCount) rv(v.getChildAt(k))?.let { return it }; return null }
        val r = rv(fs.view)!!; r.measure(1080, 2000); r.layout(0, 0, 1080, 2000); idle()
        r.getChildAt(0).performLongClick(); idle()
        val v = act.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas/112_barra.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
