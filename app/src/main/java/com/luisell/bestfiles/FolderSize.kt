package com.luisell.bestfiles

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Cuánto pesa cada carpeta (con todo lo de adentro).
 * Se calcula en segundo plano, una carpeta a la vez, y se recuerda unos minutos para no repetir.
 */
object FolderSize {
    private class Got(val at: Long, val size: Long, val files: Int)
    private val cache = ConcurrentHashMap<String, Got>()
    private val waiting = ConcurrentHashMap<String, MutableList<(Long) -> Unit>>()
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "tamano-carpetas").apply { priority = Thread.MIN_PRIORITY; isDaemon = true } }
    private const val KEEP = 5 * 60_000L

    var on: Boolean
        get() = Prefs.sp.getBoolean("folderSizes", true)
        set(v) { Prefs.sp.edit().putBoolean("folderSizes", v).apply() }

    /** El peso si ya se sabe (o null) */
    fun cached(f: File): Long? = cache[f.absolutePath]?.takeIf { System.currentTimeMillis() - it.at < KEEP }?.size

    /** Pide el peso; cuando esté listo llama a done (en la pantalla) */
    fun get(f: File, done: (Long) -> Unit) {
        cached(f)?.let { done(it); return }
        val key = f.absolutePath
        val first = waiting.putIfAbsent(key, java.util.Collections.synchronizedList(mutableListOf(done))) == null
        if (!first) { waiting[key]?.add(done); return }
        exec.execute {
            val s = try { measure(f) } catch (_: Throwable) { 0L }
            cache[key] = Got(System.currentTimeMillis(), s, 0)
            val cbs = waiting.remove(key) ?: return@execute
            Ops.main.post { cbs.toList().forEach { it(s) } }
        }
    }

    private fun measure(root: File): Long {
        var total = 0L
        val st = ArrayDeque<File>(); st.add(root)
        while (st.isNotEmpty()) {
            for (c in st.removeLast().listFiles() ?: continue) {
                if (c.isDirectory) { cache[c.absolutePath]?.takeIf { System.currentTimeMillis() - it.at < KEEP }?.let { total += it.size } ?: st.add(c) }
                else total += c.length()
            }
        }
        return total
    }

    /** Después de copiar, mover o borrar: olvidar lo calculado */
    fun clear() = cache.clear()
}
