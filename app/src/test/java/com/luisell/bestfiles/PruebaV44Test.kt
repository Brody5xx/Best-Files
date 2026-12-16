package com.luisell.bestfiles

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaV44Test {
    private fun idle() { repeat(6) { Thread.sleep(120); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    private fun shot(v: View, name: String, h: Int = 2340) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, h)
        val bm = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.text.isNotBlank()) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }

    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()
        val cam = File(Storage.root, "DCIM/Camera").apply { mkdirs() }
        val fotos = (0 until 6).map { i -> File(cam, "IMG_$i.jpg").apply { outputStream().use { Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) } } }
        // otra foto en la carpeta que NO es del lugar
        File(cam, "otra.jpg").outputStream().use { Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) }

        // ---------- 8) Deslizar entre las fotos del lugar ----------
        val lugar = listOf(fotos[1], fotos[3], fotos[5])
        ViewerActivity.open(act, lugar[0], list = lugar)
        val i: Intent = shadowOf(act).nextStartedActivity
        val va = Robolectric.buildActivity(ViewerActivity::class.java, i).setup().visible().get(); idle()
        val sib = ReflectionHelpers.getField<List<File>>(va, "siblings")
        println("visor desde un lugar: ${sib.map { it.name }}  (contador: ${texts(va.window.decorView).firstOrNull { it.contains("/ ") }})")
        assertEquals(lugar.map { it.name }, sib.map { it.name })
        va.finish()

        // ---------- 9) Bloqueo: tiempo de espera ----------
        Vault.setPin("1234"); AppLock.on = true; AppLock.need = false
        AppLock.delay = 300
        AppLock.left()
        val ctl2 = Robolectric.buildActivity(ViewerActivity::class.java, Intent(ctx, ViewerActivity::class.java).putExtra("path", fotos[0].absolutePath)).setup().visible(); val va2 = ctl2.get(); idle()
        val lockedSoon = ReflectionHelpers.getStaticField<Any?>(AppLock::class.java, "view") != null || texts(va2.window.decorView).contains("Escribe tu PIN")
        println("con 5 minutos de espera, al volver enseguida pide PIN: $lockedSoon")
        assertFalse(lockedSoon)
        AppLock.screenOff()
        ctl2.pause().resume(); idle()
        val lockedOff = texts(va2.window.decorView).contains("Escribe tu PIN")
        println("después de apagar la pantalla, pide PIN en el visor: $lockedOff")
        assertTrue(lockedOff)
        shot(va2.window.decorView, "180_bloqueo_visor")
        AppLock.on = false; va2.finish()

        // ---------- 10) Pasar sin internet ----------
        val sc = ShareScreen(act, listOf(fotos[0], fotos[1])); act.push(sc, false); idle()
        println("pantalla de pasar: " + texts(sc.view).take(4))
        ReflectionHelpers.callInstanceMethod<Unit>(sc, "showQr", ReflectionHelpers.ClassParameter.from(String::class.java, "192.168.49.1"), ReflectionHelpers.ClassParameter.from(Pair::class.java, "AndroidShare_1234" to "clave5678"))
        idle()
        val qr = ReflectionHelpers.callInstanceMethod<String>(sc, "wifiQr", ReflectionHelpers.ClassParameter.from(String::class.java, "Red;rara"), ReflectionHelpers.ClassParameter.from(String::class.java, "a:b"))
        println("código QR de la red: $qr")
        val bs = 92.toChar(); assertEquals("WIFI:T:WPA;S:Red${bs};rara;P:a${bs}:b;;", qr)
        println("textos: " + texts(sc.view).filter { it.startsWith("Paso") || it.startsWith("Red:") })
        shot(sc.view, "181_sin_internet")
        sc.back()
    }
}
