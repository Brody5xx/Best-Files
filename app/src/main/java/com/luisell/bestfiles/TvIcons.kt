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

    private const val VERSION = 3
    private val mem = HashMap<String, Info>()

    /** Lo que ya está guardado, al instante (sin preguntarle a la TV) */
    fun quick(c: Context, pkg: String): Info? {
        mem[pkg]?.let { return it }
        val m = dir(c).listFiles()?.filter { it.name.startsWith(pkg + "_") && it.name.endsWith(".json") }?.maxByOrNull { it.lastModified() } ?: return null
        val png = File(m.path.removeSuffix(".json") + ".png")
        val label = try { JSONObject(m.readText()).optString("label") } catch (_: Exception) { "" }
        return Info(label, if (png.exists()) android.graphics.BitmapFactory.decodeFile(png.absolutePath) else null)
    }

    /** El ícono con el "tema" de la app (algunos íconos usan colores del tema y sin él fallan) */
    private fun themed(res: android.content.res.Resources, ai: android.content.pm.ApplicationInfo, id: Int): Drawable {
        val th = res.newTheme()
        if (ai.theme != 0) try { th.applyStyle(ai.theme, true) } catch (_: Exception) {}
        return try { res.getDrawable(id, th) } catch (e: Exception) { @Suppress("DEPRECATION") try { res.getDrawable(id) } catch (_: Exception) { throw e } }
    }

    /** Devuelve nombre e ícono (los guarda para no repetir) */
    fun get(c: Context, pkg: String): Info? {
        val paths = Adb.sh("pm path ${Adb.q(pkg)}").lines().filter { it.startsWith("package:") }.map { it.removePrefix("package:").trim() }
        if (paths.isEmpty()) return null
        val sizes = Adb.sh("stat -c %s " + paths.joinToString(" ") { Adb.q(it) }).lines().mapNotNull { it.trim().toLongOrNull() }
        if (sizes.size != paths.size) return null
        return fromApks(c, pkg, paths.zip(sizes)) { remote, local -> Adb.require().pull(local, remote) }
    }

    internal fun fromApk(c: Context, pkg: String, path: String, size: Long) = fromApks(c, pkg, listOf(path to size), null)

    private class Apk(val path: String, val size: Long) {
        var entries: Map<String, Entry> = emptyMap()
        val parts = LinkedHashMap<String, ByteArray>()
    }

    /** base.apk + partes (las apps de Google Play vienen en varias partes y el ícono suele estar en la parte de pantalla) */
    internal fun fromApks(c: Context, pkg: String, list: List<Pair<String, Long>>, pull: ((String, File) -> Unit)?): Info? {
        val key = "${pkg}_${list.first().second}"
        val png = File(dir(c), "$key.png"); val meta = File(dir(c), "$key.json")
        if (meta.exists()) {
            val m = try { JSONObject(meta.readText()) } catch (_: Exception) { JSONObject() }
            val has = png.exists()
            if (has || m.optInt("v") >= VERSION) return Info(m.optString("label"), if (has) android.graphics.BitmapFactory.decodeFile(png.absolutePath) else null)
        }
        val apks = list.map { (p, sz) -> Apk(p, sz) }
        val base = apks.first()
        base.entries = centralDir(base.path, base.size)
        base.entries["AndroidManifest.xml"]?.let { base.parts[it.name] = fetch(base.path, it) } ?: return null
        base.entries["resources.arsc"]?.let { base.parts[it.name] = fetch(base.path, it) }
        // partes de configuración (densidad de pantalla, idioma...): su manifiesto y sus recursos
        for (sp in apks.drop(1)) {
            try {
                sp.entries = centralDir(sp.path, sp.size)
                val name = sp.path.substringAfterLast('/')
                val useful = name.contains("dpi") || name.contains("config") || sp.size < 3_000_000
                if (!useful) continue
                sp.entries["AndroidManifest.xml"]?.let { sp.parts[it.name] = fetch(sp.path, it) }
                sp.entries["resources.arsc"]?.let { sp.parts[it.name] = fetch(sp.path, it) }
            } catch (_: Exception) {}
        }
        val splits = apks.drop(1).filter { it.parts.containsKey("resources.arsc") }
        var label = ""; var icon: Bitmap? = null
        val pm = c.packageManager
        val fileRe = Regex("([\\w./+-]+\\.(?:png|webp|xml|jpg|jpeg))")
        try {
            for (attempt in 0 until 14) {
                val mini = File(c.cacheDir, "mini_${pkg}_$attempt.apk")
                writeMini(mini, base.parts)
                val splitFiles = splits.mapIndexed { i, sp -> File(c.cacheDir, "mini_${pkg}_${attempt}_s$i.apk").also { writeMini(it, sp.parts) } }
                @Suppress("DEPRECATION")
                val pi = pm.getPackageArchiveInfo(mini.absolutePath, android.content.pm.PackageManager.GET_ACTIVITIES) ?: break
                val ai = pi.applicationInfo ?: break
                ai.sourceDir = mini.absolutePath; ai.publicSourceDir = mini.absolutePath
                if (splitFiles.isNotEmpty()) { ai.splitSourceDirs = splitFiles.map { it.absolutePath }.toTypedArray(); ai.splitPublicSourceDirs = ai.splitSourceDirs }
                if (label.isEmpty()) label = try { ai.loadLabel(pm).toString() } catch (_: Exception) { "" }
                val res = try { pm.getResourcesForApplication(ai) } catch (_: Exception) { break }
                val id = listOf(ai.icon, ai.banner).firstOrNull { it != 0 }
                    ?: pi.activities?.firstNotNullOfOrNull { a -> listOf(a.icon, a.banner).firstOrNull { it != 0 } } ?: break
                try {
                    icon = toBitmap(themed(res, ai, id))
                    break
                } catch (e: Exception) {
                    // el mensaje dice qué archivo falta: lo buscamos en todas las partes y probamos otra vez
                    val msg = generateSequence(e as Throwable) { it.cause }.mapNotNull { it.message }.joinToString(" ")
                    val cands = fileRe.findAll(msg).map { it.groupValues[1] }.toMutableList()
                    try { val tv = android.util.TypedValue(); res.getValue(id, tv, true); tv.string?.toString()?.let { cands.add(it) } } catch (_: Exception) {}
                    var added = false
                    for (cand in cands) {
                        val owner = apks.firstOrNull { a -> a.entries.containsKey(cand) && !a.parts.containsKey(cand) && (a === base || a in splits) } ?: continue
                        owner.parts[cand] = fetch(owner.path, owner.entries[cand]!!); added = true; break
                    }
                    if (!added) break
                }
            }
            // último recurso: si la app es chica, bajarla completa (solo para sacar el ícono)
            if (icon == null && pull != null && list.sumOf { it.second } < 160_000_000L) {
                val tmp = File(c.cacheDir, "fullicon").apply { deleteRecursively(); mkdirs() }
                try {
                    val files = list.mapIndexed { i, (p, _) -> File(tmp, if (i == 0) "base.apk" else "s$i.apk").also { pull(p, it) } }
                    @Suppress("DEPRECATION")
                    val pi = pm.getPackageArchiveInfo(files[0].absolutePath, android.content.pm.PackageManager.GET_ACTIVITIES)
                    pi?.applicationInfo?.let { ai ->
                        ai.sourceDir = files[0].absolutePath; ai.publicSourceDir = ai.sourceDir
                        if (files.size > 1) { ai.splitSourceDirs = files.drop(1).map { it.absolutePath }.toTypedArray(); ai.splitPublicSourceDirs = ai.splitSourceDirs }
                        if (label.isEmpty()) label = ai.loadLabel(pm).toString()
                        val id = listOf(ai.icon, ai.banner).firstOrNull { it != 0 } ?: pi.activities?.firstNotNullOfOrNull { a -> listOf(a.icon, a.banner).firstOrNull { it != 0 } }
                        if (id != null) icon = try { toBitmap(themed(pm.getResourcesForApplication(ai), ai, id)) } catch (_: Exception) { toBitmap(ai.loadIcon(pm)) }
                    }
                } catch (_: Exception) {} finally { tmp.deleteRecursively() }
            }
        } finally { c.cacheDir.listFiles()?.filter { it.name.startsWith("mini_$pkg") }?.forEach { it.delete() } }
        meta.writeText(JSONObject().put("label", label).put("v", VERSION).toString())
        icon?.let { b -> FileOutputStream(png).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return Info(label, icon).also { mem[pkg] = it }
    }
}
