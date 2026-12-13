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
class CapturasNuevasTest {
    private fun idle(ms: Long = 1500) {
        val l = java.util.concurrent.CountDownLatch(1); Ops.io.execute { l.countDown() }; l.await()
        Thread.sleep(200); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))
    }
    private fun shot(v: View, name: String) {
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE) x.alpha = 1f; if (x is android.view.ViewGroup) { x.layoutAnimation = null; for (i in 0 until x.childCount) clr(x.getChildAt(i)) } }
        clr(v)
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas").mkdirs(); File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun comprimidosYBoveda() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); L.update()
        val d = File(Storage.root, "Download").apply { mkdirs() }
        for (n in listOf("p.7z", "p.tar.gz", "uno.txt.gz")) File("/tmp/arc/$n").copyTo(File(d, n), true)
        val jr = "/tmp/arc/jr/src/test/resources/com/github/junrar/"
        for (n in listOf("rar4.rar", "rar5.rar", "parent-dir.rar")) File(jr + n).copyTo(File(d, n), true)
        val o7 = Extract.run(File(d, "p.7z"), d, Job())
        check(File(o7, "src/sub/b.txt").readText().trim() == "dentro") { "7z mal: " + o7.walk().toList() }
        val ot = Extract.run(File(d, "p.tar.gz"), d, Job())
        check(File(ot, "src/a.txt").readText().trim() == "hola 7z") { "tgz mal" }
        val og = Extract.run(File(d, "uno.txt.gz"), d, Job())
        check(og.readText().trim() == "hola 7z" && og.name == "uno.txt") { "gz mal" }
        val or4 = Extract.run(File(d, "rar4.rar"), d, Job())
        println("RAR4 -> " + or4.walk().filter { it.isFile }.map { it.name + ":" + it.length() }.toList())
        check(or4.walk().any { it.isFile && it.length() > 0 })
        var msg = ""
        try { Extract.run(File(d, "rar5.rar"), d, Job()) } catch (e: Exception) { msg = e.message ?: "" }
        println("RAR5 -> $msg"); check(msg.contains("RAR5") || msg.contains("5"))
        try { Extract.run(File(d, "parent-dir.rar"), d, Job()) } catch (_: Exception) {}
        check(!File(Storage.root, "parent-dir-escape").exists())
        println("COMPRIMIDOS OK")

        Vault.setPin("1234")
        check(Vault.check("1234") && !Vault.check("1235"))
        println("BOVEDA OK")
    }

    @Test fun pantallas() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply()
        val r = Storage.root
        for ((n, s) in listOf("DCIM/Camera" to 9_000_000, "Download" to 3_000_000, "WhatsApp/Media" to 6_000_000, "Music" to 1_500_000, "Documents" to 400_000)) {
            File(r, n).mkdirs(); File(r, "$n/archivo.bin").writeBytes(ByteArray(s))
        }
        File(r, "Download/notas.txt").writeText("Lista de compras\n- Leche\n- Pan")
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle()
        act.push(AnalyzerScreen(act, r), false); idle(2500)
        shot(act.window.decorView, "30_espacio")
        act.pop(); idle()
        act.push(DualScreen(act, r, File(r, "Download")), false); idle()
        shot(act.window.decorView, "31_doble")
    }

    @Test fun pantallasTv() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putString("tvs", "[{\"name\":\"TV de la sala\",\"host\":\"192.168.1.50\",\"port\":5555}]").apply()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle()
        act.push(TvScreen(act), false); idle(2500)
        shot(act.window.decorView, "40_tv")
        act.push(RemoteCtlScreen(act), false); idle()
        shot(act.window.decorView, "41_control")
    }
}
