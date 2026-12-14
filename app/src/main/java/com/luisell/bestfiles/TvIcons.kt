package com.luisell.bestfiles

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Íconos y nombres reales de las apps de la TV, sin bajar el APK completo:
 * lee por partes solo lo necesario (manifiesto, recursos y la imagen del ícono)
 * y arma un APK chiquito aquí en el teléfono para que Android lo entienda.
 */
object TvIcons {
    class Info(val label: String, val icon: Bitmap?)

    private class Entry(val name: String, val method: Int, val csize: Long, val usize: Long, val offset: Long)

    private fun dir(c: Context) = File(c.filesDir, "tvicons").apply { mkdirs() }

    /** Lee "len" bytes desde "off" de un archivo de la TV */
    internal var testReader: ((String, Long, Int) -> ByteArray)? = null
    private fun readRemote(path: String, off: Long, len: Int): ByteArray {
        testReader?.let { return it(path, off, len) }
        val cmd = "exec:tail -c +${off + 1} ${Adb.q(path)} | head -c $len"
        return Adb.require().open(cmd).use { it.source.readByteArray() }
    }

    private fun le(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    private fun centralDir(path: String, size: Long): Map<String, Entry> {
        val tailLen = minOf(size, 70_000L).toInt()
        val tail = readRemote(path, size - tailLen, tailLen)
        var i = tail.size - 22
        while (i >= 0 && !(tail[i] == 0x50.toByte() && tail[i + 1] == 0x4b.toByte() && tail[i + 2] == 5.toByte() && tail[i + 3] == 6.toByte())) i--
        if (i < 0) throw IllegalStateException("no zip")
        val e = le(tail); val cdSize = e.getInt(i + 12).toLong() and 0xffffffffL; val cdOff = e.getInt(i + 16).toLong() and 0xffffffffL
        val cd = if (cdOff >= size - tailLen) tail.copyOfRange((cdOff - (size - tailLen)).toInt(), (cdOff - (size - tailLen) + cdSize).toInt()) else readRemote(path, cdOff, cdSize.toInt())
        val b = le(cd)
        val out = HashMap<String, Entry>()
        var p = 0
        while (p + 46 <= cd.size && b.getInt(p) == 0x02014b50) {
            val method = b.getShort(p + 10).toInt() and 0xffff
            val cs = b.getInt(p + 20).toLong() and 0xffffffffL; val us = b.getInt(p + 24).toLong() and 0xffffffffL
            val nl = b.getShort(p + 28).toInt() and 0xffff; val xl = b.getShort(p + 30).toInt() and 0xffff; val cl = b.getShort(p + 32).toInt() and 0xffff
            val lo = b.getInt(p + 42).toLong() and 0xffffffffL
            val name = String(cd, p + 46, nl, Charsets.UTF_8)
            out[name] = Entry(name, method, cs, us, lo)
            p += 46 + nl + xl + cl
        }
        return out
    }

    private fun fetch(path: String, e: Entry): ByteArray {
        val head = readRemote(path, e.offset, 30)
        val h = le(head)
        val start = e.offset + 30 + (h.getShort(26).toInt() and 0xffff) + (h.getShort(28).toInt() and 0xffff)
        val raw = readRemote(path, start, e.csize.toInt())
        if (e.method == 0) return raw
        val inf = Inflater(true); inf.setInput(raw)
        val out = ByteArrayOutputStream(maxOf(e.usize.toInt(), 1024)); val buf = ByteArray(65536)
        while (!inf.finished()) { val n = inf.inflate(buf); if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break; out.write(buf, 0, n) }
        inf.end()
        return out.toByteArray()
    }

    /** Arma un APK mínimo: todo sin comprimir y alineado a 4 bytes */
    private fun writeMini(f: File, parts: Map<String, ByteArray>) {
        var pos = 0L
        val counting = object : java.io.FilterOutputStream(FileOutputStream(f)) {
            override fun write(b: Int) { out.write(b); pos++ }
            override fun write(b: ByteArray, o: Int, l: Int) { out.write(b, o, l); pos += l }
        }
        ZipOutputStream(counting).use { z ->
            for ((name, data) in parts) {
                val e = ZipEntry(name)
                e.method = ZipEntry.STORED; e.size = data.size.toLong(); e.compressedSize = data.size.toLong()
                e.crc = CRC32().apply { update(data) }.value
                val nameLen = name.toByteArray().size
                val r = ((pos + 30 + nameLen) % 4).toInt()
                if (r != 0) {
                    val len = 4 + (4 - r)
                    e.extra = ByteArray(len).also { x -> x[0] = 0x35; x[1] = 0xD9.toByte(); x[2] = (len - 4).toByte(); x[3] = 0 }
                }
                z.putNextEntry(e); z.write(data); z.closeEntry()
            }
        }
    }

    private fun toBitmap(d: Drawable): Bitmap {
        val s = 144
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, s, s); d.draw(Canvas(b)); return b
    }

    /** Devuelve nombre e ícono (los guarda para no repetir) */
    fun get(c: Context, pkg: String): Info? {
        val pathLine = Adb.sh("pm path ${Adb.q(pkg)}").lines().firstOrNull { it.startsWith("package:") } ?: return null
        val path = pathLine.removePrefix("package:").trim()
        val size = Adb.sh("stat -c %s ${Adb.q(path)}").trim().toLongOrNull() ?: return null
        return fromApk(c, pkg, path, size)
    }

    internal fun fromApk(c: Context, pkg: String, path: String, size: Long): Info? {
        val key = "${pkg}_$size"
        val png = File(dir(c), "$key.png"); val meta = File(dir(c), "$key.json")
        if (meta.exists()) {
            val label = try { JSONObject(meta.readText()).optString("label") } catch (_: Exception) { "" }
            return Info(label, if (png.exists()) android.graphics.BitmapFactory.decodeFile(png.absolutePath) else null)
        }
        val entries = centralDir(path, size)
        val parts = LinkedHashMap<String, ByteArray>()
        entries["AndroidManifest.xml"]?.let { parts[it.name] = fetch(path, it) } ?: return null
        entries["resources.arsc"]?.let { parts[it.name] = fetch(path, it) }
        var label = ""; var icon: Bitmap? = null
        try {
            for (attempt in 0 until 10) {
                val mini = File(c.cacheDir, "mini_${pkg}_$attempt.apk")
                writeMini(mini, parts)
                val pm = c.packageManager
                val pi = pm.getPackageArchiveInfo(mini.absolutePath, 0) ?: break
                val ai = pi.applicationInfo ?: break
                ai.sourceDir = mini.absolutePath; ai.publicSourceDir = mini.absolutePath
                if (label.isEmpty()) label = try { ai.loadLabel(pm).toString() } catch (_: Exception) { "" }
                val res = pm.getResourcesForApplication(ai)
                val id = if (ai.icon != 0) ai.icon else ai.banner
                if (id == 0) break
                try {
                    @Suppress("DEPRECATION") val d = res.getDrawable(id)
                    icon = toBitmap(d)
                    break
                } catch (e: Exception) {
                    // el mensaje dice qué archivo falta: lo traemos y probamos otra vez
                    val msg = generateSequence(e as Throwable) { it.cause }.mapNotNull { it.message }.joinToString(" ")
                    val missing = Regex("(res/[^\\s]+)").find(msg)?.groupValues?.get(1)?.trimEnd(',', '.', ')')
                        ?: (try { val tv = android.util.TypedValue(); res.getValue(id, tv, true); tv.string?.toString() } catch (_: Resources.NotFoundException) { null })
                    val ent = missing?.let { entries[it] }
                    if (ent == null || parts.containsKey(ent.name)) break
                    parts[ent.name] = fetch(path, ent)
                }
            }
        } finally { c.cacheDir.listFiles()?.filter { it.name.startsWith("mini_$pkg") }?.forEach { it.delete() } }
        // guardar
        meta.writeText(JSONObject().put("label", label).toString())
        icon?.let { b -> FileOutputStream(png).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return Info(label, icon)
    }
}
