package com.luisell.bestfiles

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlin.math.abs

/**
 * Reproductor de video:
 *  - Recuerda dónde te quedaste en cada video.
 *  - Subtítulos (los que trae el video o un .srt/.vtt con el mismo nombre).
 *  - Velocidad (0.5× a 2×).
 *  - Gestos: lado izquierdo arriba/abajo = brillo, lado derecho = volumen,
 *    deslizar de lado = adelantar/atrasar, doble toque a un lado = 10 segundos.
 */
class VideoPlayer(private val a: Activity, private val file: File, private val onUi: (Boolean) -> Unit) {
    val view = FrameLayout(a).apply { setBackgroundColor(Color.BLACK) }
    private val tex = TextureView(a)
    private val player = ExoPlayer.Builder(a).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
    private val subs = a.label("", 17f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; setShadowLayer(6f, 0f, 1f, Color.BLACK); setPadding(10.dp, 4.dp, 10.dp, 4.dp)
    }
    private val controls = FrameLayout(a)
    private val playBtn = ImageView(a)
    private val seek = SeekBar(a)
    private val cur = a.label("0:00", 12.5f, Color.WHITE)
    private val dur = a.label("0:00", 12.5f, Color.WHITE)
    private val bubble = a.label("", 17f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; setPadding(18.dp, 12.dp, 18.dp, 12.dp); background = round(0xAA000000.toInt(), 18f); alpha = 0f
    }
    private val speedBtn = a.label("1×", 14f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(12.dp, 8.dp, 12.dp, 8.dp); background = ripple(round(0x33FFFFFF, 14f), 14f) }
    private var shown = true
    private var fill = Prefs.sp.getBoolean("vid_fill", false)
    private var vw = 0; private var vh = 0
    private val am = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val key = "vpos_" + file.absolutePath.hashCode()

    private val hide = Runnable { setShown(false) }
    private val tick = object : Runnable { override fun run() { paintTime(); view.postDelayed(this, 500) } }

    init {
        view.addView(tex, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
        view.addView(subs, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(24.dp, 0, 24.dp, 120.dp) })
        view.addView(bubble, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        buildControls()
        view.addView(controls, FrameLayout.LayoutParams(MATCH, MATCH))
        player.setVideoTextureView(tex)

        // subtítulos que están al lado del video (mismo nombre .srt / .vtt)
        val base = file.nameWithoutExtension
        val side = file.parentFile?.listFiles()?.filter { f -> f.isFile && f.nameWithoutExtension.startsWith(base) && f.extension.lowercase() in setOf("srt", "vtt", "ass", "ssa") } ?: emptyList()
        val item = MediaItem.Builder().setUri(Uri.fromFile(file)).setSubtitleConfigurations(side.map { s ->
            MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(s)).setMimeType(when (s.extension.lowercase()) { "vtt" -> MimeTypes.TEXT_VTT; "ass", "ssa" -> MimeTypes.TEXT_SSA; else -> MimeTypes.APPLICATION_SUBRIP })
                .setLabel(s.name.removePrefix(base).trim('.', ' ', '_', '-').substringBeforeLast('.').ifEmpty { L.t("Subtítulos", "Subtitles") })
                .setSelectionFlags(if (Prefs.sp.getBoolean("vid_subs", true)) C.SELECTION_FLAG_DEFAULT else 0).build()
        }).build()
        player.setMediaItem(item)
        player.setPlaybackParameters(PlaybackParameters(Prefs.sp.getFloat("vid_speed", 1f)))
        speedBtn.text = speedText(player.playbackParameters.speed)

        val saved = Prefs.sp.getLong(key, 0L)
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_READY) { dur.text = mmss(player.duration.coerceAtLeast(0)); seek.max = (player.duration / 1000).toInt().coerceAtLeast(1) }
                if (s == Player.STATE_ENDED) { Prefs.sp.edit().remove(key).apply(); setShown(true); paintPlay() }
            }
            override fun onIsPlayingChanged(p: Boolean) { paintPlay(); if (p) a.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else a.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            override fun onVideoSizeChanged(v: VideoSize) { vw = (v.width * v.pixelWidthHeightRatio).toInt(); vh = v.height; layoutVideo() }
            override fun onCues(c: CueGroup) { subs.text = c.cues.joinToString("\n") { it.text ?: "" }; subs.visibility = if (subs.text.isNullOrBlank()) View.INVISIBLE else View.VISIBLE }
            override fun onPlayerError(e: PlaybackException) {
                view.addView(a.label(L.t("Este video no se puede reproducir aquí", "This video can't be played here"), 15f, Color.WHITE).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
            }
        })
        player.prepare()
        if (saved > 5_000) {
            player.seekTo(saved)
            flash(L.t("Sigues desde ", "Resuming at ") + mmss(saved))
        }
        player.playWhenReady = true
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> layoutVideo() }
        setupGestures()
        view.post(tick)
        view.postDelayed(hide, 3000)
    }

    // ---------- Controles ----------
    private fun buildControls() {
        val bottom = a.vbox().apply {
            setPadding(14.dp, 30.dp, 14.dp, 18.dp)
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0x00000000))
        }
        val times = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        times.addView(cur, lp(WRAP, WRAP))
        seek.apply {
            progressTintList = android.content.res.ColorStateList.valueOf(Pal.accent); thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x55FFFFFF)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) { player.seekTo(p * 1000L); cur.text = mmss(p * 1000L) } }
                override fun onStartTrackingTouch(s: SeekBar?) { view.removeCallbacks(hide) }
                override fun onStopTrackingTouch(s: SeekBar?) { later() }
            })
        }
        times.addView(seek, lp(0, WRAP, 1f))
        times.addView(dur, lp(WRAP, WRAP))
        bottom.addView(times, lp(MATCH, WRAP))
        val row = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(speedBtn.apply { setOnClickListener { speedMenu() } }, lp(WRAP, WRAP))
        row.addView(View(a), lp(0, 1, 1f))
        fun jump(t: String, go: () -> Unit) = a.label(t, 15f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = ripple(round(0x33FFFFFF, 26f), 26f); setOnClickListener { go(); later() } }
        row.addView(jump("-10") { player.seekBack(); flash("-10 s") }, lp(52.dp, 52.dp))
        playBtn.apply { setPadding(16.dp, 16.dp, 16.dp, 16.dp); background = ripple(round(Color.WHITE, 34f), 34f); setOnClickListener { toggle() } }
        row.addView(playBtn, lp(64.dp, 64.dp).m(l = 14.dp, r = 14.dp))
        row.addView(jump("+10") { player.seekForward(); flash("+10 s") }, lp(52.dp, 52.dp))
        row.addView(View(a), lp(0, 1, 1f))
        row.addView(a.iconBtn("text", Color.WHITE) { subsMenu() })
        row.addView(a.iconBtn("grid", Color.WHITE) { fill = !fill; Prefs.sp.edit().putBoolean("vid_fill", fill).apply(); layoutVideo(); flash(if (fill) L.t("Llenar pantalla", "Fill screen") else L.t("Ajustar", "Fit")); later() })
        bottom.addView(row, lp(MATCH, WRAP).m(t = 6.dp))
        controls.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        paintPlay()
    }

    private fun paintPlay() { playBtn.setImageDrawable(Ic(if (player.isPlaying) "pause" else "play", 0xFF111111.toInt())) }
    private fun paintTime() {
        if (player.duration > 0) { seek.progress = (player.currentPosition / 1000).toInt(); cur.text = mmss(player.currentPosition) }
        // se guarda dónde vas cada poco
        if (player.isPlaying && player.currentPosition > 5_000 && player.duration - player.currentPosition > 8_000) Prefs.sp.edit().putLong(key, player.currentPosition).apply()
    }
    private fun toggle() { if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() }; later() }
    private fun later() { view.removeCallbacks(hide); view.postDelayed(hide, 3000) }

    private fun setShown(s: Boolean) {
        if (s && !player.isPlaying) view.removeCallbacks(hide)
        shown = s
        controls.animate().alpha(if (s) 1f else 0f).setDuration(220).withEndAction { controls.visibility = if (shown) View.VISIBLE else View.INVISIBLE }.start()
        if (s) controls.visibility = View.VISIBLE
        subs.animate().translationY(if (s) 0f else 90f.dp).setDuration(220).start()
        onUi(s)
        if (s) later()
    }

    private fun layoutVideo() {
        val W = view.width; val H = view.height
        if (W == 0 || H == 0 || vw == 0 || vh == 0) return
        val r = vw.toFloat() / vh
        val (w, h) = if (fill) { if (W.toFloat() / H > r) W to (W / r).toInt() else (H * r).toInt() to H } else { if (W.toFloat() / H > r) (H * r).toInt() to H else W to (W / r).toInt() }
        tex.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
    }

    private fun flash(t: String) {
        bubble.text = t; bubble.animate().cancel(); bubble.alpha = 1f
        bubble.animate().alpha(0f).setStartDelay(700).setDuration(400).start()
    }

    private fun speedText(s: Float) = (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()) + "×"
    private fun speedMenu() {
        val d = Dlg(a).title(L.t("Velocidad", "Speed"))
        for (s in listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) d.option(null, speedText(s) + if (s == 1f) L.t("  (normal)", "  (normal)") else "", selected = player.playbackParameters.speed == s) {
            player.setPlaybackParameters(PlaybackParameters(s)); speedBtn.text = speedText(s); Prefs.sp.edit().putFloat("vid_speed", s).apply()
        }
        d.show(); later()
    }

    private fun subsMenu() {
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val d = Dlg(a).title(L.t("Subtítulos", "Subtitles"))
        val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        d.option(null, L.t("Sin subtítulos", "Off"), selected = off || groups.none { it.isSelected }) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            Prefs.sp.edit().putBoolean("vid_subs", false).apply(); subs.text = ""
        }
        groups.forEach { g: Tracks.Group ->
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                val name = f.label ?: f.language?.let { java.util.Locale(it).getDisplayLanguage(java.util.Locale(if (L.es) "es" else "en")).replaceFirstChar { c -> c.uppercase() } } ?: L.t("Pista ${i + 1}", "Track ${i + 1}")
                d.option(null, name, selected = !off && g.isTrackSelected(i)) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                    Prefs.sp.edit().putBoolean("vid_subs", true).apply()
                }
            }
        }
        if (groups.isEmpty()) d.message(L.t("Este video no trae subtítulos. Pon un archivo .srt con el mismo nombre del video en la misma carpeta y aparecerá aquí.", "This video has no subtitles. Put a .srt file with the same name next to the video and it will show up here."))
        d.btn(L.t("Cerrar", "Close"), Pal.sub).show(); later()
    }

    // ---------- Gestos ----------
    private fun setupGestures() {
        var mode = 0  // 0 nada, 1 brillo, 2 volumen, 3 adelantar
        var startY = 0f; var startX = 0f; var startVal = 0f; var seekTo = 0L
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val gd = GestureDetector(a, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { setShown(!shown); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                when {
                    e.x < view.width / 3f -> { player.seekBack(); flash("-10 s") }
                    e.x > view.width * 2 / 3f -> { player.seekForward(); flash("+10 s") }
                    else -> toggle()
                }
                return true
            }
        })
        view.setOnTouchListener { _, e ->
            gd.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { mode = 0; startX = e.x; startY = e.y }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - startX; val dy = e.y - startY
                    if (mode == 0 && (abs(dx) > 24.dp || abs(dy) > 24.dp)) {
                        mode = if (abs(dx) > abs(dy)) 3 else if (startX < view.width / 2f) 1 else 2
                        startVal = when (mode) {
                            1 -> a.window.attributes.screenBrightness.takeIf { it >= 0 } ?: try { android.provider.Settings.System.getInt(a.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f } catch (_: Exception) { 0.5f }
                            2 -> am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                            else -> player.currentPosition.toFloat()
                        }
                        startX = e.x; startY = e.y
                    }
                    when (mode) {
                        1 -> { val v = (startVal - (e.y - startY) / (view.height * 0.7f)).coerceIn(0.01f, 1f); a.window.attributes = a.window.attributes.apply { screenBrightness = v }; bubble.text = L.t("Brillo ", "Brightness ") + "${(v * 100).toInt()}%"; bubble.animate().cancel(); bubble.alpha = 1f }
                        2 -> { val v = (startVal - (e.y - startY) / (view.height * 0.7f) * maxVol).toInt().coerceIn(0, maxVol); am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); bubble.text = L.t("Volumen ", "Volume ") + "${v * 100 / maxVol.coerceAtLeast(1)}%"; bubble.animate().cancel(); bubble.alpha = 1f }
                        3 -> { seekTo = (startVal + (e.x - startX) / view.width * 90_000f).toLong().coerceIn(0, player.duration.coerceAtLeast(0)); val d = (seekTo - startVal.toLong()) / 1000; bubble.text = mmss(seekTo) + "  (" + (if (d >= 0) "+" else "") + d + " s)"; bubble.animate().cancel(); bubble.alpha = 1f }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (mode == 3) player.seekTo(seekTo)
                    if (mode != 0) bubble.animate().alpha(0f).setStartDelay(500).setDuration(300).start()
                    mode = 0
                }
            }
            true
        }
    }

    fun pause() { if (player.isPlaying) player.pause(); savePos() }
    private fun savePos() {
        val p = player.currentPosition
        if (p > 5_000 && player.duration - p > 8_000) Prefs.sp.edit().putLong(key, p).apply()
    }
    fun release() {
        savePos(); view.removeCallbacks(tick); view.removeCallbacks(hide)
        a.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        player.release()
    }
}
