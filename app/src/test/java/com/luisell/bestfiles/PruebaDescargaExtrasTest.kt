package com.luisell.bestfiles

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PruebaDescargaExtrasTest {
    private fun idle() { repeat(4) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(250)) } }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.text.isNotBlank() && v.isShown) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }

    @Test fun extras() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).putString("fdl_jobs", "[]").apply(); L.update()
        Sorter.downloads.mkdirs()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        FastDl.load()

        // programada
        val at = System.currentTimeMillis() + 3_600_000
        val p = FastDl.add(ctx, "http://127.0.0.1:8765/programada.zip", at = at)
        val am = shadowOf(ctx.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager)
        println("programada: estado=${p.st}  empieza ${FastDl.fmtAt(p.at)}  alarma puesta=${am.nextScheduledAlarm?.triggerAtTime == at}")
        assertEquals(FastDl.St.PAUSE, p.st); assertEquals(at, am.nextScheduledAlarm?.triggerAtTime)

        // fila: 3 enlaces pegados a la vez
        val urls = FastDl.findUrls("mira https://ejemplo.com/a.zip y https://ejemplo.com/b.zip, también https://ejemplo.com/c.zip.")
        println("enlaces encontrados en el texto: $urls")
        assertEquals(3, urls.size)
        val q = urls.map { u -> FastDl.Job("q" + u.last(), u).apply { st = FastDl.St.WAIT; added = System.currentTimeMillis() + urls.indexOf(u) } }
        synchronized(FastDl) { q.forEach { FastDl.jobs.add(0, it) } }
        println("lugares en la fila: ${q.map { FastDl.queuePos(it) }}")
        assertEquals(listOf(1, 2, 3), q.map { FastDl.queuePos(it) })
        synchronized(FastDl) { FastDl.jobs.removeAll(q) }

        // botón de Ajustes rápidos: baja lo copiado
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("x", "https://ejemplo.com/copiado.apk"))
        val ca = Robolectric.buildActivity(FastDlClipActivity::class.java).setup().get(); ca.onWindowFocusChanged(true)
        val got = FastDl.jobs.firstOrNull { it.url == "https://ejemplo.com/copiado.apk" }
        println("Ajustes rápidos con un enlace copiado -> agregó: ${got?.name}")
        assertNotNull(got); synchronized(FastDl) { FastDl.jobs.remove(got) }; got!!.stop = true

        // pantalla: una terminada (apk), una bajando con Auto y su gráfica, una en fila, la programada
        FastDl.conns = 0
        FastDl.conns = 32; File("/tmp/fdl/cap").delete(); val d = FastDl.Job("d1", "http://127.0.0.1:8765/archivo"); FastDl.run(ctx, d); FastDl.conns = 0; File("/tmp/fdl/cap").writeText("1200000")
        File(d.path).renameTo(File(d.path.replace(".zip", ".apk"))); d.path = d.path.replace(".zip", ".apk"); d.name = File(d.path).name
        synchronized(FastDl) { FastDl.jobs.add(1, d) }
        val r = FastDl.Job("r1", "http://127.0.0.1:8765/archivo"); synchronized(FastDl) { FastDl.jobs.add(0, r) }
        val w = FastDl.Job("w1", "http://127.0.0.1:8765/otra.zip").apply { name = "otra-cosa.zip"; st = FastDl.St.WAIT; added = 1 }
        val w2 = FastDl.Job("w2", "http://127.0.0.1:8765/otra2.zip").apply { name = "segunda-en-fila.zip"; st = FastDl.St.WAIT; added = 2 }
        synchronized(FastDl) { FastDl.jobs.add(1, w2) }
        val th = Thread { FastDl.run(ctx, r) }.apply { start() }
        Thread.sleep(9000)
        val sc = FastDlScreen(act); act.push(sc, false); idle()
        synchronized(FastDl) { FastDl.jobs.add(1, w) }; w.st = FastDl.St.WAIT
        val v = sc.view
        fun lay() = repeat(2) { v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(5200, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1080, 5200) }
        lay(); idle(); lay()
        fun still(x: View) { x.clearAnimation(); x.animate().cancel(); x.alpha = 1f; x.translationY = 0f; x.scaleX = 1f; x.scaleY = 1f; if (x is ViewGroup) for (i in 0 until x.childCount) still(x.getChildAt(i)) }
        still(v); lay()
        val sv = (((v as ViewGroup).getChildAt(0) as ViewGroup).getChildAt(1) as android.widget.ScrollView)
        val content = sv.getChildAt(0)
        val bm = Bitmap.createBitmap(1080, content.height.coerceAtMost(5000), Bitmap.Config.ARGB_8888); Canvas(bm).also { it.drawColor(Pal.bg); content.draw(it) }
        File("/tmp/capturas/195_descarga_extras.png").outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("textos: " + texts(v).filter { it.contains("fila") || it.contains("Empieza") || it == "Instalar" || it == "Verificar" || it.contains("auto") || it == "Auto" })
        FastDl.pause(r); th.join(5000)
    }
}
