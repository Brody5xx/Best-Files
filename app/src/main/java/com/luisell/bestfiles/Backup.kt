package com.luisell.bestfiles

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Copia de tus ajustes: escenas, horarios, TVs, barra de sonido, favoritos, etiquetas, PIN de la bóveda,
 * y las llaves de conexión con la TV (así no hay que volver a aceptar en la TV).
 * Se guarda en Documents/Best Files. No incluye los archivos de la bóveda.
 */
object Backup {
    val dir get() = File(Storage.root, "Documents/Best Files")
    private val skip = setOf("tmp_list", "sleepAt", "lastBackup")
    private val keys = listOf("adbkey", "adbkey.pub", "tls.key", "tls.crt")

    fun files(): List<File> {
        val l = (dir.listFiles() ?: emptyArray()).toMutableList()
        l += (File(Storage.root, "Download").listFiles() ?: emptyArray())
        return l.filter { it.isFile && it.name.startsWith("BestFiles-ajustes") && it.name.endsWith(".json") }.sortedByDescending { it.lastModified() }
    }

    fun export(c: Context, auto: Boolean = false): File {
        val p = JSONObject()
        for ((k, v) in Prefs.sp.all) {
            if (k in skip || v == null) continue
            val t = when (v) { is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; is Set<*> -> "s"; else -> "t" }
            p.put(k, JSONObject().put("t", t).put("v", if (v is Set<*>) JSONArray(v.toList()) else v))
        }
        val fk = JSONObject()
        for (n in keys) { val f = File(c.filesDir, n); if (f.exists()) fk.put(n, Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)) }
        val j = JSONObject().put("app", "Best Files").put("version", 1).put("date", System.currentTimeMillis()).put("prefs", p).put("keys", fk)
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
        val out = File(dir, "BestFiles-ajustes-" + (if (auto) "auto-" else "") + stamp + ".json")
        out.writeText(j.toString(1))
        Prefs.sp.edit().putLong("lastBackup", System.currentTimeMillis()).apply()
        // de las automáticas solo se dejan las 3 más nuevas
        files().filter { it.name.contains("-auto-") }.drop(3).forEach { it.delete() }
        Ops.scan(c, listOf(out))
        return out
    }

    /** Lee una copia y devuelve un resumen de lo que trae (o lanza un error si no es una copia de Best Files) */
    fun summary(f: File): String {
        val j = JSONObject(f.readText())
        if (j.optString("app") != "Best Files") throw IllegalArgumentException(L.t("Este archivo no es una copia de Best Files", "This file isn't a Best Files backup"))
        val p = j.optJSONObject("prefs") ?: JSONObject()
        fun arr(k: String) = try { JSONArray(p.optJSONObject(k)?.optString("v") ?: "[]").length() } catch (_: Exception) { 0 }
        val parts = ArrayList<String>()
        arr("scenes").takeIf { it > 0 }?.let { parts += L.t("$it escenas", "$it scenes") }
        arr("plans").takeIf { it > 0 }?.let { parts += L.t("$it horarios", "$it schedules") }
        if (p.has("sam_host")) parts += L.t("TV Samsung", "Samsung TV")
        if (p.has("bar_host")) parts += L.t("barra de sonido", "soundbar")
        if ((j.optJSONObject("keys")?.length() ?: 0) > 0) parts += L.t("conexión con la TV", "TV connection")
        parts += L.t("${p.length()} ajustes en total", "${p.length()} settings in total")
        return java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(Date(j.optLong("date"))) + "\n" + parts.joinToString(", ")
    }

    fun restore(c: Context, f: File) {
        val j = JSONObject(f.readText())
        if (j.optString("app") != "Best Files") throw IllegalArgumentException(L.t("Este archivo no es una copia de Best Files", "This file isn't a Best Files backup"))
        val p = j.getJSONObject("prefs")
        val e = Prefs.sp.edit()
        for (k in p.keys()) {
            val o = p.getJSONObject(k)
            when (o.optString("t")) {
                "b" -> e.putBoolean(k, o.getBoolean("v")); "i" -> e.putInt(k, o.getInt("v")); "l" -> e.putLong(k, o.getLong("v"))
                "f" -> e.putFloat(k, o.getDouble("v").toFloat())
                "s" -> { val a = o.getJSONArray("v"); e.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
                else -> e.putString(k, o.optString("v"))
            }
        }
        e.commit()
        j.optJSONObject("keys")?.let { k -> for (n in k.keys()) if (n in keys) File(c.filesDir, n).writeBytes(Base64.decode(k.getString(n), Base64.NO_WRAP)) }
        Timers.schedule(c); TempMedia.schedule(c)
    }

    /** Copia automática una vez por semana (al abrir la app) */
    fun auto(c: Context) {
        if (!Prefs.sp.getBoolean("autoBackup", true)) return
        if (System.currentTimeMillis() - Prefs.sp.getLong("lastBackup", 0L) < 7L * 86_400_000L) return
        if (Prefs.sp.all.size < 8) return   // todavía no hay nada que guardar
        Ops.io.execute { try { export(c, true) } catch (_: Exception) {} }
    }
}
