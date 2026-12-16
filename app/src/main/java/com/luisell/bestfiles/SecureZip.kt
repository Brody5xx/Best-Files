package com.luisell.bestfiles

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.File

/** ZIP con contraseña (AES-256): crear y abrir */
object SecureZip {
    fun create(srcs: List<File>, dest: File, pw: CharArray, job: Job) {
        val z = ZipFile(dest, pw)
        z.isRunInThread = true
        val p = ZipParameters().apply { isEncryptFiles = true; encryptionMethod = EncryptionMethod.AES; aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256 }
        job.total = srcs.sumOf { Ops.sizeOf(it, job) }
        for (s in srcs) {
            job.check(); job.current = s.name
            val before = job.done
            if (s.isDirectory) z.addFolder(s, p) else z.addFile(s, p)
            val m = z.progressMonitor
            while (m.state == net.lingala.zip4j.progress.ProgressMonitor.State.BUSY) {
                if (job.cancel) { m.isCancelAllTasks = true; throw Cancelled() }
                job.done = before + m.workCompleted; Thread.sleep(80)
            }
            if (m.result == net.lingala.zip4j.progress.ProgressMonitor.Result.ERROR) throw m.exception ?: java.io.IOException("zip")
            job.done = before + Ops.sizeOf(s, null)
        }
        z.close()
    }

    /** Abrir un ZIP con contraseña sin el motor de 7-Zip */
    fun extract(arc: File, out: File, pw: String?, job: Job) {
        val z = ZipFile(arc, pw?.toCharArray())
        if (z.isEncrypted && pw == null) throw NeedPassword(arc, false)
        try {
            job.total = z.fileHeaders.sumOf { it.uncompressedSize }
            for (h in z.fileHeaders) {
                job.check(); job.current = h.fileName
                val dst = File(out, h.fileName)
                if (!dst.canonicalPath.startsWith(out.canonicalPath)) continue
                z.extractFile(h, out.absolutePath)
                job.done += h.uncompressedSize
            }
        } catch (e: net.lingala.zip4j.exception.ZipException) {
            if (e.type == net.lingala.zip4j.exception.ZipException.Type.WRONG_PASSWORD || e.message?.contains("password", true) == true) throw NeedPassword(arc, true)
            throw e
        } finally { z.close() }
    }
}
