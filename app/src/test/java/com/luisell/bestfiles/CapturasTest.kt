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

/** Fotos de las pantallas (solo para revisar el diseño aquí; no se corre en GitHub). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CapturasTest {
    private fun idle(ms: Long = 1500) {
        val l = java.util.concurrent.CountDownLatch(1); Ops.io.execute { l.countDown() }; l.await()
        Thread.sleep(150)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))
    }

    private fun shot(v: View, name: String) {
        val w = 1080; val h = 2340
        fun clr(x: View) { x.clearAnimation(); x.alpha = if (x.alpha < 0.05f && x.visibility == View.VISIBLE && x !is android.widget.ProgressBar) 1f else x.alpha; if (x is android.view.ViewGroup) { x.layoutAnimation = null; for (i in 0 until x.childCount) clr(x.getChildAt(i)) } }
        clr(v)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas").mkdirs()
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun fake() {
        shadowOf(org.robolectric.RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        val r = Storage.root; r.mkdirs()
        for (d in listOf("Download", "DCIM", "Pictures", "Documents", "Music", "Movies", "Proyectos", "Facturas 2026")) File(r, d).mkdirs()
        File(r, "Download/manual.pdf").writeBytes(ByteArray(250_000))
        File(r, "Download/lista.txt").writeText("Hola\nEsto es una prueba de texto.\nLinea 3")
        File(r, "Download/fotos.zip").writeBytes(ByteArray(1_200_000))
        File(r, "Download/app.apk").writeBytes(ByteArray(3_400_000))
        File(r, "Download/cancion.mp3").writeBytes(ByteArray(4_100_000))
        File(r, "Download/video.mp4").writeBytes(ByteArray(9_000_000))
        File(r, "Download/presupuesto.xlsx").writeBytes(ByteArray(40_000))
        File(r, "Download/Recibos").mkdirs()
        val bm = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888); Canvas(bm).drawColor(0xFF4C9F70.toInt())
        File(r, "Download/foto.jpg").outputStream().use { bm.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    @Test fun capturas() {
        if (System.getenv("CAPTURAS") == null) return
        fake()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle(2000)
        shot(act.window.decorView, "01_inicio")
        act.push(FilesScreen(act, Mode.Folder(File(Storage.root, "Download"))), false); idle()
        shot(act.window.decorView, "02_carpeta")
        val fs = act.stack.last() as FilesScreen
        val rv = (fs.view as android.view.ViewGroup).let { fun find(v: View): androidx.recyclerview.widget.RecyclerView? { if (v is androidx.recyclerview.widget.RecyclerView) return v; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }; return null }; find(it)!! }
        rv.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY)); rv.layout(0, 0, 1080, 2000)
        rv.getChildAt(2).performLongClick(); idle()
        rv.getChildAt(4).performClick(); idle()
        shot(act.window.decorView, "03_seleccion")
        fs.exitSelection(); idle()
        Prefs.grid = true
        act.pop(); idle(); act.push(FilesScreen(act, Mode.Folder(File(Storage.root, "Download"))), false); idle()
        shot(act.window.decorView, "04_cuadricula")
        Prefs.grid = false
        act.push(SettingsScreen(act), false); idle()
        shot(act.window.decorView, "05_ajustes")
        Prefs.theme = 2
        val act2 = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle(2000)
        shot(act2.window.decorView, "06_inicio_oscuro")
        act2.push(FilesScreen(act2, Mode.Folder(File(Storage.root, "Download"))), false); idle()
        shot(act2.window.decorView, "07_carpeta_oscuro")
        Prefs.theme = 0
    }

    @Test fun cifradoYServidor() {
        if (System.getenv("CAPTURAS") == null) return
        fake()
        Prefs.init(org.robolectric.RuntimeEnvironment.getApplication()); L.update()
        val src = File(Storage.root, "Download/secreto.bin")
        val data = ByteArray(700_000) { (it * 31 % 251).toByte() }
        src.writeBytes(data)
        val enc = Crypt.encrypt(src, "clave123", Job())
        check(enc.length() > data.size)
        var bad = false
        try { Crypt.decrypt(enc, "otra", Job()) } catch (e: Crypt.BadPassword) { bad = true }
        check(bad) { "debe rechazar la contraseña mala" }
        src.delete()
        val dec = Crypt.decrypt(enc, "clave123", Job())
        check(dec.readBytes().contentEquals(data)) { "el descifrado no coincide" }
        println("CIFRADO OK -> " + dec.name)

        val ws = WebServer(org.robolectric.RuntimeEnvironment.getApplication())
        check(ws.start())
        val base = "http://127.0.0.1:${ws.port}"
        val c0 = java.net.URL("$base/?p=" + java.net.URLEncoder.encode(Storage.root.absolutePath + "/Download", "UTF-8")).openConnection() as java.net.HttpURLConnection
        check(c0.responseCode == 403) { "sin clave debe negar" }
        val c1 = java.net.URL("$base/?k=${ws.token}&p=" + java.net.URLEncoder.encode(Storage.root.absolutePath + "/Download", "UTF-8")).openConnection() as java.net.HttpURLConnection
        val html = c1.inputStream.readBytes().toString(Charsets.UTF_8)
        check(html.contains("lista.txt")) { "la página debe listar archivos" }
        // subir dos archivos
        val b = "----xyz123"
        val up = java.net.URL("$base/up?k=${ws.token}&p=" + java.net.URLEncoder.encode(Storage.root.absolutePath + "/Download", "UTF-8")).openConnection() as java.net.HttpURLConnection
        up.instanceFollowRedirects = false
        up.doOutput = true; up.requestMethod = "POST"; up.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
        val big = ByteArray(300_000) { (it % 7 + 13).toByte() }
        up.outputStream.use { o ->
            o.write("--$b\r\nContent-Disposition: form-data; name=\"f\"; filename=\"subido1.txt\"\r\nContent-Type: text/plain\r\n\r\nhola\r\n--x\r\nfin".toByteArray())
            o.write("\r\n--$b\r\nContent-Disposition: form-data; name=\"f\"; filename=\"subido2.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
            o.write(big)
            o.write("\r\n--$b--\r\n".toByteArray())
        }
        println("UPLOAD code " + up.responseCode)
        Thread.sleep(300)
        val u1 = File(Storage.root, "Download/subido1.txt").readText()
        check(u1 == "hola\r\n--x\r\nfin") { "subido1 mal: [$u1]" }
        check(File(Storage.root, "Download/subido2.bin").readBytes().contentEquals(big)) { "subido2 mal" }
        val c2 = java.net.URL("$base/?k=${ws.token}&p=" + java.net.URLEncoder.encode(Storage.root.absolutePath + "/Download/lista.txt", "UTF-8")).openConnection() as java.net.HttpURLConnection
        c2.setRequestProperty("Range", "bytes=0-3")
        check(c2.responseCode == 206 && c2.inputStream.readBytes().toString(Charsets.UTF_8) == "Hola")
        ws.stop()
        println("SERVIDOR OK")
    }

    @Test fun capturasNuevas() {
        if (System.getenv("CAPTURAS") == null) return
        fake()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        Favs.add(File(Storage.root, "Proyectos"))
        act.stack.last().resume()
        idle(2000)
        val sv = (act.stack.last().view as android.view.ViewGroup).getChildAt(0) as android.widget.ScrollView
        val content = sv.getChildAt(0)
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        content.layout(0, 0, 1080, content.measuredHeight)
        val bm = Bitmap.createBitmap(1080, content.measuredHeight, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm); c.drawColor(Pal.bg)
        fun clr(x: View) { x.clearAnimation(); if (x.alpha < 0.05f) x.alpha = 1f; x.translationY = 0f; if (x is android.view.ViewGroup) for (i in 0 until x.childCount) clr(x.getChildAt(i)) }
        clr(content); content.draw(c)
        File("/tmp/capturas").mkdirs()
        File("/tmp/capturas/10_inicio_completo.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        act.push(RemoteScreen(act), false); idle()
        shot(act.window.decorView, "11_pc")
        act.pop(); idle()
        Prefs.accent = 1
        act.push(SettingsScreen(act), false); idle()
        shot(act.window.decorView, "12_ajustes_color")
        Prefs.accent = 0
    }

    @Test fun capturasGuia() {
        if (System.getenv("CAPTURAS") == null) return
        fake()
        Prefs.init(org.robolectric.RuntimeEnvironment.getApplication()); Prefs.sp.edit().putBoolean("guideOffered", true).apply()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        idle()
        act.push(GuideScreen(act, "pc"), false); idle()
        shot(act.window.decorView, "20_guia")
        act.push(NetScreen(act), false); idle()
        shot(act.window.decorView, "21_red")
    }
}
