package com.luisell.bestfiles

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.PriorityQueue
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Cifrado de archivos con contraseña (AES de 256 bits + verificación HMAC) */
object Crypt {
    const val EXT = ".bfenc"
    private val MAGIC = "BFENC1".toByteArray()
    private const val HEAD = 6 + 16 + 16 + 16
    class BadPassword : Exception()

    private fun keys(pw: String, salt: ByteArray): Pair<SecretKeySpec, SecretKeySpec> {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pw.toCharArray(), salt, 60000, 512)).encoded
        return SecretKeySpec(k.copyOfRange(0, 32), "AES") to SecretKeySpec(k.copyOfRange(32, 64), "HmacSHA256")
    }

    private fun checkOf(mk: SecretKeySpec) = Mac.getInstance("HmacSHA256").apply { init(mk) }.doFinal("check".toByteArray()).copyOf(16)

    fun isLocked(name: String) = name.lowercase().endsWith(EXT)

    fun encrypt(src: File, pw: String, job: Job): File {
        val dst = Ops.unique(src.parentFile!!, src.name + EXT)
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(16).also { rnd.nextBytes(it) }
        val (ek, mk) = keys(pw, salt)
        val mac = Mac.getInstance("HmacSHA256").apply { init(mk); update(salt); update(iv) }
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply { init(Cipher.ENCRYPT_MODE, ek, IvParameterSpec(iv)) }
        job.current = src.name
        try {
            BufferedOutputStream(FileOutputStream(dst), 256 * 1024).use { o ->
                o.write(MAGIC); o.write(salt); o.write(iv); o.write(checkOf(mk))
                BufferedInputStream(FileInputStream(src)).use { i ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        job.check()
                        val n = i.read(buf); if (n < 0) break
                        val c = cipher.update(buf, 0, n)
                        if (c != null) { mac.update(c); o.write(c) }
                        job.done += n
                    }
                }
                cipher.doFinal()?.let { if (it.isNotEmpty()) { mac.update(it); o.write(it) } }
                o.write(mac.doFinal())
            }
            dst.setLastModified(src.lastModified())
        } catch (e: Throwable) { dst.delete(); throw e }
        return dst
    }

    fun decrypt(src: File, pw: String, job: Job): File {
        val len = src.length()
        if (len < HEAD + 32) throw IOException(L.t("El archivo está dañado", "The file is damaged"))
        val salt = ByteArray(16); val iv = ByteArray(16); val chk = ByteArray(16); val magic = ByteArray(6)
        DataInputStream(FileInputStream(src)).use { it.readFully(magic); it.readFully(salt); it.readFully(iv); it.readFully(chk) }
        if (!magic.contentEquals(MAGIC)) throw IOException(L.t("No es un archivo cifrado por Best Files", "Not a Best Files encrypted file"))
        val (ek, mk) = keys(pw, salt)
        if (!MessageDigest.isEqual(chk, checkOf(mk))) throw BadPassword()
        val dataLen = len - HEAD - 32
        job.total = dataLen * 2; job.current = src.name
        // 1) comprobar que nadie lo cambió
        val mac = Mac.getInstance("HmacSHA256").apply { init(mk); update(salt); update(iv) }
        val tag = ByteArray(32)
        DataInputStream(BufferedInputStream(FileInputStream(src), 256 * 1024)).use { i ->
            i.skipBytes(HEAD)
            val buf = ByteArray(256 * 1024); var left = dataLen
            while (left > 0) { job.check(); val n = i.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) break; mac.update(buf, 0, n); left -= n; job.done += n }
            i.readFully(tag)
        }
        if (!MessageDigest.isEqual(tag, mac.doFinal())) throw IOException(L.t("El archivo está dañado", "The file is damaged"))
        // 2) descifrar
        val dst = Ops.unique(src.parentFile!!, src.name.substring(0, src.name.length - EXT.length).ifEmpty { "archivo" })
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply { init(Cipher.DECRYPT_MODE, ek, IvParameterSpec(iv)) }
        try {
            DataInputStream(BufferedInputStream(FileInputStream(src), 256 * 1024)).use { i ->
                BufferedOutputStream(FileOutputStream(dst), 256 * 1024).use { o ->
                    i.skipBytes(HEAD)
                    val buf = ByteArray(256 * 1024); var left = dataLen
                    while (left > 0) {
                        job.check()
                        val n = i.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n < 0) break
                        cipher.update(buf, 0, n)?.let { o.write(it) }
                        left -= n; job.done += n
                    }
                    cipher.doFinal()?.let { o.write(it) }
                }
            }
            dst.setLastModified(src.lastModified())
        } catch (e: Throwable) { dst.delete(); throw e }
        return dst
    }
}

/** Carpetas favoritas (sin límite) */
object Favs {
    fun list(): List<File> = (Prefs.sp.getString("favs", "") ?: "").split('\n').filter { it.isNotBlank() }.map { File(it) }.filter { it.exists() }
    @Volatile private var set: Set<String>? = null
    /** Rápido, para poner la estrella en cada fila */
    fun has(f: File) = (set ?: (Prefs.sp.getString("favs", "") ?: "").split('\n').filter { it.isNotBlank() }.toSet().also { set = it }).contains(f.absolutePath)
    fun toggle(f: File): Boolean { return if (has(f)) { remove(f); false } else { add(f); true } }
    fun add(f: File) { if (!has(f)) save(list() + f) }
    fun remove(f: File) = save(list().filter { it.absolutePath != f.absolutePath })
    private fun save(l: List<File>) { set = null; Prefs.sp.edit().putString("favs", l.joinToString("\n") { it.absolutePath }).apply() }
}

/** Herramientas que buscan en todo el teléfono */
enum class Find(val es: String, val en: String, val icon: String, val color: Int) {
    RECENT("Recientes", "Recent", "clock", 0xFF0EA5E9.toInt()),
    LARGE("Archivos grandes", "Large files", "chart", 0xFFF97316.toInt()),
    HIDDEN("Ocultos", "Hidden", "hidden", 0xFF8B5CF6.toInt()),
    LOCKED("Cifrados", "Encrypted", "lock", 0xFF10B981.toInt()),
    DUPES("Duplicados", "Duplicates", "copies", 0xFFEC4899.toInt()),
    SIMILAR("Fotos parecidas", "Similar photos", "gallery", 0xFF22B07D.toInt()),
    EMPTY("Carpetas vacías", "Empty folders", "folder", 0xFF64748B.toInt());
    val title get() = L.t(es, en)
}

object Finder {
    private fun skip(p: String, trash: String) = p.endsWith("/Android/data") || p.endsWith("/Android/obb") || p == trash || p == Vault.path

    /** Recorre todo; para cada archivo llama a onFile(archivo, ¿está en carpeta oculta?) */
    private fun walk(ctx: Context, stop: () -> Boolean, onFile: (File, Boolean) -> Unit) {
        val trash = Trash.dir.absolutePath
        val stack = ArrayDeque<Pair<File, Boolean>>()
        (listOf(Storage.root) + Storage.others(ctx)).forEach { stack.add(it to false) }
        while (stack.isNotEmpty() && !stop()) {
            val (d, hid) = stack.removeLast()
            if (skip(d.absolutePath, trash)) continue
            val list = d.listFiles() ?: continue
            val here = hid || d.name.startsWith(".") || list.any { it.name == ".nomedia" }
            for (f in list) if (f.isDirectory) stack.add(f to here) else onFile(f, here)
        }
    }

    /** Huella del archivo: tamaño + principio + final (y todo si es pequeño) */
    private fun fingerprint(f: File): String? = try {
        val md = MessageDigest.getInstance("MD5")
        java.io.RandomAccessFile(f, "r").use { r ->
            val len = r.length(); val buf = ByteArray(64 * 1024)
            if (len <= 4L * 1024 * 1024) { var n: Int; while (r.read(buf).also { n = it } > 0) md.update(buf, 0, n) }
            else { r.readFully(buf); md.update(buf); r.seek(len / 2); r.readFully(buf); md.update(buf); r.seek(len - buf.size); r.readFully(buf); md.update(buf) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Exception) { null }

    /** Carpetas sin ningún archivo adentro (ni en sus subcarpetas) */
    private fun emptyDirs(ctx: Context, stop: () -> Boolean): List<FItem> {
        val out = ArrayList<FItem>()
        val trash = Trash.dir.absolutePath
        fun visit(d: File): Boolean { // true = vacía
            if (stop() || skip(d.absolutePath, trash) || d.name == "Android") return false
            val list = d.listFiles() ?: return false
            var empty = true
            val sub = ArrayList<File>()
            for (f in list) { if (f.isDirectory) { if (visit(f)) sub.add(f) else empty = false } else empty = false }
            if (!empty) sub.forEach { out.add(FItem(it, isDir = true).also { x -> x.count = 0 }) }
            return empty
        }
        for (r in listOf(Storage.root) + Storage.others(ctx)) {
            val l = r.listFiles() ?: continue
            for (f in l) if (f.isDirectory && !f.name.startsWith(".") && visit(f)) out.add(FItem(f, isDir = true).also { x -> x.count = 0 })
        }
        return out.sortedBy { it.path.lowercase() }
    }

    fun load(ctx: Context, t: Find, stop: () -> Boolean): List<FItem> = when (t) {
        Find.EMPTY -> emptyDirs(ctx, stop)
        Find.DUPES -> {
            val bySize = HashMap<Long, MutableList<File>>()
            walk(ctx, stop) { f, _ -> val l = f.length(); if (l >= 1024 && f.name != ".nomedia") bySize.getOrPut(l) { ArrayList() }.add(f) }
            val out = ArrayList<FItem>()
            var group = 0
            for ((_, files) in bySize.entries.sortedByDescending { it.key }) {
                if (stop() || files.size < 2) continue
                val byHash = files.groupBy { fingerprint(it) }
                for ((h, same) in byHash) {
                    if (h == null || same.size < 2) continue
                    group++
                    same.sortedBy { it.lastModified() }.forEach { out.add(FItem(it, isDir = false, extra = group)) }
                }
                if (out.size > 5000) break
            }
            out
        }
        Find.SIMILAR -> Similar.find(ctx, stop)
        Find.RECENT -> Cats.recent(ctx, 300)
        Find.LARGE -> {
            val q = PriorityQueue<File>(compareBy { it.length() })
            walk(ctx, stop) { f, _ -> if (f.length() >= 10L * 1024 * 1024) { q.add(f); if (q.size > 200) q.poll() } }
            q.toList().sortedByDescending { it.length() }.map { FItem(it, isDir = false) }
        }
        Find.HIDDEN -> {
            val out = ArrayList<FItem>()
            walk(ctx, { stop() || out.size >= 5000 }) { f, hid ->
                if (hid && f.name != ".nomedia") {
                    val k = kindOf(f.name, false)
                    if (k == Kind.IMAGE || k == Kind.VIDEO || k == Kind.AUDIO) out.add(FItem(f, isDir = false))
                }
            }
            out.sortedByDescending { it.modified }
        }
        Find.LOCKED -> {
            val out = ArrayList<FItem>()
            walk(ctx, { stop() || out.size >= 5000 }) { f, _ -> if (Crypt.isLocked(f.name)) out.add(FItem(f, isDir = false)) }
            out.sortedByDescending { it.modified }
        }
    }
}


/**
 * Fotos parecidas: cada foto se achica a 9x8 puntos en gris y se saca su "huella" (64 bits).
 * Dos fotos con huellas casi iguales se ven casi iguales (ráfagas, copias reenviadas, la misma foto en otro tamaño).
 * Las huellas se guardan, así la segunda vez es mucho más rápido.
 */
object Similar {
    private class Ph(val path: String, val size: Long, val mod: Long, val w: Int, val h: Int, var hash: Long = 0L, var ok: Boolean = false)

    private fun dhash(b: android.graphics.Bitmap): Long {
        val s = android.graphics.Bitmap.createScaledBitmap(b, 9, 8, true)
        var h = 0L
        for (y in 0 until 8) {
            var prev = -1
            for (x in 0 until 9) {
                val c = s.getPixel(x, y)
                val g = ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000
                if (x > 0) { h = h shl 1; if (g > prev) h = h or 1L }
                prev = g
            }
        }
        if (s !== b) s.recycle()
        return h
    }

    private fun thumb(ctx: Context, id: Long, path: String): android.graphics.Bitmap? = try {
        if (android.os.Build.VERSION.SDK_INT >= 29) ctx.contentResolver.loadThumbnail(android.content.ContentUris.withAppendedId(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id), android.util.Size(64, 64), null)
        else {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(path, o)
            var ss = 1; while (o.outWidth / (ss * 2) >= 64 && o.outHeight / (ss * 2) >= 64) ss *= 2
            android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = ss })
        }
    } catch (_: Throwable) { null }

    fun find(ctx: Context, stop: () -> Boolean): List<FItem> {
        val trash = Trash.dir.absolutePath; val vault = Vault.path
        val items = ArrayList<Ph>(); val ids = ArrayList<Long>()
        val proj = arrayOf(android.provider.MediaStore.Images.Media._ID, android.provider.MediaStore.Images.Media.DATA, android.provider.MediaStore.Images.Media.SIZE,
            android.provider.MediaStore.Images.Media.DATE_MODIFIED, android.provider.MediaStore.Images.Media.WIDTH, android.provider.MediaStore.Images.Media.HEIGHT)
        try {
            ctx.contentResolver.query(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, null, null, android.provider.MediaStore.Images.Media.DATE_MODIFIED + " DESC")?.use { c ->
                while (c.moveToNext() && items.size < 15000) {
                    val p = c.getString(1) ?: continue
                    if (p.startsWith(trash) || p.startsWith(vault) || p.contains("/.")) continue
                    val sz = c.getLong(2); if (sz < 8 * 1024) continue
                    items.add(Ph(p, sz, c.getLong(3), c.getInt(4), c.getInt(5))); ids.add(c.getLong(0))
                }
            }
        } catch (_: Exception) {}
        // huellas guardadas
        val cacheF = File(ctx.filesDir, "huellas.txt")
        val cache = HashMap<String, Long>()
        try { cacheF.forEachLine { l -> val i = l.lastIndexOf('|'); if (i > 0) cache[l.substring(0, i)] = l.substring(i + 1).toLongOrNull() ?: return@forEachLine } } catch (_: Exception) {}
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        for ((n, ph) in items.withIndex()) {
            val key = "${ph.path}|${ph.size}|${ph.mod}"
            val got = cache[key]
            if (got != null) { ph.hash = got; ph.ok = true; continue }
            pool.execute {
                if (stop()) return@execute
                val b = thumb(ctx, ids[n], ph.path) ?: return@execute
                ph.hash = dhash(b); ph.ok = true; b.recycle()
            }
        }
        pool.shutdown(); pool.awaitTermination(30, java.util.concurrent.TimeUnit.MINUTES)
        if (stop()) return emptyList()
        try { cacheF.bufferedWriter().use { w -> for (ph in items) if (ph.ok) { w.write("${ph.path}|${ph.size}|${ph.mod}|${ph.hash}"); w.newLine() } } } catch (_: Exception) {}

        // agrupar: casi iguales siempre; un poco distintas solo si se tomaron con pocos minutos de diferencia
        val ok = items.filter { it.ok }
        val parent = IntArray(ok.size) { it }
        fun root(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        for (i in ok.indices) {
            if (i % 500 == 0 && stop()) return emptyList()
            val a = ok[i]
            val ra = if (a.w > 0 && a.h > 0) a.w.toFloat() / a.h else 0f
            for (j in i + 1 until ok.size) {
                val b = ok[j]
                val d = java.lang.Long.bitCount(a.hash xor b.hash)
                if (d > 8) continue
                val rb = if (b.w > 0 && b.h > 0) b.w.toFloat() / b.h else 0f
                if (ra > 0 && rb > 0 && Math.abs(ra - rb) > 0.08f && Math.abs(ra - 1 / rb) > 0.08f) continue
                if (d <= 4 || Math.abs(a.mod - b.mod) <= 600) { val x = root(i); val y = root(j); if (x != y) parent[x] = y }
            }
        }
        val groups = ok.indices.groupBy { root(it) }.values.filter { it.size > 1 }
            .map { g -> g.map { ok[it] }.sortedWith(compareByDescending<Ph> { it.w.toLong() * it.h }.thenByDescending { it.size }) }
            .sortedByDescending { g -> g.drop(1).sumOf { it.size } }
        val out = ArrayList<FItem>()
        var gnum = 0
        for (g in groups) { gnum++; for (ph in g) out.add(FItem(File(ph.path), isDir = false, extra = gnum)); if (out.size > 5000) break }
        return out
    }
}

/** Todos los favoritos juntos (con su estrella) */
object FavsScreen {
    fun make(a: MainActivity): FilesScreen = FilesScreen(a, Mode.Items(L.t("Favoritos", "Favorites"),
        Favs.list().sortedWith(compareBy<java.io.File> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }).map { FItem(it) }))
}
