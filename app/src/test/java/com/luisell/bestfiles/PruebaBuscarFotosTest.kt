package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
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
class PruebaBuscarFotosTest {
    @Test fun buscar() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val m = PhotoIndex::class.java.getDeclaredField("map").apply { isAccessible = true }.get(PhotoIndex) as HashMap<String, PhotoIndex.Entry>
        PhotoIndex::class.java.getDeclaredField("loaded").apply { isAccessible = true }.setBoolean(PhotoIndex, true)
        val dir = File(Storage.root, "DCIM/Camera").apply { mkdirs() }
        val cols = listOf(0xFF8B5A2B, 0xFF3D7BFF, 0xFFE5484D, 0xFF22B07D, 0xFFF4F6FA)
        fun add(n: String, labels: List<String>, text: String, c: Int) {
            val f = File(dir, n); val b = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888); Canvas(b).drawColor(cols[c].toInt()); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            m[f.absolutePath] = PhotoIndex.Entry(f.absolutePath, f.length(), 0, labels, text)
        }
        add("IMG_perro.jpg", listOf("Dog", "Pet", "Grass"), "", 0)
        add("IMG_playa.jpg", listOf("Beach", "Sea", "Sky"), "", 1)
        add("IMG_carro.jpg", listOf("Car", "Wheel", "Vehicle"), "", 2)
        add("Screenshot_recibo.jpg", listOf("Screenshot", "Paper"), "SUPERMERCADO EL ÁGUILA Total \$45.20 Gracias por su compra", 4)
        add("Screenshot_wifi.jpg", listOf("Screenshot"), "Red: Casa_5G  Contraseña: verde2024", 4)
        add("IMG_comida.jpg", listOf("Food", "Pizza"), "", 3)
        for (q in listOf("perro", "carro", "auto", "playa", "recibo", "aguila", "contraseña", "verde2024", "pizza", "comida", "gato"))
            println("  \"$q\" -> " + PhotoIndex.search(q).map { File(it.entry.path).name + " (" + it.why + ")" })
        assertTrue(PhotoIndex.search("perro").size == 1 && PhotoIndex.search("auto").size == 1 && PhotoIndex.search("aguila").size == 1 && PhotoIndex.search("gato").isEmpty())
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        PhotoIndex::class.java.getDeclaredField("running").apply { isAccessible = true }.setBoolean(PhotoIndex, true)   // que no empiece a revisar en la prueba
        val s = PhotoSearchScreen(act, "recibo"); act.push(s, false)
        repeat(10) { Thread.sleep(200); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)) }
        PhotoIndex::class.java.getDeclaredField("running").apply { isAccessible = true }.setBoolean(PhotoIndex, false)
        val et = PhotoSearchScreen::class.java.getDeclaredField("et").apply { isAccessible = true }.get(s) as android.widget.EditText
        et.setText("Screenshot"); repeat(10) { Thread.sleep(200); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400)) }
        val v = act.window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); val c = Canvas(bm); c.drawColor(Pal.bg); v.draw(c)
        File("/tmp/capturas/108_buscarfotos.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
