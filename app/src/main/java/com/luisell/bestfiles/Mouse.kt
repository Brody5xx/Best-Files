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
    private const val VERSION = 2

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
            val f = reader.submit<String?> { s.source.readUtf8Line() }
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

    private fun flush() { pending = false; flushMoves() }

    private fun queue() { if (!pending) { pending = true; ex.execute { Thread.sleep(14); flush() } } }

    /** Pregunta al ayudante dónde está la flechita: x, y, ancho y alto de la pantalla de la TV */
    private fun where(): IntArray? {
        flushMoves()
        for (attempt in 0..1) {
            val s = stream ?: (if (tryOpen()) stream else null) ?: return null
            try {
                s.sink.writeUtf8("Q\n"); s.sink.flush()
                val f = reader.submit<String?> { s.source.readUtf8Line() }
                val r = f.get(2, TimeUnit.SECONDS) ?: throw IOException()
                val p = r.trim().split(' ').mapNotNull { it.toIntOrNull() }
                if (p.size >= 4) return p.toIntArray()
            } catch (_: Exception) { close() }
        }
        return null
    }
    private val reader = Executors.newSingleThreadExecutor()

    private fun flushMoves() {
        val (a, b) = synchronized(this) { val r = mx to my; mx = 0f; my = 0f; r }
        if (a != 0f || b != 0f) write("M %.1f %.1f".format(java.util.Locale.US, a, b))
    }

    /** El toque de verdad lo hace la conexión de la TV (funciona en todas las apps que aceptan toques) */
    private fun touch(cmd: (IntArray) -> String) = ex.execute {
        val p = where() ?: return@execute
        write("K")
        Adb.ex.execute { try { Adb.sh(cmd(p)) } catch (_: Exception) {} }
    }

    fun move(dx: Float, dy: Float) { synchronized(this) { mx += dx; my += dy }; queue() }
    fun click() = touch { p -> "input tap ${p[0]} ${p[1]}" }
    fun longClick() = touch { p -> "input swipe ${p[0]} ${p[1]} ${p[0]} ${p[1]} 800" }

    // desplazar: se juntan los movimientos mientras la TV termina el anterior
    @Volatile private var scrolling = false
    fun scroll(dx: Float, dy: Float) {
        synchronized(this) { sx += dx; sy += dy }
        if (scrolling) return
        scrolling = true
        ex.execute {
            try {
                while (true) {
                    val (a, b) = synchronized(this) { val r = sx to sy; sx = 0f; sy = 0f; r }
                    if (Math.abs(a) < 3f && Math.abs(b) < 3f) break
                    val p = where() ?: break
                    val u = p[2] / 1000f
                    val x0 = p[0].coerceIn(20, p[2] - 20); val y0 = p[1].coerceIn(20, p[3] - 20)
                    val x1 = (x0 + a * u).toInt().coerceIn(1, p[2] - 1); val y1 = (y0 + b * u).toInt().coerceIn(1, p[3] - 1)
                    val l = java.util.concurrent.CountDownLatch(1)
                    Adb.ex.execute { try { Adb.sh("input swipe $x0 $y0 $x1 $y1 220") } catch (_: Exception) {}; l.countDown() }
                    l.await(5, TimeUnit.SECONDS)
                }
            } finally { scrolling = false }
        }
    }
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
