package com.luisell.bestfiles

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PruebaBuscarControlTest {
    private fun idle() { repeat(10) { Thread.sleep(150); shadowOf(Looper.getMainLooper()).idle() } }
    private fun texts(v: View, out: MutableList<String> = ArrayList()): List<String> { if (v is TextView && v.text.isNotBlank()) out += v.text.toString(); if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out); return out }
    private fun find(v: View, t: String): View? { if (v is TextView && v.text.toString() == t) return v; if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), t)?.let { return it }; return null }
    @Test fun buscar() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        for (caso in listOf("googletv", "vieja")) {
            val cmds = Collections.synchronizedList(ArrayList<String>())
            Adb.dadb = object : dadb.Dadb {
                override fun open(destination: String): dadb.AdbStream = throw java.io.IOException()
                override fun shell(command: String): dadb.AdbShellResponse { cmds.add(command)
                    val out = when {
                        command.contains("dumpsys package") && caso == "googletv" -> "com.google.android.tv.remote.service/.FindMyRemoteActivity\n"
                        command.contains("getprop") -> if (caso == "googletv") "34" else "31"
                        command.startsWith("am start") -> "Starting: Intent { cmp=x }"
                        else -> "" }
                    return dadb.AdbShellResponse(out, "", 0) }
                override fun supportsFeature(feature: String) = true
                override fun close() {}
            }
            Adb.device = Adb.Device("TV", "10.0.0.$caso".hashCode().toString())
            FindRemote.start(act, act.window.decorView as ViewGroup); idle()
            val d = ShadowDialog.getLatestDialog()
            val v = d.window!!.decorView
            println("[$caso] órdenes: ${cmds.filter { it.startsWith("am start") }} | dice: ${texts(v).joinToString(" / ").take(260)}")
            if (caso == "googletv") {
                find(v, "OK")!!.performClick(); idle()
                println("[$caso] al tocar OK: ${cmds.last()}")
                assertTrue(cmds.any { it == "am start -n com.google.android.tv.remote.service/.FindMyRemoteActivity" } && cmds.last().contains("keyevent 23"))
            } else assertTrue(texts(v).any { it.contains("Android 12") })
            d.dismiss()
        }
    }
}
