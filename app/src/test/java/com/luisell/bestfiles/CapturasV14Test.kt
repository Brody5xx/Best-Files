package com.luisell.bestfiles

import android.content.Intent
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
class CapturasV14Test {
    private fun idle(ms: Long = 1500) { repeat(3) { val l = java.util.concurrent.CountDownLatch(1); Ops.io.execute { l.countDown() }; l.await(); Thread.sleep(400); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms)) } }
    private fun shot(v: View, name: String) {
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE && x.tag == null) x.alpha = 1f; x.translationY = 0f; x.translationX = 0f; if (x is android.view.ViewGroup) { x.layoutAnimation = null; for (i in 0 until x.childCount) clr(x.getChildAt(i)) } }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas").mkdirs(); File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun docs() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply(); L.update()
        val r = Storage.root.apply { mkdirs() }
        for (n in listOf("doc.docx", "hoja.xlsx", "libro.epub")) {
            val f = File(r, n); File("/tmp/arc/$n").copyTo(f, true)
            val act = Robolectric.buildActivity(ViewerActivity::class.java, Intent(ctx, ViewerActivity::class.java).putExtra("path", f.absolutePath)).setup().visible().get()
            idle()
            shot(act.window.decorView, "90_" + n.substringBefore('.'))
        }
    }
    @Test fun todasLasPantallas() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply(); L.update()
        val r = Storage.root.apply { mkdirs() }
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle()
        Prefs.sp.edit().putString("sam_host", "127.0.0.9").putString("bar_host", "127.0.0.9").apply()
        val screens = listOf<() -> Screen>(
            { FilesScreen(act, Mode.Folder(r)) }, { FilesScreen(act, Mode.TrashBin) }, { SettingsScreen(act) }, { GuideScreen(act) },
            { TvScreen(act) }, { RemoteCtlScreen(act) }, { NetScreen(act) }, { RemoteScreen(act) }, { ShareScreen(act, null) },
            { GalleryScreen(act) }, { MusicScreen(act) }, { AppsScreen(act) }, { CleanerScreen(act) }, { TabsScreen(act, r) },
            { AnalyzerScreen(act, r) }, { AiScreen(act, File("/tmp/arc/doc.docx")) }, { FilesScreen(act, Mode.Items("Tags", Tags.items())) },
            { TimersScreen(act) }, { HistoryScreen(act) }, { SorterScreen(act) }, { PhotoSearchScreen(act, "perro") }, { TempScreen(act) }, { BigVideosScreen(act) }, { FilesScreen(act, Mode.Finder(Find.SIMILAR)) }, { FilesScreen(act, Mode.Finder(Find.DUPES)) },
            { FilesScreen(act, Mode.Search) }, { FilesScreen(act, Mode.Category(Cat.IMAGES)) }, { FilesScreen(act, Mode.Category(Cat.APPS)) }, { FilesScreen(act, Mode.Category(Cat.DOCS)) },
            { SamsungScreen(act) }, { SoundbarScreen(act) }, { MirrorScreen(act) }, { TvAppsScreen(act) }, { DualScreen(act, r, r) }, { GalleryScreen(act) }, { HomeScreen(act) }, { NowPlayingScreen(act) }, { ZipScreen(act, File("/tmp/arc/libro.epub")) },
        )
        val fails = ArrayList<String>()
        for (mk in screens) {
            try { val s = mk(); act.push(s, false); idle(600); act.pop() ; idle(300) } catch (t: Throwable) { fails.add(t.toString()) }
        }
        println("FALLOS: $fails")
        if (fails.isNotEmpty()) throw AssertionError(fails.joinToString("\n"))
    }
}
