package com.luisell.bestfiles

import okio.buffer
import okio.sink
import okio.source
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections

class RatonTest {
    @Test fun clicYDesplazar() {
        val cmds = Collections.synchronizedList(ArrayList<String>())
        // ayudante falso: responde ok y la posición
        val ss = ServerSocket(0)
        var x = 960; var y = 540
        Thread {
            while (true) { val s = try { ss.accept() } catch (_: Exception) { break }
                Thread { s.use { s.getOutputStream().write("ok\n".toByteArray()); val r = s.getInputStream().bufferedReader()
                    while (true) { val l = r.readLine() ?: break
                        if (l.startsWith("M ")) { val p = l.split(' '); x += (p[1].toFloat() * 1.92f).toInt(); y += (p[2].toFloat() * 1.92f).toInt() }
                        if (l == "Q") { s.getOutputStream().write("$x $y 1920 1080\n".toByteArray()); s.getOutputStream().flush() } } } }.start() }
        }.start()
        val fake = object : dadb.Dadb {
            override fun open(destination: String): dadb.AdbStream {
                val s = Socket("127.0.0.1", ss.localPort)
                val src = s.getInputStream().source().buffer(); val snk = s.getOutputStream().sink().buffer()
                return object : dadb.AdbStream { override val source = src; override val sink = snk; override fun close() = s.close() }
            }
            override fun shell(command: String): dadb.AdbShellResponse { cmds.add(command); return dadb.AdbShellResponse("", "", 0) }
            override fun supportsFeature(feature: String) = true
            override fun close() {}
        }
        Adb.dadb = fake
        Mouse.move(50f, 0f); Mouse.move(50f, 50f)
        Mouse.click()
        Thread.sleep(1500)
        Mouse.scroll(0f, -200f)
        Thread.sleep(1500)
        Mouse.longClick()
        Thread.sleep(1500)
        println("órdenes a la TV: $cmds")
        assertTrue(cmds.contains("input tap 1152 636"))
        assertTrue(cmds.any { it.startsWith("input swipe 1152 636 1152 252") })
        assertTrue(cmds.contains("input swipe 1152 636 1152 636 800"))
    }
}
