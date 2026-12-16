package com.luisell.bestfiles

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File

/**
 * Cuando otra app (Chrome, el aviso de descargas, WhatsApp...) quiere abrir un archivo, una carpeta o "Descargas",
 * Android puede ofrecer Best Files. Esta pantalla invisible averigua qué archivo es y lo abre en Best Files.
 */
class OpenActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(applicationContext); L.update()
        val i = intent
        val out = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            when {
                i.action == "android.intent.action.VIEW_DOWNLOADS" || i.action == DownloadsHelp.ACTION_DM_VIEW -> out.putExtra("openDir", Sorter.downloads.absolutePath)
                i.data != null -> {
                    val f = OpenFromOutside.toFile(this, i.data!!, i.type)
                    when {
                        f == null -> { android.widget.Toast.makeText(this, L.t("No se pudo abrir ese archivo", "Couldn't open that file"), android.widget.Toast.LENGTH_LONG).show(); finish(); return }
                        f.isDirectory -> out.putExtra("openDir", f.absolutePath)
                        else -> out.putExtra("openPath", f.absolutePath).putExtra("reveal", !f.absolutePath.startsWith(cacheDir.absolutePath))
                    }
                }
                else -> {}
            }
        } catch (_: Exception) {}
        startActivity(out)
        finish()
        overridePendingTransition(0, 0)
    }
}

object DownloadsHelp { const val ACTION_DM_VIEW = "android.intent.action.VIEW_DOWNLOADS" }

object OpenFromOutside {
    private val dirTypes = setOf("vnd.android.document/directory", "resource/folder", "inode/directory", "x-directory/normal")

    /** Convierte lo que manda la otra app en un archivo de verdad (o una copia, si no se puede) */
    fun toFile(c: Context, u: Uri, type: String?): File? {
        if (u.scheme == "file") return u.path?.let { File(it) }
        if (u.scheme != "content") return null
        realPath(c, u, type)?.let { val f = File(it); if (f.exists() && f.canRead()) return f }
        // no se sabe dónde está: buscar por nombre en Descargas, o hacer una copia
        val name = try { c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cur -> if (cur.moveToFirst()) cur.getString(0) to cur.getLong(1) else null } } catch (_: Exception) { null }
        if (name != null) {
            val inDl = File(Sorter.downloads, name.first)
            if (inDl.exists() && (name.second <= 0 || inDl.length() == name.second)) return inDl
        }
        if (type != null && type in dirTypes) return null
        return try {
            val dir = File(c.cacheDir, "abiertos").apply { mkdirs(); listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.deleteRecursively() } }
            val out = File(dir, (name?.first ?: ("archivo_" + System.currentTimeMillis())).replace('/', '_'))
            c.contentResolver.openInputStream(u)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            out
        } catch (_: Exception) { null }
    }

    fun realPath(c: Context, u: Uri, type: String?): String? {
        val root = Environment.getExternalStorageDirectory().absolutePath
        try {
            val seg = u.pathSegments
            val id: String? = when {
                seg.size >= 4 && seg[0] == "tree" && seg[2] == "document" -> seg[3]
                seg.size >= 2 && (seg[0] == "document" || seg[0] == "tree") -> seg[1]
                else -> null
            }
            if (id != null) {
                when (u.authority) {
                    "com.android.externalstorage.documents" -> {
                        val (vol, rel) = id.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                        return if (vol.equals("primary", true)) "$root/$rel".trimEnd('/') else "/storage/$vol/$rel".trimEnd('/')
                    }
                    "com.android.providers.downloads.documents" -> {
                        if (id.startsWith("raw:")) return id.removePrefix("raw:")
                        if (id == "downloads") return Sorter.downloads.absolutePath
                        val num = id.substringAfter(':').toLongOrNull()
                        if (id.startsWith("msf:") && num != null) data(c, MediaStore.Files.getContentUri("external"), num)?.let { return it }
                        if (num != null) for (base in listOf("content://downloads/public_downloads", "content://downloads/my_downloads", "content://downloads/all_downloads"))
                            data(c, Uri.parse(base), num)?.let { return it }
                    }
                    "com.android.providers.media.documents" -> {
                        val (t, n) = id.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" }.toLongOrNull() }
                        val base = when (t) { "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI; "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI; "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI; else -> MediaStore.Files.getContentUri("external") }
                        if (n != null) data(c, base, n)?.let { return it }
                    }
                }
            }
        } catch (_: Exception) {}
        // muchas apps (MediaStore, Mis Archivos, algunos navegadores) dan la ruta directo
        try { c.contentResolver.query(u, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { cur -> if (cur.moveToFirst()) cur.getString(0)?.let { if (it.startsWith("/")) return it } } } catch (_: Exception) {}
        // rutas escondidas dentro del enlace (FileProvider de algunas apps: .../external_files/Download/x.apk)
        u.path?.let { p ->
            for (k in listOf("/root/", "/external_files/", "/external/", "/storage_root/", "/external_storage_root/")) {
                val i = p.indexOf(k); if (i >= 0) { val rest = p.substring(i + k.length); val f1 = File(rest.let { if (it.startsWith("storage/") || it.startsWith("sdcard")) "/$it" else "$root/$it" }); if (f1.exists()) return f1.absolutePath }
            }
            if (p.startsWith(root) && File(p).exists()) return p
        }
        return null
    }

    private fun data(c: Context, base: Uri, id: Long): String? = try {
        c.contentResolver.query(android.content.ContentUris.withAppendedId(base, id), arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { cur -> if (cur.moveToFirst()) cur.getString(0) else null }
    } catch (_: Exception) { null }
}

/** Aviso cuando termina una descarga: tocarlo abre el archivo en Best Files */
object DlNotify {
    var on: Boolean
        get() = Prefs.sp.getBoolean("dl_notify", false)
        set(v) { Prefs.sp.edit().putBoolean("dl_notify", v).apply() }
    private val partial = Regex("\\.(crdownload|part|partial|tmp|download|opdownload|downloading)$", RegexOption.IGNORE_CASE)

    /** Busca descargas nuevas y avisa (moved = lo que el ordenador de descargas acaba de mover) */
    @Synchronized fun check(c: Context, moved: List<Pair<File, File>>) {
        val now = System.currentTimeMillis()
        val since = Prefs.sp.getLong("dln_since", 0L).takeIf { it > 0 } ?: run { Prefs.sp.edit().putLong("dln_since", now).apply(); return }
        val fresh = ArrayList<File>()
        moved.forEach { (_, to) -> fresh += to }
        Sorter.downloads.listFiles()?.forEach { f ->
            if (f.isFile && !f.name.startsWith(".") && !partial.containsMatchIn(f.name) && f.length() > 0 && f.lastModified() > since && now - f.lastModified() > 3000) fresh += f
        }
        val done = fresh.distinctBy { it.absolutePath }.filter { it.exists() }
        if (done.isEmpty()) return
        Prefs.sp.edit().putLong("dln_since", done.maxOf { it.lastModified() }.coerceAtMost(now)).apply()
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("descargas", L.t("Descargas listas", "Finished downloads"), NotificationManager.IMPORTANCE_DEFAULT))
        for (f in done.take(5)) {
            val id = 7900 + (f.absolutePath.hashCode() and 0xFF)
            fun pi(extra: String, req: Int) = PendingIntent.getActivity(c, id * 4 + req, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(extra, if (extra == "openDir") f.parent else f.absolutePath).putExtra("reveal", true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val where = f.parentFile!!.absolutePath.removePrefix(Storage.root.absolutePath + "/")
            val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, "descargas") else @Suppress("DEPRECATION") Notification.Builder(c))
                .setSmallIcon(R.drawable.ic_note).setContentTitle(L.t("Descarga lista", "Download finished"))
                .setContentText(f.name + "  ·  " + fmtSize(f.length()) + "  ·  " + where)
                .setContentIntent(pi("openPath", 0)).setAutoCancel(true)
                .addAction(Notification.Action.Builder(null, L.t("Abrir", "Open"), pi("openPath", 1)).build())
                .addAction(Notification.Action.Builder(null, L.t("Ver carpeta", "Show folder"), pi("openDir", 2)).build())
                .build()
            try { nm.notify(id, n) } catch (_: Exception) {}
        }
    }
}

/** Ayuda para dejar Best Files como el explorador que abre las descargas */
object DefaultApp {
    private val others = listOf("com.sec.android.app.myfiles" to "Mis Archivos (Samsung)", "com.google.android.apps.nbu.files" to "Files de Google",
        "com.google.android.documentsui" to "Archivos (Android)", "com.android.documentsui" to "Archivos (Android)", "com.mi.android.globalFileexplorer" to "Administrador de archivos (Xiaomi)")

    /** ¿Ya abre Best Files las descargas? */
    fun isDefault(c: Context): Boolean = try {
        c.packageManager.resolveActivity(Intent(DownloadsHelp.ACTION_DM_VIEW), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == c.packageName
    } catch (_: Exception) { false }

    fun installed(c: Context) = others.filter { (p, _) -> try { c.packageManager.getApplicationInfo(p, 0); true } catch (_: Exception) { false } }.distinctBy { it.second }

    fun show(a: MainActivity) {
        val d = Dlg(a).title(L.t("Explorador predeterminado", "Default file manager"))
        if (isDefault(a)) d.message(L.t("Listo: Best Files ya abre tus descargas.", "Done: Best Files already opens your downloads."))
        d.message(L.t(
            "1. Toca \"Probar ahora\" abajo.\n2. Android te pregunta con qué app abrir. Escoge Best Files y toca \"Siempre\".\n\nDesde ahí, cuando toques una descarga (en el aviso, en Chrome o en otra app), se abre en Best Files.\n\nSi no te pregunta y se abre otra app, es porque esa otra está puesta como \"Siempre\". Toca su botón de abajo, entra a \"Establecer como predeterminada\" (o \"Abrir de forma predeterminada\") y toca \"Borrar\". Luego vuelve y prueba otra vez.",
            "1. Tap \"Try now\" below.\n2. Android asks which app to use. Pick Best Files and tap \"Always\".\n\nFrom then on, tapping a download (in the notification, in Chrome or another app) opens it in Best Files.\n\nIf it doesn't ask and another app opens, that app is set to \"Always\". Tap its button below, go to \"Set as default\" (or \"Open by default\") and tap \"Clear\". Then come back and try again."))
        for ((p, n) in installed(a)) d.option("settings", L.t("Quitar \"$n\" como predeterminada", "Clear defaults of \"$n\"")) {
            try { a.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$p"))) } catch (_: Exception) {}
        }
        d.btn(L.t("Cerrar", "Close"), Pal.sub)
        d.btn(L.t("Probar ahora", "Try now")) {
            try { a.startActivity(Intent(DownloadsHelp.ACTION_DM_VIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { a.toast(L.t("Tu teléfono no dejó abrirlo", "Your phone didn't allow it")) }
        }
        d.show()
    }
}
