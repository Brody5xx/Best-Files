package com.luisell.bestfiles

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es-w411dp-h891dp-xxhdpi")
class PruebaAppsSelTest {
    private fun idle() { repeat(8) { Thread.sleep(150); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    private fun rv(v: View): RecyclerView? { if (v is RecyclerView) return v; if (v is ViewGroup) for (i in 0 until v.childCount) rv(v.getChildAt(i))?.let { return it }; return null }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.isShown) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }
    @Test fun apps() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val spm = shadowOf(ctx.packageManager)
        val dir = File(ctx.cacheDir, "fakeapk").apply { mkdirs() }
        for (i in 0 until 20) {
            val f = File(dir, "a$i.apk").apply { writeBytes(ByteArray((i * 7919) % 20 * 1000 + 100)) }
            val ai = ApplicationInfo().apply { packageName = "com.prueba.app%02d".format(i); sourceDir = f.absolutePath; publicSourceDir = f.absolutePath; name = "App %02d".format(i); nonLocalizedLabel = "App %02d".format(i); flags = 0 }
            spm.installPackage(PackageInfo().apply { packageName = ai.packageName; applicationInfo = ai; versionName = "1.$i"; firstInstallTime = 1000L * i; lastUpdateTime = 1000L * (20 - i) })
        }
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().visible().get()
        val apps = AppsScreen(act); act.push(apps, false); idle()
        val r = rv(apps.view)!!; r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.EXACTLY)); r.layout(0, 0, 1080, 1800); idle()
        val n = r.adapter!!.itemCount; println("apps en la lista: $n")
        // mantener presionada la 7ª app y mover un poquito el dedo (como en la vida real)
        val v = r.findViewHolderForAdapterPosition(6)!!.itemView
        val cx = v.left + v.width / 2f; val cy = v.top + v.height / 2f
        v.performLongClick()
        var t = SystemClock.uptimeMillis()
        for (k in 1..4) { t += 16; r.dispatchTouchEvent(MotionEvent.obtain(t - 600, t, MotionEvent.ACTION_MOVE, cx + k * 3, cy + k * 2, 0)) }
        t += 16; r.dispatchTouchEvent(MotionEvent.obtain(t - 600, t, MotionEvent.ACTION_UP, cx + 12, cy + 8, 0)); idle()
        val title1 = texts(apps.view).firstOrNull { it.contains("seleccionada") }
        println("mantener presionada la 7ª: $title1")
        assertEquals("1 seleccionada", title1)
        // botón de seleccionar todas: 1ª vez marca todas, 2ª vez desmarca todas
        fun selAll() { fun f(x: View): View? { if (x is android.widget.ImageView && x.isShown && x.isClickable && (x.parent as View).isShown) { val p = x.parent as ViewGroup; if (p.indexOfChild(x) == p.childCount - 1 && texts(p).any { it.contains("seleccionada") }) return x }; if (x is ViewGroup) for (i in 0 until x.childCount) f(x.getChildAt(i))?.let { return it }; return null }; f(apps.view)!!.performClick(); idle() }
        selAll(); val t2 = texts(apps.view).first { it.contains("seleccionada") }; println("seleccionar todas: $t2")
        selAll(); val t3 = texts(apps.view).first { it.contains("seleccionada") }; println("tocar otra vez: $t3")
        assertEquals("$n seleccionadas", t2); assertEquals("0 seleccionadas", t3)
        // ordenar por tamaño (mayor primero)
        Prefs.sp.edit().putInt("sort_apps", 1).putBoolean("sortd_apps", true).apply()
        act.pop(); val apps2 = AppsScreen(act); act.push(apps2, false); idle()
        val r2 = rv(apps2.view)!!; r2.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.EXACTLY)); r2.layout(0, 0, 1080, 1800); idle()
        val sizes = (0 until 5).map { texts(r2.findViewHolderForAdapterPosition(it)!!.itemView).joinToString(" ") }
        println("ordenadas por tamaño: $sizes")
    }
}
