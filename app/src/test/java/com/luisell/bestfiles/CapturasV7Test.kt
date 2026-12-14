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
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CapturasV7Test {
    private fun idle(ms: Long = 1500) { val l = java.util.concurrent.CountDownLatch(1); Ops.io.execute { l.countDown() }; l.await(); Thread.sleep(300); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms)) }
    private fun shot(v: View, name: String) {
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f && x.visibility == View.VISIBLE) x.alpha = 1f; if (x is android.view.ViewGroup) { x.layoutAnimation = null; for (i in 0 until x.childCount) clr(x.getChildAt(i)) } }
        clr(v); v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas").mkdirs(); File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun compartirYLlave() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); L.update()
        TlsManager(ctx); println("TLS LLAVE OK " + File(ctx.filesDir, "tls.crt").length())
        val r = Storage.root.apply { mkdirs() }
        val f1 = File(r, "foto.jpg").apply { writeBytes(ByteArray(120_000) { 7 }) }
        val ws = WebServer(ctx); ws.shareFiles = listOf(f1); check(ws.start())
        val base = "http://127.0.0.1:${ws.port}"
        val c = URL("$base/?k=${ws.token}").openConnection() as HttpURLConnection
        val cookie = c.getHeaderField("Set-Cookie").substringBefore(';')
        check(c.inputStream.readBytes().toString(Charsets.UTF_8).contains("foto.jpg"))
        val d = URL("$base/f?i=0&dl=1").openConnection() as HttpURLConnection; d.setRequestProperty("Cookie", cookie)
        check(d.inputStream.readBytes().size == 120_000)
        val bad = URL("$base/?p=/").openConnection() as HttpURLConnection
        check(bad.responseCode == 403)
        ws.stop(); println("ENVIAR OK")
        val got = ArrayList<String>()
        val rs = WebServer(ctx); val rd = File(r, "rec").apply { mkdirs() }; rs.receiveDir = rd; rs.onReceived = { got.add(it.name) }; check(rs.start())
        val b = "----q"
        val up = URL("http://127.0.0.1:${rs.port}/up?k=${rs.token}").openConnection() as HttpURLConnection
        up.instanceFollowRedirects = false; up.doOutput = true; up.requestMethod = "POST"; up.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
        up.outputStream.use { it.write("--$b\r\nContent-Disposition: form-data; name=\"f\"; filename=\"de otro.txt\"\r\n\r\nhola\r\n--$b--\r\n".toByteArray()) }
        check(up.responseCode == 303)
        Thread.sleep(200)
        check(File(rd, "de otro.txt").readText() == "hola" && got == listOf("de otro.txt")) { "recibir mal $got" }
        rs.stop(); println("RECIBIR OK")
    }

    @Test fun pantallas() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply()
        val r = Storage.root.apply { mkdirs() }
        File(r, "Download").mkdirs(); File(r, "Download/registro.log").writeBytes(ByteArray(300_000)); File(r, "Download/a.tmp").writeBytes(ByteArray(90_000))
        File(r, "Vacia/Otra").mkdirs(); File(r, "Music").mkdirs()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle()
        act.push(CleanerScreen(act), false); Thread.sleep(2500); idle(2500)
        shot(act.window.decorView, "50_limpiador")
        act.pop(); idle()
        val t = TabsScreen(act, r); act.push(t, false); idle(); t.add(File(r, "Download")); idle()
        shot(act.window.decorView, "51_pestanas")
    }
}
