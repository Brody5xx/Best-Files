package com.luisell.bestfiles

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.math.hypot

/** Lee un video H.264 crudo y lo separa en pedacitos (NAL) */
class NalReader(private val input: InputStream) {
    private var buf = ByteArray(1 shl 20)
    private var len = 0
    private var pos = 0
    private var eof = false

    private fun fill(): Boolean {
        if (eof) return false
        if (pos > 0) { System.arraycopy(buf, pos, buf, 0, len - pos); len -= pos; pos = 0 }
        if (len == buf.size) buf = buf.copyOf(buf.size * 2)
        val n = input.read(buf, len, buf.size - len)
        if (n < 0) { eof = true; return false }
        len += n; return true
    }

    /** posición del próximo 00 00 01 desde "from" (o -1) */
    private fun find(from: Int): Int {
        var i = from
        while (i + 2 < len) {
            if (buf[i + 2] > 1) { i += 3; continue }
            if (buf[i] == 0.toByte() && buf[i + 1] == 0.toByte() && buf[i + 2] == 1.toByte()) return i
            i++
        }
        return -1
    }

    /** Devuelve el próximo NAL sin el código de inicio, o null al terminar */
    fun next(): ByteArray? {
        // buscar inicio
        while (true) {
            val s = find(pos)
            if (s >= 0) { pos = s + 3; break }
            pos = maxOf(pos, len - 2)
            if (!fill()) return null
        }
        var scan = pos
        while (true) {
            val e = find(scan)
            if (e >= 0) {
                var end = e
                if (end > pos && buf[end - 1] == 0.toByte()) end-- // era 00 00 00 01
                val nal = buf.copyOfRange(pos, end)
                pos = e
                return nal
            }
            scan = maxOf(pos, len - 2)
            val base = pos
            if (!fill()) { // último NAL
                if (len > pos) { val nal = buf.copyOfRange(pos, len); pos = len; return nal }
                return null
            }
            scan -= (base - pos) // fill() movió los datos al principio
        }
    }
}

/** Ver y tocar la pantalla de la TV. Usa video en vivo (fluido) y, si la TV no puede, fotos seguidas. */
class MirrorScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a).apply { setBackgroundColor(Color.BLACK) }
    private val box = FrameLayout(a)
    private val tex = TextureView(a)
    private val img = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE }
    private val info = a.label(L.t("Conectando con la pantalla...", "Connecting to the screen..."), 13f, Color.WHITE)
    @Volatile private var running = true
    private var devW = 1920; private var devH = 1080
    private var vidW = 1280; private var vidH = 720
    private var stream: dadb.AdbStream? = null

    init {
        a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val col = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back", Color.WHITE) { a.onBackPressed() })
        bar.addView(a.label(L.t("Pantalla de la TV", "TV screen"), 18f, Color.WHITE, true), lp(0, WRAP, 1f).m(l = 4.dp))
        col.addView(bar, lp(MATCH, WRAP))
        box.addView(tex, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        box.addView(img, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        col.addView(box, lp(MATCH, 0, 1f))
        col.addView(info.apply { setPadding(16.dp, 8.dp, 16.dp, 8.dp); gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        val keys = a.hbox().apply { gravity = Gravity.CENTER; setPadding(0, 6.dp, 0, 18.dp) }
        for ((ic, code) in listOf("back" to 4, "home" to 3, "voldown" to 25, "volup" to 24, "play" to 85)) keys.addView(a.iconBtn(ic, Color.WHITE, 52, 13) { Adb.key(code) })
        keys.addView(a.iconBtn("remote", Color.WHITE, 52, 13) { a.push(RemoteCtlScreen(a)) })
        col.addView(keys, lp(MATCH, WRAP))
        view.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        // tocar y deslizar sobre la imagen = tocar la TV
        var dx = 0f; var dy = 0f
        val touch = View.OnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = e.x; dy = e.y }
                MotionEvent.ACTION_UP -> {
                    val x1 = (dx / v.width * devW).toInt(); val y1 = (dy / v.height * devH).toInt()
                    val x2 = (e.x / v.width * devW).toInt(); val y2 = (e.y / v.height * devH).toInt()
                    val cmd = if (hypot(e.x - dx, e.y - dy) > 24f.dp) "input swipe $x1 $y1 $x2 $y2 220" else "input tap $x1 $y1"
                    Adb.ex.execute { try { Adb.sh(cmd) } catch (_: Exception) {} }
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
            }
            true
        }
        tex.setOnTouchListener(touch); img.setOnTouchListener(touch)

        tex.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { Thread { start(Surface(st)) }.start() }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { running = false; return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    /** Ajusta el cuadro al tamaño de la pantalla de la TV */
    private fun fit(v: View) = Ops.main.post {
        val bw = box.width; val bh = box.height
        if (bw == 0 || bh == 0) return@post
        val s = minOf(bw.toFloat() / devW, bh.toFloat() / devH)
        v.layoutParams = FrameLayout.LayoutParams((devW * s).toInt(), (devH * s).toInt(), Gravity.CENTER)
    }

    private fun start(surface: Surface) {
        try {
            Adb.sh("wm size").let { s -> Regex("(\\d+)x(\\d+)").findAll(s).lastOrNull()?.let { devW = it.groupValues[1].toInt(); devH = it.groupValues[2].toInt() } }
        } catch (_: Exception) {}
        val scale = minOf(1f, 1280f / maxOf(devW, devH))
        vidW = ((devW * scale).toInt() / 16) * 16; vidH = ((devH * scale).toInt() / 16) * 16
        fit(tex)
        val ok = try { video(surface) } catch (_: Throwable) { false }
        if (!ok && running) photos()
    }

    /** Video en vivo con screenrecord (H.264). Devuelve false si la TV no lo permite. */
    private fun video(surface: Surface): Boolean {
        var codec: MediaCodec? = null
        var gotFrame = false
        var frames = 0; val t0 = System.currentTimeMillis()
        try {
            while (running) {
                val s = Adb.require().open("exec:screenrecord --output-format=h264 --size ${vidW}x$vidH --bit-rate 4000000 --time-limit 180 -")
                stream = s
                val reader = NalReader(s.source.inputStream())
                var sps: ByteArray? = null; var pps: ByteArray? = null
                val info = MediaCodec.BufferInfo()
                val startT = System.currentTimeMillis()
                while (running) {
                    val nal = reader.next() ?: break
                    if (nal.isEmpty()) continue
                    val type = nal[0].toInt() and 0x1f
                    if (codec == null) {
                        if (type == 7) sps = nal
                        if (type == 8) pps = nal
                        if (sps != null && pps != null) {
                            val f = MediaFormat.createVideoFormat("video/avc", vidW, vidH)
                            f.setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1) + sps))
                            f.setByteBuffer("csd-1", ByteBuffer.wrap(byteArrayOf(0, 0, 0, 1) + pps))
                            codec = MediaCodec.createDecoderByType("video/avc").apply { configure(f, surface, null, 0); start() }
                        } else if (!gotFrame && System.currentTimeMillis() - startT > 6000) return false
                        continue
                    }
                    if (type == 7 || type == 8) continue
                    val c = codec ?: continue
                    val idx = c.dequeueInputBuffer(20000)
                    if (idx >= 0) {
                        val ib = c.getInputBuffer(idx)!!
                        ib.clear(); ib.put(byteArrayOf(0, 0, 0, 1)); ib.put(nal)
                        c.queueInputBuffer(idx, 0, nal.size + 4, System.nanoTime() / 1000, 0)
                    }
                    while (true) {
                        val o = c.dequeueOutputBuffer(info, 0)
                        if (o < 0) break
                        c.releaseOutputBuffer(o, true)
                        if (!gotFrame) { gotFrame = true; Ops.main.post { this.info.text = L.t("En vivo  ·  toca o desliza sobre la imagen", "Live  ·  tap or swipe on the image") } }
                        frames++
                    }
                }
                try { s.close() } catch (_: Exception) {}
                if (!gotFrame) return false
                // screenrecord para a los 3 minutos: se vuelve a abrir solo
            }
            return true
        } finally {
            try { codec?.stop(); codec?.release() } catch (_: Exception) {}
            if (frames < 0) println(t0)
        }
    }

    /** Respaldo: fotos seguidas (más lento) */
    private fun photos() {
        Ops.main.post { tex.visibility = View.GONE; img.visibility = View.VISIBLE; fit(img) }
        var frames = 0; val t0 = System.currentTimeMillis()
        while (running) {
            try {
                val bytes = Adb.require().open("exec:screencap -p").use { it.source.readByteArray() }
                val bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = 2 }) ?: continue
                frames++
                val fps = frames * 1000f / (System.currentTimeMillis() - t0).coerceAtLeast(1)
                Ops.main.post { img.setImageBitmap(bm); info.text = L.t("Modo lento (esta TV no permite video)  ·  %.1f img/seg".format(fps), "Slow mode (this TV doesn't allow video)  ·  %.1f fps".format(fps)) }
            } catch (e: Exception) {
                Ops.main.post { info.text = L.t("Se perdió la conexión", "Connection lost") }
                break
            }
        }
    }

    override fun back(): Boolean {
        running = false
        try { stream?.close() } catch (_: Exception) {}
        Adb.ex.execute { try { Adb.sh("pkill -INT screenrecord") } catch (_: Exception) {} }
        a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        return false
    }
}
