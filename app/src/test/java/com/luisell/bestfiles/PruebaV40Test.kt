package com.luisell.bestfiles

import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.ExifInterface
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
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaV40Test {
    private fun idle() { repeat(6) { Thread.sleep(120); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    private fun shot(v: View, name: String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 2340)
        val bm = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); v.draw(it) }
        File("/tmp/capturas/$name.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.text.isNotBlank()) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }
    private fun click(v: View, t: String): Boolean { if (v is TextView && v.text.toString() == t && v.isClickable) { v.performClick(); return true }; if (v is TextView && v.text.toString() == t && (v.parent as View).isClickable) { (v.parent as View).performClick(); return true }; if (v is ViewGroup) for (i in 0 until v.childCount) if (click(v.getChildAt(i), t)) return true; return false }
    private fun photo(f: File, date: String, lat: Double? = null) {
        f.parentFile!!.mkdirs()
        f.outputStream().use { Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3D7BFF.toInt()) }.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(f.absolutePath).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, date); setAttribute(ExifInterface.TAG_MAKE, "samsung"); setAttribute(ExifInterface.TAG_MODEL, "Galaxy S99")
            setAttribute(ExifInterface.TAG_F_NUMBER, "1.8"); setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, "100"); setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "0.008")
            if (lat != null) { setAttribute(ExifInterface.TAG_GPS_LATITUDE, "40/1,45/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N"); setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "73/1,58/1,48/1"); setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "W") }
            saveAttributes()
        }
    }

    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get(); idle()
        val root = Storage.root

        // ---------- 8) Renombrar por fecha ----------
        val viaje = File(root, "DCIM/Viaje")
        photo(File(viaje, "IMG_9001.jpg"), "2026:12:16 15:10:00"); photo(File(viaje, "IMG_9002.jpg"), "2026:12:16 09:05:00"); photo(File(viaje, "IMG_9003.jpg"), "2026:12:17 11:00:00")
        println("fecha de la foto: " + java.util.Date(PhotoDate.taken(File(viaje, "IMG_9002.jpg"))))
        MediaTools.batchRename(act, viaje.listFiles()!!.toList(), act.window.decorView as ViewGroup) {}
        idle()
        val d1 = ShadowDialog.getLatestDialog()
        fun findEdit(v: View, hint: String): android.widget.EditText? { if (v is android.widget.EditText && v.hint?.toString()?.startsWith(hint) == true) return v; if (v is ViewGroup) for (i in 0 until v.childCount) findEdit(v.getChildAt(i), hint)?.let { return it }; return null }
        findEdit(d1.window!!.decorView, "Texto (opcional)")!!.setText("Playa"); idle()
        println("vista previa: " + texts(d1.window!!.decorView).first { it.startsWith("Así quedarán") }.replace("\n", " | "))
        shot(d1.window!!.decorView, "150_renombrar_fecha")
        click(d1.window!!.decorView, "Renombrar"); idle()
        val names = viaje.list()!!.sorted()
        println("renombradas: $names")
        assertEquals(listOf("2026-12-16 Playa 01.jpg", "2026-12-16 Playa 02.jpg", "2026-12-17 Playa 01.jpg"), names)
        assertTrue(File(viaje, "2026-12-16 Playa 01.jpg").let { ExifInterface(it.absolutePath).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == "2026:12:16 09:05:00" })

        // ---------- 9) Datos de la foto ----------
        val gps = File(root, "DCIM/Camera/paseo.jpg"); photo(gps, "2026:11:02 17:45:30", 40.75)
        val pi = PhotoInfo.read(gps)!!
        println("datos: cámara=${pi.camera} lat=${pi.lat} lon=${pi.lon} ajustes=${pi.aperture} ${pi.exposure} ISO ${pi.iso}")
        assertEquals("samsung Galaxy S99", pi.camera); assertEquals(40.75, pi.lat!!, 0.001)
        PhotoDetails.show(act, gps); idle(); Thread.sleep(800); idle()
        val d2 = ShadowDialog.getLatestDialog()
        println("ventana detalles: " + texts(d2.window!!.decorView).take(22))
        shot(d2.window!!.decorView, "151_datos_foto")
        d2.dismiss()
        assertTrue(PhotoInfo.removeLocation(gps)); assertNull(PhotoInfo.read(gps)!!.lat)
        println("después de quitar ubicación: lat=${PhotoInfo.read(gps)!!.lat}, sigue la cámara=${PhotoInfo.read(gps)!!.camera}")

        // ---------- 10) ZIP con contraseña ----------
        val docs = File(root, "Documents").apply { mkdirs() }
        File(docs, "secreto.txt").writeText("datos privados")
        val z = File(docs, "privado.zip")
        SecureZip.create(listOf(File(docs, "secreto.txt")), z, "clave123".toCharArray(), Job())
        val enc = net.lingala.zip4j.ZipFile(z).isEncrypted
        val outDir = File(root, "Download").apply { mkdirs() }
        var asked = false
        try { Extract.run(z, outDir, Job()) } catch (e: NeedPassword) { asked = true }
        Extract.passwords[z.absolutePath] = "mala"
        var wrong = false
        try { Extract.run(z, outDir, Job()) } catch (e: NeedPassword) { wrong = e.wrong }
        Extract.passwords[z.absolutePath] = "clave123"
        val ex = Extract.run(z, outDir, Job())
        println("zip con contraseña: cifrado=$enc pide contraseña=$asked mala detectada=$wrong contenido='${File(ex, "secreto.txt").readText()}'")
        assertTrue(enc && asked && wrong); assertEquals("datos privados", File(ex, "secreto.txt").readText())

        // ---------- 7) Papelera ----------
        val big = File(root, "Movies/peli.mp4").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(3000)) }
        val e = Trash.put(listOf(big), Job())
        // que parezca que lleva 29 días y medio en la papelera
        Trash.save(Trash.load().map { if (it.id == e[0].id) Trash.Entry(it.id, it.name, it.orig, System.currentTimeMillis() - (29.5 * 86_400_000).toLong(), it.isDir, it.size) else it })
        Trash.remind(ctx)
        val ns = shadowOf(ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).allNotifications
        println("aviso papelera: " + ns.map { shadowOf(it).contentTitle.toString() + " — " + shadowOf(it).contentText })
        assertTrue(ns.any { shadowOf(it).contentTitle.toString().contains("peli.mp4") })
        Prefs.sp.edit().putInt("trash_days", 0).apply()
        Trash.save(Trash.load().map { Trash.Entry(it.id, it.name, it.orig, System.currentTimeMillis() - 100L * 86_400_000, it.isDir, it.size) })
        Trash.purgeOld(); println("con 'nunca': sigue en la papelera=${Trash.load().any { it.name == "peli.mp4" }}")
        assertTrue(Trash.load().any { it.name == "peli.mp4" })
        Prefs.sp.edit().putInt("trash_days", 30).apply(); Trash.purgeOld()
        println("con 30 días: sigue=${Trash.load().any { it.name == "peli.mp4" }}"); assertFalse(Trash.load().any { it.name == "peli.mp4" })

        // ---------- 11) Limpiar WhatsApp ----------
        val wa = File(root, "Android/media/com.whatsapp/WhatsApp")
        fun waf(p: String, size: Int, daysOld: Int) = File(wa, p).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(size)); setLastModified(System.currentTimeMillis() - daysOld * 86_400_000L) }
        waf("Media/WhatsApp Images/IMG-20260101-WA0001.jpg", 200_000, 200); waf("Media/WhatsApp Images/IMG-20261210-WA0002.jpg", 150_000, 6)
        waf("Media/WhatsApp Images/Sent/IMG-20260301-WA0003.jpg", 120_000, 120)
        waf("Media/WhatsApp Video/VID-20260201-WA0001.mp4", 3_000_000, 300)
        waf("Media/WhatsApp Voice Notes/202650/PTT-20261201-WA0001.opus", 40_000, 15)
        waf("Media/WhatsApp Stickers/abc.webp", 20_000, 40); waf("Media/.Statuses/xyz.jpg", 90_000, 1)
        waf("Databases/msgstore.db.crypt14", 500_000, 0); waf("Databases/msgstore-2026-11-01.1.db.crypt14", 480_000, 45)
        val items = WhatsAppData.scan(Job())
        println("whatsapp: " + items.groupBy { it.cat }.map { (c, l) -> "${c.es}=${l.size}" } + "  (la copia de hoy no aparece: ${items.none { it.file.name == "msgstore.db.crypt14" }})")
        assertTrue(items.none { it.file.name == "msgstore.db.crypt14" }); assertEquals(3, items.count { it.cat == WhatsAppData.Cat.IMAGES })
        val ws = WhatsAppScreen(act); act.push(ws, false); idle(); Thread.sleep(600); idle()
        shot(ws.view, "152_whatsapp")
        click(ws.view, "3 meses"); idle()
        println("con 'más de 3 meses': " + texts(ws.view).filter { it.contains("archivos") || it.contains("elemento") }.take(8))
    }
}
