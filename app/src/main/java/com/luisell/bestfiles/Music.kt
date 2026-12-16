package com.luisell.bestfiles

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

class Song(val file: File, val title: String, val artist: String, val album: String, val ms: Long)

/** El reproductor (vive aunque cierres la pantalla) */
object Player {
    var queue: List<Song> = emptyList()
    var index = 0
    var shuffle = false
    var repeat = false
    internal var mp: MediaPlayer? = null
    val listeners = ArrayList<() -> Unit>()
    val current get() = queue.getOrNull(index)
    val playing get() = try { mp?.isPlaying == true } catch (_: Exception) { false }
    val pos get() = try { mp?.currentPosition ?: 0 } catch (_: Exception) { 0 }
    val dur get() = try { mp?.duration ?: 0 } catch (_: Exception) { 0 }

    fun notifyUi() { Ops.main.post { listeners.toList().forEach { it() } } }

    fun play(c: Context, list: List<Song>, i: Int) {
        queue = list; index = i
        send(c, "play")
    }
    fun send(c: Context, action: String) {
        val i = Intent(c, MusicService::class.java).setAction(action)
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
    }
    fun seek(ms: Int) { try { mp?.seekTo(ms) } catch (_: Exception) {} }

    fun art(f: File, size: Int = 512): Bitmap? = try {
        MediaMetadataRetriever().run { try { setDataSource(f.absolutePath); embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = 2 }) } } finally { release() } }
    } catch (_: Exception) { null }?.let { if (it.width > size) Bitmap.createScaledBitmap(it, size, it.height * size / it.width, true) else it }
}

class MusicService : Service() {
    private var session: MediaSession? = null
    private var art: Bitmap? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("music", "Música", NotificationManager.IMPORTANCE_LOW))
        session = MediaSession(this, "BestFiles").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = toggle(true)
                override fun onPause() = toggle(false)
                override fun onSkipToNext() = step(1)
                override fun onSkipToPrevious() = step(-1)
                override fun onSeekTo(p: Long) { Player.seek(p.toInt()); update() }
                override fun onStop() = stopAll()
            })
            isActive = true
        }
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        notifyNow()
        when (i?.action) {
            "play" -> start()
            "toggle" -> toggle(!Player.playing)
            "next" -> step(1)
            "prev" -> step(-1)
            "stop" -> stopAll()
        }
        return START_NOT_STICKY
    }

    private fun start() {
        val s = Player.current ?: return
        try { Player.mp?.release() } catch (_: Exception) {}
        val m = MediaPlayer()
        m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        m.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
        try {
            m.setDataSource(s.file.absolutePath)
            m.setOnPreparedListener { it.start(); update() }
            m.setOnCompletionListener { if (Player.repeat) { it.seekTo(0); it.start() } else step(1, auto = true) }
            m.setOnErrorListener { _, _, _ -> step(1, auto = true); true }
            m.prepareAsync()
        } catch (_: Exception) { step(1, auto = true); return }
        Player.mp = m
        art = Player.art(s.file)
        update()
    }

    private fun toggle(play: Boolean) {
        val m = Player.mp ?: run { start(); return }
        try { if (play) m.start() else m.pause() } catch (_: Exception) {}
        update()
    }

    private fun step(d: Int, auto: Boolean = false) {
        val q = Player.queue; if (q.isEmpty()) return
        if (d < 0 && Player.pos > 3000) { Player.seek(0); update(); return }
        var n = if (Player.shuffle && q.size > 1) { var r: Int; do { r = (q.indices).random() } while (r == Player.index); r } else Player.index + d
        if (n >= q.size) { if (auto) { Player.mp?.pause(); Player.seek(0); update(); return }; n = 0 }
        if (n < 0) n = q.size - 1
        Player.index = n
        start()
    }

    private fun stopAll() {
        try { Player.mp?.release() } catch (_: Exception) {}
        Player.mp = null
        Player.notifyUi()
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    private fun update() {
        val s = Player.current
        session?.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, s?.title ?: "")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, s?.artist ?: "")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, Player.dur.toLong())
            .apply { art?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }.build())
        session?.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .setState(if (Player.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, Player.pos.toLong(), 1f).build())
        notifyNow()
        Player.notifyUi()
    }

    private fun pi(action: String, code: Int) = PendingIntent.getService(this, code, Intent(this, MusicService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notifyNow() {
        val s = Player.current
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("music", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "music") else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(s?.title ?: "Best Files")
            .setContentText(s?.artist ?: "")
            .setContentIntent(open)
            .setOngoing(Player.playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setDeleteIntent(pi("stop", 9))
            .addAction(Notification.Action.Builder(null, L.t("Anterior", "Previous"), pi("prev", 1)).build())
            .addAction(Notification.Action.Builder(null, if (Player.playing) L.t("Pausa", "Pause") else L.t("Reproducir", "Play"), pi("toggle", 2)).build())
            .addAction(Notification.Action.Builder(null, L.t("Siguiente", "Next"), pi("next", 3)).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1, 2))
        art?.let { b.setLargeIcon(it) }
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(7, n)
        if (!Player.playing && Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_DETACH)
    }

    override fun onDestroy() { session?.release(); super.onDestroy() }
}

/** Listas de reproducción guardadas */
object Playlists {
    fun all(): MutableMap<String, MutableList<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        try { val o = JSONObject(Prefs.sp.getString("playlists", "{}")); o.keys().forEach { k -> val a = o.getJSONArray(k); out[k] = (0 until a.length()).map { a.getString(it) }.toMutableList() } } catch (_: Exception) {}
        return out
    }
    fun save(m: Map<String, List<String>>) { val o = JSONObject(); m.forEach { (k, v) -> o.put(k, JSONArray(v)) }; Prefs.sp.edit().putString("playlists", o.toString()).apply() }
}

fun mmss(ms: Long): String { val s = ms / 1000; return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60) }

// =================== PANTALLA: Música ===================
class MusicScreen(a: MainActivity, private val title: String? = null, private val fixed: List<Song>? = null) : Screen(a) {
    override val view = FrameLayout(a)
    private var songs: List<Song> = emptyList()
    private var tab = 0 // 0 canciones, 1 álbumes, 2 artistas, 3 listas
    private val list = RecyclerView(a)
    private val rows = ArrayList<Any>()
    private val chips = a.hbox().apply { setPadding(14.dp, 0, 14.dp, 8.dp) }
    private val sub = a.label("", 12.5f, Pal.sub, lines = 1)
    private val mini = a.hbox()
    private val listener: () -> Unit = { paintMini() }

    private val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(p: ViewGroup, t: Int): RecyclerView.ViewHolder {
            val r = a.hbox().apply { setPadding(12.dp, 9.dp, 12.dp, 9.dp); background = ripple(null, 16f) }
            r.addView(FrameLayout(a).apply {
                background = round(Kind.AUDIO.color and 0x00FFFFFF or 0x24000000, 12f)
                addView(ImageView(a), FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
                addView(ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = RoundOutline(12f.dp) }, FrameLayout.LayoutParams(MATCH, MATCH))
            }, lp(48.dp, 48.dp).m(r = 14.dp))
            val tc = a.vbox(); tc.addView(a.label("", 15.5f, Pal.text, lines = 1), lp(MATCH, WRAP)); tc.addView(a.label("", 12.5f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 3.dp))
            r.addView(tc, lp(0, WRAP, 1f))
            r.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            return object : RecyclerView.ViewHolder(r) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, p: Int) {
            val r = h.itemView as ViewGroup
            val box = r.getChildAt(0) as FrameLayout
            val ic = box.getChildAt(0) as ImageView; val art = box.getChildAt(1) as ImageView
            val tc = r.getChildAt(1) as ViewGroup
            val t1 = tc.getChildAt(0) as TextView; val t2 = tc.getChildAt(1) as TextView
            art.setImageDrawable(null); ic.visibility = View.VISIBLE
            when (val x = rows[p]) {
                is Song -> {
                    val now = Player.current?.file == x.file
                    ic.setImageDrawable(Ic("audio", Kind.AUDIO.color))
                    t1.text = x.title; t1.setTextColor(if (now) Pal.accent else Pal.text)
                    t2.text = x.artist + "  ·  " + mmss(x.ms)
                    Thumbs.load(art, x.file, Kind.AUDIO, 128) { ic.visibility = View.INVISIBLE }
                    r.setOnClickListener { val q = rows.filterIsInstance<Song>(); Player.play(a, q, q.indexOf(x)); a.push(NowPlayingScreen(a)) }
                    r.setOnLongClickListener { songMenu(x); true }
                }
                is Pair<*, *> -> {
                    @Suppress("UNCHECKED_CAST") val g = x as Pair<String, List<Song>>
                    ic.setImageDrawable(Ic(if (tab == 3) "list" else if (tab == 2) "user" else "audio", Kind.AUDIO.color))
                    t1.text = g.first; t1.setTextColor(Pal.text)
                    t2.text = L.t("${g.second.size} canciones", "${g.second.size} songs")
                    g.second.firstOrNull()?.let { s -> if (tab != 3) Thumbs.load(art, s.file, Kind.AUDIO, 128) { ic.visibility = View.INVISIBLE } }
                    r.setOnClickListener { a.push(MusicScreen(a, g.first, g.second)) }
                    r.setOnLongClickListener {
                        if (tab == 3) Dlg(a).title(g.first).btn(L.t("Cancelar", "Cancel"), Pal.sub).btn(L.t("Borrar lista", "Delete list"), Pal.danger) {
                            val m = Playlists.all(); m.remove(g.first); Playlists.save(m); build()
                        }.show()
                        true
                    }
                }
            }
        }
    }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox(); tc.addView(a.label(title ?: L.t("Música", "Music"), 20f, Pal.text, true, 1), lp(MATCH, WRAP)); tc.addView(sub, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        if (fixed == null) bar.addView(a.iconBtn("sort") { SortPick.show(a, "music", listOf(SortPick.Opt("text", "Título", "Title"), SortPick.Opt("user", "Artista", "Artist"), SortPick.Opt("audio", "Álbum", "Album"), SortPick.Opt("clock", "Duración", "Length", true), SortPick.DATE, SortPick.SIZE)) { build() } })
        bar.addView(a.iconBtn("shuffle") { val q = rows.filterIsInstance<Song>().ifEmpty { songs }; if (q.isNotEmpty()) { Player.shuffle = true; Player.play(a, q, q.indices.random()); a.push(NowPlayingScreen(a)) } })
        outer.addView(bar, lp(MATCH, WRAP))
        if (fixed == null) {
            listOf(L.t("Canciones", "Songs"), L.t("Álbumes", "Albums"), L.t("Artistas", "Artists"), L.t("Listas", "Playlists")).forEachIndexed { i, t ->
                chips.addView(a.label(t, 13.5f, Pal.text, true).apply { setPadding(14.dp, 9.dp, 14.dp, 9.dp); setOnClickListener { tab = i; paintChips(); build(); list.scheduleLayoutAnimation() } }, lp(WRAP, WRAP).m(r = 6.dp))
            }
            outer.addView(android.widget.HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, lp(MATCH, WRAP))
            paintChips()
        }
        // buscar canción, artista o álbum
        val sb = a.hbox().apply { background = round(Pal.card, 18f); setPadding(14.dp, 0, 6.dp, 0); gravity = Gravity.CENTER_VERTICAL }
        sb.addView(ImageView(a).apply { setImageDrawable(Ic("search", Pal.sub)) }, lp(18.dp, 18.dp))
        val et = a.inputField("", L.t("Buscar canción, artista o álbum", "Search song, artist or album")).apply { background = null; setPadding(10.dp, 11.dp, 6.dp, 11.dp); textSize = 15f; typeface = android.graphics.Typeface.DEFAULT }
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { query = s?.toString() ?: ""; build() }
        })
        sb.addView(et, lp(0, WRAP, 1f))
        outer.addView(sb, lp(MATCH, WRAP).m(l = 14.dp, r = 14.dp, t = 4.dp, b = 6.dp))
        outer.addView(list, lp(MATCH, 0, 1f))
        outer.addView(mini, lp(MATCH, WRAP))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        list.layoutManager = LinearLayoutManager(a); list.adapter = adapter
        list.clipToPadding = false; list.setPadding(8.dp, 0, 8.dp, 20.dp)
        list.layoutAnimation = android.view.animation.LayoutAnimationController(android.view.animation.AnimationSet(true).apply {
            addAnimation(android.view.animation.AlphaAnimation(0f, 1f)); addAnimation(android.view.animation.TranslateAnimation(0f, 0f, 18f.dp, 0f)); duration = 280
        }, 0.04f)
        Player.listeners.add(listener)
        if (android.os.Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 5)
        if (fixed != null) { songs = fixed; build() } else load()
        paintMini()
    }

    private fun paintChips() {
        for (i in 0 until chips.childCount) (chips.getChildAt(i) as TextView).apply {
            val on = i == tab; setTextColor(if (on) Color.WHITE else Pal.text); background = ripple(round(if (on) Pal.accent else Pal.card, 16f), 16f)
        }
    }

    private fun load() {
        Ops.io.execute {
            val out = ArrayList<Song>()
            try {
                a.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION),
                    "${MediaStore.Audio.Media.DURATION} >= 20000", null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE")?.use { c ->
                    while (c.moveToNext()) {
                        val p = c.getString(0) ?: continue
                        if (p.contains("/.")) continue
                        val ar = c.getString(2)?.takeIf { it != "<unknown>" } ?: L.t("Desconocido", "Unknown")
                        if (FolderLock.visible(File(p))) out.add(Song(File(p), c.getString(1) ?: File(p).nameWithoutExtension, ar, c.getString(3) ?: "", c.getLong(4)))
                    }
                }
            } catch (_: Exception) {}
            Ops.main.post { songs = out; build(); list.scheduleLayoutAnimation() }
        }
    }

    private var query = ""
    private fun nrm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
    private val shownSongs: List<Song> get() {
        val w = nrm(query).split(' ').filter { it.isNotBlank() }
        val all = SortPick.sort("music", songs, listOf(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }, compareBy(String.CASE_INSENSITIVE_ORDER) { it.artist }, compareBy(String.CASE_INSENSITIVE_ORDER) { it.album }, compareBy { it.ms }, compareBy { it.file.lastModified() }, compareBy { it.file.length() }))
        if (w.isEmpty()) return all
        return all.filter { s -> val t = nrm(s.title + " " + s.artist + " " + s.album + " " + s.file.name); w.all { t.contains(it) } }
    }

    private fun build() {
        val songs = shownSongs
        rows.clear()
        when {
            fixed != null || tab == 0 -> rows.addAll(songs)
            tab == 1 -> rows.addAll(songs.groupBy { it.album.ifEmpty { L.t("Sin álbum", "No album") } }.toSortedMap(String.CASE_INSENSITIVE_ORDER).map { it.key to it.value })
            tab == 2 -> rows.addAll(songs.groupBy { it.artist }.toSortedMap(String.CASE_INSENSITIVE_ORDER).map { it.key to it.value })
            else -> {
                val byPath = songs.associateBy { it.file.absolutePath }
                Playlists.all().forEach { (k, v) -> rows.add(k to v.mapNotNull { byPath[it] }) }
            }
        }
        sub.text = if (tab == 3 && fixed == null) L.t("${rows.size} listas", "${rows.size} playlists") else L.t("${rows.filterIsInstance<Song>().size.takeIf { it > 0 } ?: songs.size} canciones", "${songs.size} songs")
        adapter.notifyDataSetChanged()
        if (tab == 3 && rows.isEmpty() && fixed == null) a.toast(L.t("Mantén presionada una canción para agregarla a una lista", "Long-press a song to add it to a playlist"))
    }

    private fun songMenu(s: Song) {
        Dlg(a).title(s.title).message(s.artist)
            .option("list", L.t("Agregar a una lista", "Add to playlist")) { addToList(s) }
            .option("next", L.t("Reproducir después", "Play next")) {
                if (Player.queue.isEmpty()) Player.play(a, listOf(s), 0)
                else { val q = Player.queue.toMutableList(); q.add(Player.index + 1, s); Player.queue = q; a.toast(L.t("Sonará después", "Plays next")) }
            }
            .option("share", L.t("Compartir", "Share")) { Open.share(a, listOf(s.file)) }
            .option("folder", L.t("Ir a la carpeta", "Go to folder")) { s.file.parentFile?.let { a.push(FilesScreen(a, Mode.Folder(it))) } }
            .show()
    }

    private fun addToList(s: Song) {
        val m = Playlists.all()
        val d = Dlg(a).title(L.t("Agregar a una lista", "Add to playlist"))
        m.keys.forEach { k -> d.option("list", k) { m[k]!!.add(s.file.absolutePath); Playlists.save(m); a.toast(L.t("Agregada a ", "Added to ") + k) } }
        d.option("plus", L.t("Lista nueva", "New playlist")) {
            a.askName(L.t("Lista nueva", "New playlist"), L.t("Mi lista", "My playlist"), L.t("Crear", "Create"), false) { n -> m[n] = mutableListOf(s.file.absolutePath); Playlists.save(m); a.toast(L.t("Agregada a ", "Added to ") + n) }
        }
        d.show()
    }

    private fun paintMini() {
        mini.removeAllViews()
        val s = Player.current ?: return
        if (Player.mp == null) return
        mini.background = round(Pal.card, 0f); mini.elevation = 8f.dp
        mini.setPadding(14.dp, 10.dp, 8.dp, 10.dp)
        val art = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = RoundOutline(10f.dp); background = round(Pal.accentSoft, 10f); setImageDrawable(Ic("audio", Pal.accent)) }
        Thumbs.load(art, s.file, Kind.AUDIO, 128) {}
        mini.addView(art, lp(44.dp, 44.dp).m(r = 12.dp))
        val tc = a.vbox(); tc.addView(a.label(s.title, 14.5f, Pal.text, true, 1), lp(MATCH, WRAP)); tc.addView(a.label(s.artist, 12f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 2.dp))
        mini.addView(tc, lp(0, WRAP, 1f))
        mini.addView(a.iconBtn(if (Player.playing) "pause" else "play", Pal.text) { Player.send(a, "toggle") })
        mini.addView(a.iconBtn("next", Pal.text) { Player.send(a, "next") })
        mini.setOnClickListener { a.push(NowPlayingScreen(a)) }
        if (list.adapter != null) adapter.notifyDataSetChanged()
    }

    override fun back(): Boolean { Player.listeners.remove(listener); return false }
    override fun resume() { paintMini() }
}

// =================== PANTALLA: Sonando ahora ===================
class NowPlayingScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val disc = FrameLayout(a)
    private val art = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = RoundOutline(130f.dp) }
    private val note = ImageView(a).apply { setImageDrawable(Ic("audio", Color.WHITE, 1.4f)) }
    private val title = a.label("", 21f, Color.WHITE, true, 2).apply { gravity = Gravity.CENTER }
    private val artist = a.label("", 14.5f, 0xCCFFFFFF.toInt(), lines = 1).apply { gravity = Gravity.CENTER }
    private val seek = SeekBar(a)
    private val cur = a.label("0:00", 12f, 0xCCFFFFFF.toInt()); private val tot = a.label("0:00", 12f, 0xCCFFFFFF.toInt())
    private val play = ImageView(a)
    private val shuf = ImageView(a); private val rep = ImageView(a)
    private val spin = ObjectAnimator.ofFloat(disc, "rotation", 0f, 360f).apply { duration = 16000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator() }
    private val listener: () -> Unit = { paint() }
    private val tick = object : Runnable { override fun run() { if (!dragging) { seek.max = Player.dur.coerceAtLeast(1); seek.progress = Player.pos; cur.text = mmss(Player.pos.toLong()) }; view.postDelayed(this, 500) } }
    private var dragging = false
    private var lastFile: File? = null

    init {
        view.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2A1F4D.toInt(), 0xFF0B0B12.toInt()))
        val col = a.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(28.dp, 0, 28.dp, 30.dp) }
        val bar = a.hbox().apply { setPadding(0, 6.dp, 0, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back", Color.WHITE) { a.onBackPressed() })
        bar.addView(a.label(L.t("Sonando", "Now playing"), 17f, Color.WHITE, true), lp(0, WRAP, 1f).m(l = 4.dp))
        col.addView(bar, lp(MATCH, WRAP))
        disc.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF9B5CF6.toInt(), Pal.accent)).apply { shape = GradientDrawable.OVAL }
        disc.elevation = 18f.dp
        disc.addView(note, FrameLayout.LayoutParams(90.dp, 90.dp, Gravity.CENTER))
        disc.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
        disc.addView(View(a).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF0B0B12.toInt()); setStroke(3.dp, 0x55FFFFFF) } }, FrameLayout.LayoutParams(34.dp, 34.dp, Gravity.CENTER))
        col.addView(disc, lp(260.dp, 260.dp).m(t = 18.dp))
        col.addView(title, lp(MATCH, WRAP).m(t = 34.dp)); col.addView(artist, lp(MATCH, WRAP).m(t = 6.dp))
        seek.progressTintList = android.content.res.ColorStateList.valueOf(0xFFB794FF.toInt()); seek.thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        seek.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x55FFFFFF)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { if (u) cur.text = mmss(p.toLong()) }
            override fun onStartTrackingTouch(s: SeekBar?) { dragging = true }
            override fun onStopTrackingTouch(s: SeekBar?) { dragging = false; Player.seek(seek.progress) }
        })
        col.addView(seek, lp(MATCH, WRAP).m(t = 26.dp))
        val times = a.hbox(); times.addView(cur, lp(0, WRAP, 1f)); times.addView(tot)
        col.addView(times, lp(MATCH, WRAP).m(l = 16.dp, r = 16.dp, t = 4.dp))
        val ctrl = a.hbox().apply { gravity = Gravity.CENTER }
        fun small(v: ImageView, f: () -> Unit) = v.apply { setPadding(13.dp, 13.dp, 13.dp, 13.dp); background = ripple(null, 30f); setOnClickListener { f(); paint() }; press(0.85f) }
        ctrl.addView(small(shuf) { Player.shuffle = !Player.shuffle }, lp(48.dp, 48.dp))
        ctrl.addView(a.iconBtn("prev", Color.WHITE, 58, 15) { Player.send(a, "prev") })
        play.apply { setPadding(22.dp, 22.dp, 22.dp, 22.dp); background = ripple(round(Color.WHITE, 40f), 40f); setOnClickListener { Player.send(a, "toggle") }; press(0.88f) }
        ctrl.addView(play, lp(78.dp, 78.dp).m(l = 14.dp, r = 14.dp))
        ctrl.addView(a.iconBtn("next", Color.WHITE, 58, 15) { Player.send(a, "next") })
        ctrl.addView(small(rep) { Player.repeat = !Player.repeat }, lp(48.dp, 48.dp))
        col.addView(ctrl, lp(MATCH, WRAP).m(t = 22.dp))
        view.addView(ScrollView(a).apply { addView(col) }, FrameLayout.LayoutParams(MATCH, MATCH))
        Player.listeners.add(listener)
        paint(); tick.run()
        disc.scaleX = 0.7f; disc.scaleY = 0.7f; disc.animate().scaleX(1f).scaleY(1f).setDuration(500).setInterpolator(android.view.animation.OvershootInterpolator(1.5f)).start()
    }

    private fun paint() {
        val s = Player.current
        title.text = s?.title ?: ""; artist.text = s?.artist ?: ""
        tot.text = mmss(Player.dur.toLong())
        play.setImageDrawable(Ic(if (Player.playing) "pause" else "play", 0xFF1B1530.toInt()))
        shuf.setImageDrawable(Ic("shuffle", if (Player.shuffle) 0xFFB794FF.toInt() else 0x88FFFFFF.toInt(), 2f))
        rep.setImageDrawable(Ic("repeat", if (Player.repeat) 0xFFB794FF.toInt() else 0x88FFFFFF.toInt(), 2f))
        if (Player.playing) { if (spin.isPaused) spin.resume() else if (!spin.isStarted) spin.start() } else spin.pause()
        if (s != null && s.file != lastFile) {
            lastFile = s.file; art.setImageDrawable(null); note.visibility = View.VISIBLE
            Thumbs.load(art, s.file, Kind.AUDIO, 600) { note.visibility = View.INVISIBLE; art.alpha = 0f; art.animate().alpha(1f).setDuration(300).start() }
        }
    }

    override fun back(): Boolean { Player.listeners.remove(listener); view.removeCallbacks(tick); spin.cancel(); return false }
}

@Suppress("unused") private fun ProgressBar.n() {}
