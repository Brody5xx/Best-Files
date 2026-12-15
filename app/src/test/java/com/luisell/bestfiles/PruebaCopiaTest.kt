package com.luisell.bestfiles

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PruebaCopiaTest {
    @Test fun copia() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        Prefs.init(ctx); L.update()
        Scenes.add(Scenes.Scene("Ver película", true, 2, true, "D_IN", 15, "com.netflix.ninja", "", "Netflix"))
        Timers.save(ctx, Timers.Plan(1, 7, 0, 31, "Ver película", true))
        Prefs.sp.edit().putString("sam_host", "192.168.1.50").putString("bar_host", "192.168.1.60").putStringSet("favs", setOf("/a", "/b")).putInt("accent", 3).putFloat("zoom", 1.5f).putLong("x", 99L).apply()
        File(ctx.filesDir, "adbkey").writeText("LLAVE-PRIVADA"); File(ctx.filesDir, "adbkey.pub").writeText("LLAVE-PUBLICA")
        val f = Backup.export(ctx)
        println("copia: ${f.name}  (${f.length()} bytes)")
        println("resumen: " + Backup.summary(f).replace("\n", " | "))
        // teléfono nuevo: todo vacío
        Prefs.sp.edit().clear().commit(); File(ctx.filesDir, "adbkey").delete(); File(ctx.filesDir, "adbkey.pub").delete()
        Backup.restore(ctx, f)
        println("después: escenas=${Scenes.all().map { it.name }} horarios=${Timers.plans().map { it.time() }} tv=${Prefs.sp.getString("sam_host", null)} favs=${Prefs.sp.getStringSet("favs", null)} color=${Prefs.sp.getInt("accent", 0)} zoom=${Prefs.sp.getFloat("zoom", 0f)} llave=${File(ctx.filesDir, "adbkey").readText()}")
        assertTrue(Scenes.all().size == 1 && Timers.plans().size == 1 && Prefs.sp.getString("bar_host", null) == "192.168.1.60" && Prefs.sp.getStringSet("favs", null) == setOf("/a", "/b") && Prefs.sp.getFloat("zoom", 0f) == 1.5f && File(ctx.filesDir, "adbkey").readText() == "LLAVE-PRIVADA")
        // un archivo que no es copia
        val bad = File(Backup.dir, "BestFiles-ajustes-malo.json").apply { writeText("{\"hola\":1}") }
        println("archivo malo: " + try { Backup.summary(bad); "aceptado (mal)" } catch (e: Exception) { "rechazado: ${e.message}" })
    }
}
