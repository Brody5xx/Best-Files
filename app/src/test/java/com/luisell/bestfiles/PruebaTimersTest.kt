package com.luisell.bestfiles

import android.content.Intent
import android.os.Looper
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PruebaTimersTest {
    @Test fun horariosYTemporizador() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); L.update()
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val am = shadowOf(ctx.getSystemService(android.app.AlarmManager::class.java))
        // lunes a viernes 7:00
        val p = Timers.Plan(1, 7, 0, 31, "Noticias", true)
        Timers.save(ctx, p)
        val at = Calendar.getInstance().apply { timeInMillis = Timers.next(p) }
        println("próximo horario: ${at.time}  (día ${at.get(Calendar.DAY_OF_WEEK)})")
        assertTrue(at.get(Calendar.HOUR_OF_DAY) == 7 && at.get(Calendar.DAY_OF_WEEK) in Calendar.MONDAY..Calendar.FRIDAY && at.timeInMillis > System.currentTimeMillis())
        Timers.startSleep(ctx, 30)
        val alarms = am.scheduledAlarms.map { (it.triggerAtTime - System.currentTimeMillis()) / 1000 }
        println("alarmas en segundos: $alarms")
        assertTrue(alarms.any { it in 1795..1800 } && alarms.any { it in 1735..1740 })
        Timers.extend(ctx, 15)
        println("después de +15: faltan ${(Timers.sleepAt - System.currentTimeMillis()) / 60000} min")
        val nm = shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java))
        println("aviso: " + nm.allNotifications.firstOrNull()?.extras?.getString("android.title"))

        // "apagar todo" en segundo plano
        val cmds = Collections.synchronizedList(ArrayList<String>())
        Adb.dadb = object : dadb.Dadb {
            override fun open(destination: String): dadb.AdbStream = throw java.io.IOException()
            override fun shell(command: String): dadb.AdbShellResponse { cmds.add(command); return dadb.AdbShellResponse("", "", 0) }
            override fun supportsFeature(feature: String) = true
            override fun close() {}
        }
        Adb.device = Adb.Device("TV", "10.0.0.5")
        Samsung.link(Samsung.info("127.0.0.1")!!)
        Soundbar.link(Soundbar.probe("127.0.0.2")!!)
        File("/tmp/sam/log.txt").writeText(""); File("/tmp/sam/bar.txt").writeText("")
        TimerReceiver().onReceive(ctx, Intent("sleep"))
        val svc = shadowOf(ctx).nextStartedService
        println("servicio: ${svc?.component?.shortClassName} escena=${svc?.getStringExtra("scene")}")
        Robolectric.buildService(SceneService::class.java, svc).create().startCommand(0, 1)
        repeat(50) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() }
        println("aparato Android: $cmds")
        println("Samsung: " + File("/tmp/sam/log.txt").readLines().filter { it.contains("KEY_") })
        println("barra: " + File("/tmp/sam/bar.txt").readLines().filter { it.contains("powerControl") }.map { it.take(120) })
        assertTrue(cmds.contains("input keyevent 223") && File("/tmp/sam/log.txt").readText().contains("KEY_POWER") && File("/tmp/sam/bar.txt").readText().contains("powerOff"))
        assertTrue(Timers.sleepAt == 0L)
        Samsung.disconnect()
    }

}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PruebaBovedaTest {
    @Test fun bovedaFuerte() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); L.update(); Prefs.sp.edit().putBoolean("guideOffered", true).apply()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Vault.setPin("1234"); Vault.unlocked = true
        File(Vault.dir, "contrato.pdf").writeText("secreto")
        println("bóveda normal: ${Vault.path}")
        Vault.setStrong(act, true) {}
        repeat(30) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() }
        println("bóveda fuerte: ${Vault.path}  archivos=${Vault.dir.list()?.toList()}")
        assertTrue(Vault.strong && File(Vault.dir, "contrato.pdf").readText() == "secreto" && Vault.path.startsWith(ctx.filesDir.absolutePath))
        Vault.setStrong(act, false) {}
        repeat(30) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() }
        println("de vuelta: ${Vault.path} archivos=${Vault.dir.list()?.toList()}")
        assertTrue(!Vault.strong && File(Vault.dir, "contrato.pdf").exists())
    }
}
