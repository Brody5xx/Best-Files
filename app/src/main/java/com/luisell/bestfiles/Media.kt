package com.luisell.bestfiles

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors

/** Categorías del inicio */
enum class Cat(val es: String, val en: String, val icon: String, val color: Int) {
    IMAGES("Imágenes", "Images", "image", 0xFF22B07D.toInt()),
    VIDEOS("Videos", "Videos", "video", 0xFFE5484D.toInt()),
    AUDIO("Audio", "Audio", "audio", 0xFF9B5CF6.toInt()),
    DOCS("Documentos", "Documents", "doc", 0xFF3D7BFF.toInt()),
    BOOKS("Libros", "Books", "book", 0xFFD97706.toInt()),
    APKS("APKs", "APKs", "apk", 0xFF16A34A.toInt()),
    ZIPS("Comprimidos", "Archives", "zip", 0xFFF97316.toInt()),
    DOWNLOADS("Descargas", "Downloads", "download", 0xFF0EA5E9.toInt()),
    APPS("Apps", "Apps", "apps", 0xFF64748B.toInt());
    val title get() = L.t(es, en)
}

object Cats {
    private val uri = MediaStore.Files.getContentUri("external")
    private fun likeExt(exts: Collection<String>) = exts.joinToString(" OR ", "(", ")") { "${MediaStore.Files.FileColumns.DATA} LIKE '%.$it'" }

    private fun selection(c: Cat): String {
        val t = MediaStore.Files.FileColumns.MEDIA_TYPE
        val base = when (c) {
            Cat.IMAGES -> "$t=${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}"
            Cat.VIDEOS -> "$t=${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"
            Cat.AUDIO -> "$t=${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}"
            Cat.DOCS -> likeExt(DOC_EXT + listOf("pdf", "txt", "csv", "md"))
            Cat.BOOKS -> likeExt(BOOK_EXT)
            Cat.APKS -> likeExt(listOf("apk", "apks", "xapk"))
            Cat.ZIPS -> likeExt(ZIP_EXT)
            Cat.DOWNLOADS, Cat.APPS -> "1=0"
        }
        return "($base) AND ${MediaStore.Files.FileColumns.DATA} NOT LIKE '%/.BestFilesTrash/%' AND ${MediaStore.Files.FileColumns.DATA} NOT LIKE '%/.BestFilesVault/%'"
    }

    fun query(ctx: Context, c: Cat, limit: Int = Int.MAX_VALUE): List<FItem> {
        val out = ArrayList<FItem>()
        if (c == Cat.DOWNLOADS || c == Cat.APPS) return out
        val proj = arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED)
        try {
            ctx.contentResolver.query(uri, proj, selection(c), null, "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")?.use { cur ->
                while (cur.moveToNext() && out.size < limit) {
                    val p = cur.getString(0) ?: continue
                    val f = File(p)
                    if (!Prefs.hidden && p.contains("/.")) continue
                    out.add(FItem(f, f.name, false, cur.getLong(1), cur.getLong(2) * 1000))
                }
            }
        } catch (_: Exception) {}
        return out
    }

    fun stats(ctx: Context, c: Cat): Pair<Int, Long> {
        if (c == Cat.DOWNLOADS) {
            val d = File(Storage.root, "Download")
            return (d.list()?.size ?: 0) to Ops.sizeOf(d)
        }
        if (c == Cat.APPS) {
            val apps = try { ctx.packageManager.getInstalledApplications(0).filter { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 } } catch (_: Exception) { emptyList() }
            return apps.size to apps.sumOf { File(it.sourceDir).length() }
        }
        val l = query(ctx, c)
        return l.size to l.sumOf { it.size }
    }

    /** Archivos recientes (fotos, videos, audio y documentos) */
    fun recent(ctx: Context, n: Int): List<FItem> {
        val out = ArrayList<FItem>()
        val t = MediaStore.Files.FileColumns.MEDIA_TYPE
        val sel = "($t IN (1,2,3) OR ${likeExt(DOC_EXT + listOf("pdf", "apk", "zip"))}) AND ${MediaStore.Files.FileColumns.DATA} NOT LIKE '%/.%'"
        val proj = arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED)
        try {
            ctx.contentResolver.query(uri, proj, sel, null, "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")?.use { cur ->
                while (cur.moveToNext() && out.size < n) {
                    val p = cur.getString(0) ?: continue
                    val f = File(p)
                    if (!f.exists()) continue
                    out.add(FItem(f, f.name, false, cur.getLong(1), cur.getLong(2) * 1000))
                }
            }
        } catch (_: Exception) {}
        return out
    }
}

/** Miniaturas (fotos, videos, carátulas, íconos de APK, primera página de PDF) */
object Thumbs {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val exec = Executors.newFixedThreadPool(3)
    private val miss = HashSet<String>()

    fun has(k: Kind) = k == Kind.IMAGE || k == Kind.VIDEO || k == Kind.AUDIO || k == Kind.APK || k == Kind.PDF

    /** Pone la miniatura en el ImageView. onOk se llama solo si hubo imagen. */
    fun load(iv: ImageView, f: File, kind: Kind, px: Int, onOk: (Boolean) -> Unit) {
        val key = "${f.absolutePath}:${f.lastModified()}:$px"
        iv.tag = key
        cache.get(key)?.let { iv.setImageBitmap(it); onOk(false); return }
        synchronized(miss) { if (key in miss) return }
        exec.execute {
            val b = try { make(iv.context, f, kind, px) } catch (_: Throwable) { null }
            if (b == null) synchronized(miss) { miss.add(key) } else cache.put(key, b)
            iv.post { if (iv.tag == key && b != null) { iv.setImageBitmap(b); onOk(true) } }
        }
    }

    fun clear() { cache.evictAll(); synchronized(miss) { miss.clear() } }

    private fun make(ctx: Context, f: File, kind: Kind, px: Int): Bitmap? = when (kind) {
        Kind.IMAGE -> decodeSampled(f, px, px)
        Kind.VIDEO -> if (Build.VERSION.SDK_INT >= 29) ThumbnailUtils.createVideoThumbnail(f, Size(px, px), null)
            else @Suppress("DEPRECATION") ThumbnailUtils.createVideoThumbnail(f.absolutePath, MediaStore.Video.Thumbnails.MINI_KIND)
        Kind.AUDIO -> MediaMetadataRetriever().run {
            try { setDataSource(f.absolutePath); embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = 2 }) } }
            finally { release() }
        }
        Kind.APK -> ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0)?.applicationInfo?.let { ai ->
            ai.sourceDir = f.absolutePath; ai.publicSourceDir = f.absolutePath
            val d = ai.loadIcon(ctx.packageManager)
            val bm = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, px, px); d.draw(Canvas(bm)); bm
        }
        Kind.PDF -> ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                r.openPage(0).use { p ->
                    val w = px; val h = (px * p.height.toFloat() / p.width).toInt().coerceAtLeast(1)
                    val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bm.eraseColor(android.graphics.Color.WHITE)
                    p.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); bm
                }
            }
        }
        else -> null
    }

    /** Abre una foto al tamaño justo (rápido y sin gastar memoria) y la endereza */
    fun decodeSampled(f: File, w: Int, h: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        if (o.outWidth <= 0) return null
        var s = 1
        while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2
        // límite de seguridad: las fotos de 50 o 200 megapíxeles no caben en memoria completas (la app se cerraba)
        while (o.outWidth / s > 4096 || o.outHeight / s > 4096 || (o.outWidth / s).toLong() * (o.outHeight / s) > 13_000_000L) s *= 2
        var bm: Bitmap? = null
        // si aun así falta memoria, se prueba más pequeña
        while (bm == null && s <= 64) {
            bm = try { BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null } catch (_: OutOfMemoryError) { System.gc(); s *= 2; null }
        }
        if (bm == null) return null
        val rot = try {
            when (ExifInterface(f.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) { 0f }
        if (rot == 0f) return bm
        return try {
            Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, Matrix().apply { postRotate(rot) }, true).also { if (it !== bm) bm.recycle() }
        } catch (_: OutOfMemoryError) { bm }
    }
}

/** Abrir, compartir e instalar */
object Open {
    fun uri(c: Context, f: File): Uri = FileProvider.getUriForFile(c, c.packageName + ".files", f)

    /** Abre con otra app, sin ofrecer Best Files (si no, abriría el archivo otra vez aquí, en círculo) */
    fun outside(a: Activity, i: Intent, chooser: Boolean = false) {
        val me = android.content.ComponentName(a, OpenActivity::class.java)
        val def = try { a.packageManager.resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo } catch (_: Exception) { null }
        val others = try { a.packageManager.queryIntentActivities(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY).filter { it.activityInfo.packageName != a.packageName } } catch (_: Exception) { emptyList() }
        val defIsOther = def != null && def.packageName != a.packageName && def.packageName != "android" && others.any { it.activityInfo.packageName == def.packageName && it.activityInfo.name == def.name }
        when {
            !chooser && defIsOther -> a.startActivity(i)
            !chooser && others.size == 1 -> a.startActivity(Intent(i).setClassName(others[0].activityInfo.packageName, others[0].activityInfo.name))
            others.isEmpty() -> throw android.content.ActivityNotFoundException()
            else -> a.startActivity(Intent.createChooser(i, L.t("Abrir con", "Open with")).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(me)))
        }
    }

    fun with(a: Activity, f: File, chooser: Boolean = false) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(a, f), mimeOf(f.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try { outside(a, i, chooser) }
        catch (_: Exception) {
            try { outside(a, Intent(Intent.ACTION_VIEW).setDataAndType(uri(a, f), "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), true) }
            catch (_: Exception) { a.toast(L.t("No hay ninguna app para abrir este archivo", "No app can open this file")) }
        }
    }

    fun bluetooth(a: Activity, files: List<File>) {
        val fs = files.filter { it.isFile }
        if (fs.isEmpty()) { a.toast(L.t("Las carpetas no se pueden enviar. Comprímelas en ZIP primero.", "Folders can't be sent. Zip them first.")); return }
        val uris = ArrayList(fs.map { uri(a, it) })
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        i.type = "*/*"
        i.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.setPackage("com.android.bluetooth")
        try { a.startActivity(i) } catch (_: Exception) { i.setPackage(null); share(a, fs) }
    }

    fun share(a: Activity, files: List<File>) {
        val dirs = files.filter { it.isDirectory }
        // las carpetas se comprimen solas en ZIP y luego se comparten
        if (dirs.isNotEmpty() && a is MainActivity) {
            val out = File(a.cacheDir, "compartir").apply { deleteRecursively(); mkdirs() }
            val zips = ArrayList<File>()
            Ops.run(a, L.t("Preparando para compartir", "Getting ready to share"), { job ->
                for (d in dirs) { val z = File(out, d.name + ".zip"); Ops.zip(listOf(d), z, job); zips.add(z) }
            }) { err -> if (err == null) send(a, files.filter { it.isFile } + zips) }
            return
        }
        send(a, files)
    }

    private fun send(a: Activity, files: List<File>) {
        val fs = files.filter { it.isFile }
        if (fs.isEmpty()) { a.toast(L.t("No hay nada para compartir", "Nothing to share")); return }
        val uris = ArrayList(fs.map { uri(a, it) })
        val mimes = fs.map { mimeOf(it.name) }.distinct()
        val mime = if (mimes.size == 1) mimes[0] else mimes.map { it.substringBefore('/') }.distinct().let { if (it.size == 1) "${it[0]}/*" else "*/*" }
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        i.type = mime
        i.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { a.startActivity(Intent.createChooser(i, L.t("Compartir", "Share"))) } catch (_: Exception) {}
    }
}
