package com.luisell.bestfiles

import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PruebaCapturaAppTest {
    @Test fun capturas() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        Prefs.init(ctx); Prefs.sp.edit().putInt("lang", 1).apply(); L.update()
        val names = mapOf(
            "/storage/emulated/0/DCIM/Screenshots/Screenshot_20261217_205400_Instagram.jpg" to "instagram",
            "/storage/emulated/0/DCIM/Screenshots/Screenshot_20261217_205400_WhatsApp.jpg" to "whatsapp",
            "/storage/emulated/0/Pictures/Screenshots/Screenshot_20261217-205400.png" to null,
            "/storage/emulated/0/DCIM/Screenshots/Screenshot_2026-12-17-20-54-00-123_com.instagram.android.jpg" to "instagram",
            "/storage/emulated/0/Pictures/Screenshots/Screenshot_20261217-205400_Chrome.png" to "chrome",
        )
        names.forEach { (p, want) -> println("${p.substringAfterLast('/')} -> ${TempMedia.appOf(p)}") ; assertEquals(want, TempMedia.appOf(p)) }
        assertTrue(TempMedia.hides("instagram")); assertFalse(TempMedia.hides("whatsapp"))
        TempMedia.learnHides("threads"); assertTrue(TempMedia.hides("threads"))

        // una captura de Instagram: se pregunta con notificación (sin panel)
        shadowOf(ctx).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val svc = Robolectric.buildService(MediaWatchService::class.java).create().get()
        val dir = File(Storage.root, "DCIM/Screenshots").apply { mkdirs() }
        val f = File(dir, "Screenshot_20261217_205400_Instagram.jpg").apply { writeBytes(ByteArray(100)) }
        val q = ReflectionHelpers.getField<ArrayDeque<Pair<File, TempMedia.Type>>>(svc, "queue")
        q.add(f to TempMedia.Type.SHOT)
        ReflectionHelpers.callInstanceMethod<Unit>(svc, "showNext")
        shadowOf(Looper.getMainLooper()).idle()
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = shadowOf(nm).allNotifications.firstOrNull { it.actions?.size == 3 }
        println("Instagram -> notificación: ${n?.extras?.getString("android.title")}  botones: ${n?.actions?.map { it.title }}  panel: ${ReflectionHelpers.getField<Any?>(svc, "panel")}")
        assertNotNull(n)
        assertNull(ReflectionHelpers.getField<Any?>(svc, "panel"))
    }
}
