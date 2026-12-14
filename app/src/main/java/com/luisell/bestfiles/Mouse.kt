package com.luisell.bestfiles

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Modo ratón: un cursor en la TV que funciona en cualquier app.
 * La primera vez instala en la TV un ayudante pequeñito (Best Files Cursor) y lo activa solo.
 * Después las órdenes van por la misma conexión de la TV (no se abre nada extra en el Wi-Fi).
 */
object Mouse {
    private const val PKG = "com.luisell.bestfiles.cursor"
    private const val SVC = "$PKG/$PKG.CursorService"
    private const val VERSION = 1

    private val ex = Executors.newSingleThreadExecutor()
    @Volatile private var stream: dadb.AdbStream? = null
    @Volatile private var readyFor: String? = null   // a qué TV ya se preparó

    // los movimientos se juntan y se mandan unas 60 veces por segundo como máximo
    private var mx = 0f; private var my = 0f; private var sx = 0f; private var sy = 0f
    @Volatile private var pending = false

    val ready get() = readyFor != null && readyFor == Adb.device?.host

    /** Instala y activa el cursor en la TV (se llama desde un hilo de fondo) */
    fun prepare(c: Context, job: Job) {
        Adb.require()
        val host = Adb.device?.host
        close()
        job.current = L.t("Revisando la TV", "Checking the TV")
        val sdk = Adb.sh("getprop ro.build.version.sdk").trim().toIntOrNull() ?: 0
        if (sdk in 1..23) throw IOException(L.t("Esta TV es muy vieja para el modo ratón (necesita Android 7 o más nuevo).", "This TV is too old for mouse mode (needs Android 7 or newer)."))
        val info = Adb.sh("dumpsys package $PKG | grep versionCode")
        val have = Regex("versionCode=(\\d+)").find(info)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (have < VERSION) {
            job.current = L.t("Instalando el cursor en la TV", "Installing the cursor on the TV")
            val f = File(c.cacheDir, "cursor.apk")
            c.assets.open("cursor.apk").use { i -> f.outputStream().use { i.copyTo(it) } }
            Adb.require().install(f, "-r")
            f.delete()
        }
        job.current = L.t("Activando el cursor", "Turning on the cursor")
        if (!tryOpen()) {
            val cur = Adb.sh("settings get secure enabled_accessibility_services").trim().let { if (it == "null") "" else it }
            val others = cur.split(':').filter { it.isNotBlank() && !it.startsWith(PKG) }
            // si ya estaba puesto pero no responde, se quita y se vuelve a poner para que arranque
            if (cur.contains(PKG)) { putServices(others); Thread.sleep(600) }
            putServices(others + SVC)
            Adb.sh("settings put secure accessibility_enabled 1")
            var ok = false
            for (i in 0 until 12) { Thread.sleep(500); if (tryOpen()) { ok = true; break } }
            if (!ok) throw IOException(L.t("La TV no dejó activar el cursor. Prueba de nuevo o reinicia la TV.", "The TV didn't allow the cursor. Try again or restart the TV."))
        }
        readyFor = host
        send("P")
    }

    private fun putServices(list: List<String>) {
        if (list.isEmpty()) Adb.sh("settings delete secure enabled_accessibility_services")
        else Adb.sh("settings put secure enabled_accessibility_services " + Adb.q(list.joinToString(":")))
    }

    /** Abre la línea con el ayudante; true si respondió */
    private fun tryOpen(): Boolean {
        close()
        return try {
            val s = Adb.require().open("tcp:7790")
            val f = Executors.newSingleThreadExecutor().submit<String?> { s.source.readUtf8Line() }
            val r = try { f.get(2, TimeUnit.SECONDS) } catch (_: Exception) { null }
            if (r?.trim() == "ok") { stream = s; true } else { try { s.close() } catch (_: Exception) {}; false }
        } catch (_: Exception) { false }
    }

    private fun send(line: String) = ex.execute { write(line) }

    private fun write(line: String) {
        for (attempt in 0..1) {
            try {
                val s = stream ?: if (tryOpen()) stream!! else return
                s.sink.writeUtf8(line + "\n"); s.sink.flush(); return
            } catch (_: Exception) { close() }
        }
    }

    private fun flush() {
        val (a, b, c, d) = synchronized(this) { val r = listOf(mx, my, sx, sy); mx = 0f; my = 0f; sx = 0f; sy = 0f; pending = false; r }
        if (a != 0f || b != 0f) write("M %.1f %.1f".format(java.util.Locale.US, a, b))
        if (c != 0f || d != 0f) write("S %.1f %.1f".format(java.util.Locale.US, c, d))
    }

    private fun queue() { if (!pending) { pending = true; ex.execute { Thread.sleep(14); flush() } } }

    fun move(dx: Float, dy: Float) { synchronized(this) { mx += dx; my += dy }; queue() }
    fun scroll(dx: Float, dy: Float) { synchronized(this) { sx += dx; sy += dy }; queue() }
    fun click() = send("C")
    fun longClick() = send("L")
    fun show() = send("P")
    fun hide() = send("H")

    fun close() { try { stream?.close() } catch (_: Exception) {}; stream = null }

    /** Quita el cursor de la TV (desactiva el ayudante) */
    fun turnOff() = Adb.ex.execute {
        try {
            val cur = Adb.sh("settings get secure enabled_accessibility_services").trim()
            putServices(cur.split(':').filter { it.isNotBlank() && it != "null" && !it.startsWith(PKG) })
        } catch (_: Exception) {}
        close(); readyFor = null
    }
}
