package com.luisell.bestfiles

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File
import java.util.zip.ZipFile

/**
 * Instalar en el teléfono apps que vienen en varias partes (.apks y .xapk),
 * como las que se comparten desde la pantalla de Apps.
 */
object PhoneInstall {
    fun isBundle(f: File) = extOf(f.name) in setOf("apks", "xapk", "apkm")

    fun install(a: MainActivity, f: File) {
        if (!isBundle(f)) { Open.with(a, f); return }
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            Dlg(a).title(L.t("Permitir instalar apps", "Allow installing apps"))
                .message(L.t("Para instalar esta app, Android pide que permitas a Best Files instalar apps. Actívalo y vuelve a tocar el archivo.", "To install this app, Android asks you to allow Best Files to install apps. Turn it on and tap the file again."))
                .btn(L.t("Ahora no", "Not now"), Pal.sub)
                .btn(L.t("Permitir", "Allow")) { try { a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + a.packageName))) } catch (_: Exception) {} }.show()
            return
        }
        var err: String? = null
        Ops.run(a, L.t("Preparando la instalación", "Preparing the install"), { job ->
            val pi = a.packageManager.packageInstaller
            ZipFile(f).use { z ->
                val apks = z.entries().toList().filter { !it.isDirectory && it.name.endsWith(".apk", true) }
                if (apks.isEmpty()) throw java.io.IOException(L.t("Este archivo no tiene apps adentro", "This file has no apps inside"))
                job.total = apks.sumOf { it.size.coerceAtLeast(0) }
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    for (e in apks) {
                        s.openWrite(e.name.substringAfterLast('/'), 0, e.size).use { out ->
                            z.getInputStream(e).use { inp -> val buf = ByteArray(1 shl 16); while (true) { job.check(); val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); job.done += n } }
                            s.fsync(out)
                        }
                    }
                    // .xapk puede traer datos extra del juego (OBB)
                    for (e in z.entries().toList().filter { !it.isDirectory && it.name.startsWith("Android/obb/") }) {
                        val dst = File(Storage.root, e.name).apply { parentFile?.mkdirs() }
                        z.getInputStream(e).use { inp -> dst.outputStream().use { inp.copyTo(it) } }
                    }
                    val cb = PendingIntent.getBroadcast(a, id, Intent(a, InstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
                    s.commit(cb.intentSender)
                }
            }
        }) { e -> if (e != null) err = e.message }
    }
}

/** Android avisa aquí cómo fue la instalación (y si hay que confirmar) */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Prefs.init(c.applicationContext); L.update()
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { c.startActivity(confirm) } catch (_: Exception) {}
            }
            PackageInstaller.STATUS_SUCCESS -> android.widget.Toast.makeText(c, L.t("App instalada", "App installed"), android.widget.Toast.LENGTH_LONG).show()
            else -> android.widget.Toast.makeText(c, L.t("No se pudo instalar: ", "Couldn't install: ") + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""), android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
