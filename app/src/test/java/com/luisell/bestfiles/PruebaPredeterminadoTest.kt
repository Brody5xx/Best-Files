package com.luisell.bestfiles

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Looper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "es")
class PruebaPredeterminadoTest {
    private fun idle() { repeat(5) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)) } }
    @Test fun todo() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).putInt("lang", 1).apply(); L.update()
        val root = Storage.root.absolutePath
        val dl = Sorter.downloads.apply { mkdirs() }
        val pdf = File(dl, "factura.pdf").apply { writeText("%PDF-1.4 prueba") }
        // 1) convertir enlaces de otras apps en archivos
        val cases = listOf(
            "content://com.android.externalstorage.documents/document/primary%3ADownload%2Ffactura.pdf" to "$root/Download/factura.pdf",
            "content://com.android.providers.downloads.documents/document/raw%3A%2Fstorage%2Femulated%2F0%2FDownload%2Fa.apk" to "/storage/emulated/0/Download/a.apk",
            "content://com.android.externalstorage.documents/document/1A2B-3C4D%3AMusica%2Fx.mp3" to "/storage/1A2B-3C4D/Musica/x.mp3",
        )
        for ((u, want) in cases) { val got = OpenFromOutside.realPath(ctx, Uri.parse(u), null); println("enlace → $got"); assertEquals(want, got) }
        assertEquals(pdf.absolutePath, OpenFromOutside.toFile(ctx, Uri.fromFile(pdf), "application/pdf")?.absolutePath)
        // 2) "Ver descargas" desde otra app → abre la carpeta Descargas en Best Files
        val oa = Robolectric.buildActivity(OpenActivity::class.java, Intent("android.intent.action.VIEW_DOWNLOADS")).setup().get()
        val n1 = shadowOf(oa).nextStartedActivity
        println("Ver descargas → ${n1.component?.shortClassName}  openDir=${n1.getStringExtra("openDir")}")
        assertEquals(dl.absolutePath, n1.getStringExtra("openDir"))
        // 3) Tocar una descarga (PDF) en otra app → Best Files abre la carpeta y el archivo
        val ob = Robolectric.buildActivity(OpenActivity::class.java, Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2Ffactura.pdf"), "application/pdf")).setup().get()
        val n2 = shadowOf(ob).nextStartedActivity
        println("abrir factura.pdf → openPath=${n2.getStringExtra("openPath")} reveal=${n2.getBooleanExtra("reveal", false)}")
        assertEquals(pdf.absolutePath, n2.getStringExtra("openPath"))
        val act = Robolectric.buildActivity(MainActivity::class.java, n2).setup().visible().get(); idle()
        val screens = act.stack.map { it.javaClass.simpleName }
        val viewer = shadowOf(act).nextStartedActivity
        println("pantallas: $screens  luego abre: ${viewer?.component?.shortClassName}")
        assertTrue(act.stack.last() is FilesScreen); assertEquals("ViewerActivity", viewer?.component?.shortClassName?.removePrefix("."))
        // 4) Aviso cuando termina una descarga
        DlNotify.on = true; Prefs.sp.edit().putLong("dln_since", System.currentTimeMillis() - 60_000).apply()
        val nuevo = File(dl, "foto_viaje.jpg").apply { writeBytes(ByteArray(5000)); setLastModified(System.currentTimeMillis() - 10_000) }
        File(dl, "video.mp4.crdownload").apply { writeBytes(ByteArray(10)); setLastModified(System.currentTimeMillis() - 10_000) }
        pdf.setLastModified(System.currentTimeMillis() - 3_600_000)
        DlNotify.check(ctx, emptyList())
        val ns = shadowOf(ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).allNotifications
        val texts = ns.map { shadowOf(it).contentTitle.toString() + ": " + shadowOf(it).contentText }
        println("avisos: $texts  botones: ${ns.firstOrNull()?.actions?.map { it.title }}")
        assertEquals(1, ns.size); assertTrue(texts[0].contains("foto_viaje.jpg"))
        // 5) Best Files no se ofrece a sí misma al mandar un archivo a otra app
        val spm = shadowOf(ctx.packageManager)
        spm.addActivityIfNotPresent(ComponentName("com.otra.visor", "com.otra.visor.Ver"))
        spm.addIntentFilterForActivity(ComponentName("com.otra.visor", "com.otra.visor.Ver"), IntentFilter(Intent.ACTION_VIEW).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataType("*/*") })
        val raro = File(dl, "datos.xyz").apply { writeText("x") }
        Open.with(act, raro)
        val out = shadowOf(act).nextStartedActivity
        val target = out.component?.packageName ?: (out.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { "selector" } ?: "?")
        println("abrir archivo raro → va a: $target (excluye Best Files: ${out.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)?.size ?: 0})")
        assertNotEquals(ctx.packageName, out.component?.packageName)
    }
}
