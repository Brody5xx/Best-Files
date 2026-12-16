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

/** Extraer comprimidos: ZIP, RAR, 7z, TAR, GZ, BZ2, XZ */
object Extract {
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
        if (n.endsWith(".zip") || zipLike.any { n.endsWith(it) }) return Ops.unzip(arc, parent, job)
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
        } catch (e: Throwable) { if (e is Cancelled || (out.list()?.isEmpty() != false)) out.deleteRecursively(); throw e }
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
