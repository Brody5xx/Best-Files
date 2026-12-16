package com.luisell.bestfiles

import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/** El comprimido tiene contraseña (wrong = la que pusiste no sirve) */
class NeedPassword(val arc: File, val wrong: Boolean) : IOException(if (wrong) L.t("La contraseña no es correcta", "Wrong password") else L.t("Este archivo tiene contraseña", "This file has a password"))

/** Extraer comprimidos: ZIP, RAR, 7z, TAR, GZ, BZ2, XZ */
object Extract {
    /** Contraseñas que el usuario escribió (por archivo), solo mientras la app está abierta */
    val passwords = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile private var nativeOk: Boolean? = null
    /** El motor de 7-Zip (código nativo). En algunos aparatos raros podría no cargar: entonces se usa el plan B. */
    fun native(): Boolean {
        nativeOk?.let { return it }
        val ok = try { net.sf.sevenzipjbinding.SevenZip.initSevenZipFromPlatformJAR(); true } catch (_: Throwable) { false }
        nativeOk = ok; return ok
    }

    /** Extrae con el motor de 7-Zip: RAR (también RAR5), 7z y ZIP, con o sin contraseña */
    fun with7z(arc: File, out: File, job: Job) {
        val pw = passwords[arc.absolutePath]
        var asked = false
        java.io.RandomAccessFile(arc, "r").use { raf ->
            val cb = object : net.sf.sevenzipjbinding.IArchiveOpenCallback, net.sf.sevenzipjbinding.ICryptoGetTextPassword {
                override fun setTotal(files: Long?, bytes: Long?) {}
                override fun setCompleted(files: Long?, bytes: Long?) {}
                override fun cryptoGetTextPassword(): String { if (pw == null) { asked = true; throw net.sf.sevenzipjbinding.SevenZipException("password") }; return pw }
            }
            val ia = try { net.sf.sevenzipjbinding.SevenZip.openInArchive(null, net.sf.sevenzipjbinding.impl.RandomAccessFileInStream(raf), cb) }
                catch (e: net.sf.sevenzipjbinding.SevenZipException) {
                    if (asked) throw NeedPassword(arc, false)
                    if (pw != null) throw NeedPassword(arc, true)
                    throw IOException(L.t("El archivo está dañado o no se reconoce", "The file is damaged or not recognized"))
                }
            ia.use { a ->
                val items = a.simpleInterface.archiveItems
                job.total = items.sumOf { (it.size ?: 0L).coerceAtLeast(0L) }
                for (it in items) {
                    job.check()
                    val f = safe(out, (it.path ?: continue).replace('\\', '/')) ?: continue
                    if (it.isFolder) { f.mkdirs(); continue }
                    if (it.isEncrypted && pw == null) throw NeedPassword(arc, false)
                    f.parentFile?.mkdirs(); job.current = f.name
                    var cancelled = false
                    val res = FileOutputStream(f).use { o ->
                        it.extractSlow({ data -> if (job.cancel) { cancelled = true; throw net.sf.sevenzipjbinding.SevenZipException("cancel") }; o.write(data); job.done += data.size; data.size }, pw ?: "")
                    }
                    if (cancelled) throw Cancelled()
                    if (res != net.sf.sevenzipjbinding.ExtractOperationResult.OK) {
                        f.delete()
                        if (it.isEncrypted || res.name.contains("PASSWORD")) throw NeedPassword(arc, pw != null)
                        throw IOException(L.t("Parte dañada: ", "Damaged part: ") + f.name)
                    }
                    it.lastWriteTime?.let { d -> f.setLastModified(d.time) }
                }
            }
        }
    }
    fun canExtract(name: String): Boolean {
        val n = name.lowercase()
        return listOf(".zip", ".rar", ".7z", ".tar", ".tgz", ".gz", ".bz2", ".xz").any { n.endsWith(it) } || zipLike.any { n.endsWith(it) }
    }

    /** Archivos que por dentro son un ZIP (APK, documentos de Office, libros...) */
    private val zipLike = listOf(".apk", ".apks", ".xapk", ".apkm", ".aab", ".jar", ".epub", ".docx", ".xlsx", ".pptx", ".odt", ".ods", ".odp", ".cbz")

    private fun baseName(name: String): String {
        val n = name.lowercase()
        for (e in listOf(".tar.gz", ".tar.bz2", ".tar.xz")) if (n.endsWith(e)) return name.substring(0, name.length - e.length)
        return name.substringBeforeLast('.')
    }

    private fun safe(out: File, entry: String): File? {
        val f = File(out, entry)
        val c = f.canonicalPath; val o = out.canonicalPath
        return if (c == o || c.startsWith("$o/")) f else null
    }

    private fun save(i: InputStream, f: File, job: Job) {
        f.parentFile?.mkdirs()
        job.current = f.name
        FileOutputStream(f).use { o ->
            val buf = ByteArray(256 * 1024)
            while (true) { job.check(); val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); job.done += n }
        }
    }

    fun run(arc: File, parent: File, job: Job): File {
        val n = arc.name.lowercase()
        if (n.endsWith(".zip") || zipLike.any { n.endsWith(it) }) {
            // ¿tiene contraseña? (se mira solo el índice del ZIP, es rápido)
            val locked = try { org.apache.commons.compress.archivers.zip.ZipFile(arc).use { z -> z.entries.asSequence().any { it.generalPurposeBit.usesEncryption() } } } catch (_: Exception) { false }
            if (!locked && passwords[arc.absolutePath] == null) return Ops.unzip(arc, parent, job)
            if (!native()) throw IOException(L.t("Este ZIP tiene contraseña y tu teléfono no puede abrirlo", "This ZIP has a password and your phone can't open it"))
            val out = Ops.unique(parent, arc.name.substringBeforeLast('.')); out.mkdirs()
            try { with7z(arc, out, job) } catch (e: Throwable) { out.deleteRecursively(); throw e }
            return out
        }
        val single = (n.endsWith(".gz") && !n.endsWith(".tar.gz")) || (n.endsWith(".bz2") && !n.endsWith(".tar.bz2")) || (n.endsWith(".xz") && !n.endsWith(".tar.xz"))
        if (single) {
            val out = Ops.unique(parent, baseName(arc.name))
            job.total = arc.length() * 3
            try { open(arc).use { save(it, out, job) } } catch (e: Throwable) { out.delete(); throw e }
            return out
        }
        val out = Ops.unique(parent, baseName(arc.name)); out.mkdirs()
        try {
            when {
                (n.endsWith(".rar") || n.endsWith(".7z")) && native() -> with7z(arc, out, job)
                n.endsWith(".7z") -> SevenZFile(arc).use { z ->
                    job.total = z.entries.sumOf { maxOf(it.size, 0L) }
                    while (true) {
                        val e = z.nextEntry ?: break
                        val f = safe(out, e.name) ?: continue
                        if (e.isDirectory) { f.mkdirs(); continue }
                        val stream = object : InputStream() {
                            override fun read() = z.read()
                            override fun read(b: ByteArray, off: Int, len: Int) = z.read(b, off, len)
                        }
                        save(stream, f, job)
                    }
                }
                n.endsWith(".rar") -> {
                    val r = try { com.github.junrar.Archive(arc) } catch (e: com.github.junrar.exception.UnsupportedRarV5Exception) {
                        throw IOException(L.t("Este RAR es versión 5. Todavía no se puede abrir; prueba con otra app o pide el archivo en ZIP.", "This is a RAR5 file. It can't be opened yet; try another app or ask for a ZIP."))
                    }
                    r.use { ar ->
                        if (ar.isEncrypted) throw IOException(L.t("Este RAR tiene contraseña", "This RAR is password protected"))
                        job.total = ar.fileHeaders.sumOf { it.fullUnpackSize }
                        for (h in ar.fileHeaders) {
                            job.check()
                            val name = h.fileName.replace('\\', '/')
                            val f = safe(out, name) ?: continue
                            if (h.isDirectory) { f.mkdirs(); continue }
                            f.parentFile?.mkdirs(); job.current = f.name
                            FileOutputStream(f).use { ar.extractFile(h, it) }
                            job.done += h.fullUnpackSize
                        }
                    }
                }
                else -> {
                    job.total = arc.length() * 2
                    val tin: ArchiveInputStream = TarArchiveInputStream(if (n.endsWith(".tar")) BufferedInputStream(FileInputStream(arc)) else open(arc))
                    tin.use { t ->
                        while (true) {
                            val e = t.nextEntry ?: break
                            val f = safe(out, e.name) ?: continue
                            if (e.isDirectory) { f.mkdirs(); continue }
                            save(t, f, job)
                        }
                    }
                }
            }
        } catch (e: Throwable) { if (e is Cancelled || e is NeedPassword || (out.list()?.isEmpty() != false)) out.deleteRecursively(); throw e }
        return out
    }

    private fun open(f: File): InputStream {
        val n = f.name.lowercase(); val b = BufferedInputStream(FileInputStream(f))
        return when {
            n.endsWith(".gz") || n.endsWith(".tgz") -> GzipCompressorInputStream(b, true)
            n.endsWith(".bz2") -> BZip2CompressorInputStream(b, true)
            n.endsWith(".xz") -> XZCompressorInputStream(b, true)
            else -> b
        }
    }
}
