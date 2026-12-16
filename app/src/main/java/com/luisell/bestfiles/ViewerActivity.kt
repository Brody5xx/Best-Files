package com.luisell.bestfiles

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.MediaController
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.VideoView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

/** Visor: fotos, videos, música, PDF y texto dentro de la app */
class ViewerActivity : Activity() {
    companion object {
        /** Lista para deslizar (por ejemplo, las fotos de un lugar del mapa); si no, se usan las de la carpeta */
        @Volatile var pendingList: List<File>? = null

        fun open(a: Activity, f: File, edit: Boolean = false, name: String? = null, list: List<File>? = null) {
            pendingList = list
            a.startActivity(Intent(a, ViewerActivity::class.java).putExtra("path", f.absolutePath).putExtra("edit", edit).putExtra("name", name))
            @Suppress("DEPRECATION") a.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
    }

    // nombre que se muestra (en la papelera el archivo guardado no tiene su nombre real)
    private val fname: String get() = intent.getStringExtra("name") ?: file.name
    private val readOnly get() = intent.getStringExtra("name") != null
    private lateinit var root: FrameLayout
    private lateinit var top: View
    private lateinit var titleT: TextView
    private lateinit var countT: TextView
    private var file: File = File("/")
    private var siblings: List<File> = emptyList()
    private var index = 0
    private var player: MediaPlayer? = null
    private var pdf: PdfRenderer? = null
    private var pfd: ParcelFileDescriptor? = null
    private val pdfExec = Executors.newSingleThreadExecutor()
    private var uiShown = true
    private val tick = Runnable { tickAudio() }
    private var audioViews: AudioViews? = null
    // editor de texto
    private var editing = false
    private var dirty = false
    private var editBox: android.widget.EditText? = null
    private var readView: TextView? = null
    private var textScroll: ScrollView? = null
    private var textLoaded = false
    private var tooBig = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this); L.update(); Pal.update(this)
        file = File(intent.getStringExtra("path") ?: "/")
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)
        val kind = kindOf(fname, false)
        val given = pendingList?.takeIf { l -> l.any { it.absolutePath == file.absolutePath } }
        pendingList = null
        if (given != null && !readOnly) {
            siblings = given.filter { kindOf(it.name, false) == kind }
            index = siblings.indexOfFirst { it.absolutePath == file.absolutePath }.coerceAtLeast(0)
        } else if ((kind == Kind.IMAGE || kind == Kind.AUDIO) && !readOnly) {
            siblings = (file.parentFile?.listFiles() ?: emptyArray())
                .filter { it.isFile && kindOf(it.name, false) == kind && (Prefs.hidden || !it.name.startsWith(".")) }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            index = siblings.indexOfFirst { it.absolutePath == file.absolutePath }.coerceAtLeast(0)
            if (siblings.isEmpty()) siblings = listOf(file)
        }
        buildTop()
        show(kind, 0)
    }

    private fun buildTop() {
        val bar = hbox().apply {
            setPadding(6.dp, 8.dp, 6.dp, 8.dp)
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB3000000.toInt(), 0x00000000))
        }
        bar.addView(iconBtn("back", Color.WHITE) { @Suppress("DEPRECATION") onBackPressed() })
        val col = vbox()
        titleT = label("", 16f, Color.WHITE, true, 1)
        countT = label("", 12f, 0xCCFFFFFF.toInt(), lines = 1)
        col.addView(titleT, lp(MATCH, WRAP)); col.addView(countT, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(col, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(iconBtn("textsize", Color.WHITE) { DocView.textSize = if (DocView.textSize >= 22f) 14f else DocView.textSize + 2f; show(kindOf(fname, false), 0); toast(L.t("Tamaño de letra: ", "Text size: ") + DocView.textSize.toInt()) }.apply { tag = "textsize" })
        bar.addView(iconBtn("edit", Color.WHITE) { if (editing) save() else startEdit() }.apply { tag = "edit" })
        bar.addView(iconBtn("edit", Color.WHITE) {
            // llenar y firmar: se abre en la pantalla principal de Best Files
            startActivity(Intent(this, MainActivity::class.java).putExtra("signPdf", file.absolutePath).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)); finish()
        }.apply { tag = "sign" })
        bar.addView(iconBtn(if (Favs.has(file)) "starfill" else "star", if (Favs.has(file)) 0xFFF5A524.toInt() else Color.WHITE) { v ->
            val on = Favs.toggle(file)
            (v as ImageView).setImageDrawable(Ic(if (on) "starfill" else "star", if (on) 0xFFF5A524.toInt() else Color.WHITE))
            v.animate().scaleX(1.3f).scaleY(1.3f).setDuration(110).withEndAction { v.animate().scaleX(1f).scaleY(1f).setDuration(140).start() }.start()
            toast(if (on) L.t("Agregado a favoritos", "Added to favorites") else L.t("Quitado de favoritos", "Removed from favorites"))
        }.apply { tag = "star"; visibility = if (file.absolutePath.startsWith(cacheDir.absolutePath)) View.GONE else View.VISIBLE })
        bar.addView(iconBtn("tv", Color.WHITE) { Cast.show(this, file) }.apply { tag = "tv" })
        bar.addView(iconBtn("share", Color.WHITE) { Open.share(this, listOf(file)) })
        bar.addView(iconBtn("open", Color.WHITE) { Open.with(this, file, true) })
        bar.addView(iconBtn("info", Color.WHITE) { info() })
        top = bar
        root.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
    }

    private fun setTitle() {
        titleT.text = fname
        (top as? android.view.ViewGroup)?.findViewWithTag<View>("textsize")?.visibility = if (DocView.canOpen(fname)) View.VISIBLE else View.GONE
        (top as? android.view.ViewGroup)?.findViewWithTag<View>("edit")?.visibility = if (!readOnly && (kindOf(fname, false) == Kind.TEXT || file.length() == 0L)) View.VISIBLE else View.GONE
        (top as? android.view.ViewGroup)?.findViewWithTag<View>("sign")?.visibility = if (!readOnly && kindOf(fname, false) == Kind.PDF && intent.getStringExtra("path")?.startsWith(cacheDir.absolutePath) != true) View.VISIBLE else View.GONE
        (top as? android.view.ViewGroup)?.findViewWithTag<View>("tv")?.visibility = kindOf(fname, false).let { if (it == Kind.IMAGE || it == Kind.VIDEO || it == Kind.AUDIO) View.VISIBLE else View.GONE }
        countT.text = (if (siblings.size > 1) "${index + 1} / ${siblings.size}  ·  " else "") + fmtSize(file.length())
    }

    private fun clearContent() {
        player?.release(); player = null
        video?.release(); video = null
        root.removeCallbacks(tick)
        for (i in root.childCount - 1 downTo 0) if (root.getChildAt(i) != top) root.removeViewAt(i)
    }

    /** dir: 0 = primera vez, 1 = siguiente, -1 = anterior */
    private fun show(kind: Kind, dir: Int) {
        clearContent()
        setTitle()
        val v: View = when (kind) {
            Kind.IMAGE -> imageView()
            Kind.VIDEO -> videoView()
            Kind.AUDIO -> audioView()
            Kind.PDF -> pdfView()
            Kind.DOC, Kind.BOOK -> ZoomFrame(this).apply { addView(DocView.build(this@ViewerActivity, file) { t -> titleT.text = t }, FrameLayout.LayoutParams(MATCH, MATCH)) }
            else -> textView()
        }
        root.addView(v, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        if (dir != 0) { v.translationX = dir * 80f.dp; v.alpha = 0f; v.animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start() }
        else { v.alpha = 0f; v.scaleX = 0.94f; v.scaleY = 0.94f; v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(DecelerateInterpolator(2f)).start() }
    }

    private fun go(d: Int) {
        if (siblings.size < 2) return
        val n = index + d
        if (n < 0 || n >= siblings.size) return
        index = n; file = siblings[n]
        show(kindOf(fname, false), d)
    }

    private fun toggleUi() {
        uiShown = !uiShown
        top.animate().alpha(if (uiShown) 1f else 0f).translationY(if (uiShown) 0f else (-20f).dp).setDuration(200).start()
    }

    // ---------- Foto ----------
    private fun imageView(): View {
        val z = ZoomImageView(this)
        z.onTap = { toggleUi() }
        z.onSwipe = { d -> go(d) }
        val spin = ProgressBar(this).apply { indeterminateTintList = ColorStateList.valueOf(Color.WHITE) }
        val box = FrameLayout(this)
        box.addView(z, FrameLayout.LayoutParams(MATCH, MATCH))
        box.addView(spin, FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.CENTER))
        val f = file
        Ops.io.execute {
            val dm = resources.displayMetrics
            var d: Drawable? = null
            var b: Bitmap? = null
            try {
                if (Build.VERSION.SDK_INT >= 28 && (extOf(f.name) == "gif" || extOf(f.name) == "webp")) {
                    d = android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(f))
                } else b = Thumbs.decodeSampled(f, minOf(dm.widthPixels * 2, 4096), minOf(dm.heightPixels * 2, 4096))
            } catch (_: Throwable) {}
            Ops.main.post {
                if (f != file) return@post
                spin.visibility = View.GONE
                when {
                    d != null -> { z.setImageDrawable(d); (d as? android.graphics.drawable.Animatable)?.start() }
                    b != null -> z.setImageBitmap(b)
                    else -> box.addView(label(L.t("No se pudo abrir la imagen", "Couldn't open the image"), 15f, Color.WHITE), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
                }
            }
        }
        return box
    }

    // ---------- Video ----------
    private var video: VideoPlayer? = null
    private fun videoView(): View {
        val v = VideoPlayer(this, file) { show -> if (show != uiShown) toggleUi() }
        video = v
        return v.view
    }

    // ---------- Música ----------
    private class AudioViews(val disc: View, val seek: SeekBar, val cur: TextView, val dur: TextView, val play: ImageView, val spin: ObjectAnimator)

    private fun audioView(): View {
        val col = vbox().apply { gravity = Gravity.CENTER; setPadding(30.dp, 80.dp, 30.dp, 40.dp) }
        col.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF2A1F4D.toInt(), 0xFF0B0B12.toInt()))
        val disc = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF9B5CF6.toInt(), 0xFF3D7BFF.toInt())).apply { shape = GradientDrawable.OVAL }
            elevation = 16f.dp
        }
        val art = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = RoundOutline(130f.dp) }
        val note = ImageView(this).apply { setImageDrawable(Ic("audio", Color.WHITE, 1.4f)) }
        disc.addView(note, FrameLayout.LayoutParams(90.dp, 90.dp, Gravity.CENTER))
        disc.addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
        disc.addView(View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF0B0B12.toInt()); setStroke(3.dp, 0x55FFFFFF) } }, FrameLayout.LayoutParams(34.dp, 34.dp, Gravity.CENTER))
        col.addView(disc, lp(250.dp, 250.dp))
        Thumbs.load(art, file, Kind.AUDIO, 600) { note.visibility = View.INVISIBLE }
        col.addView(label(fname.substringBeforeLast('.'), 19f, Color.WHITE, true, 2).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 34.dp))
        val seek = SeekBar(this).apply {
            progressTintList = ColorStateList.valueOf(0xFFB794FF.toInt()); thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0x55FFFFFF)
        }
        col.addView(seek, lp(MATCH, WRAP).m(t = 28.dp))
        val times = hbox()
        val cur = label("0:00", 12f, 0xCCFFFFFF.toInt()); val dur = label("0:00", 12f, 0xCCFFFFFF.toInt())
        times.addView(cur, lp(0, WRAP, 1f)); times.addView(dur)
        col.addView(times, lp(MATCH, WRAP).m(l = 16.dp, r = 16.dp, t = 4.dp))
        val ctrl = hbox().apply { gravity = Gravity.CENTER }
        ctrl.addView(iconBtn("prev", Color.WHITE, 56, 14) { go(-1) })
        val play = ImageView(this).apply {
            setImageDrawable(Ic("pause", 0xFF1B1530.toInt())); setPadding(22.dp, 22.dp, 22.dp, 22.dp)
            background = ripple(round(Color.WHITE, 40f), 40f)
            setOnClickListener { togglePlay() }
        }.press(0.88f)
        ctrl.addView(play, lp(76.dp, 76.dp).m(l = 22.dp, r = 22.dp))
        ctrl.addView(iconBtn("next", Color.WHITE, 56, 14) { go(1) })
        col.addView(ctrl, lp(MATCH, WRAP).m(t = 20.dp))

        val spin = ObjectAnimator.ofFloat(disc, "rotation", 0f, 360f).apply { duration = 14000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator() }
        audioViews = AudioViews(disc, seek, cur, dur, play, spin)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) { player?.seekTo(p); cur.text = mmss(p) } }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        try {
            val mp = MediaPlayer()
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { p ->
                seek.max = p.duration; dur.text = mmss(p.duration); p.start(); spin.start(); tickAudio()
            }
            mp.setOnCompletionListener { if (index < siblings.size - 1) go(1) else { setPlayIcon(false); spin.pause() } }
            mp.prepareAsync()
            player = mp
        } catch (_: Exception) {}
        return col
    }

    private fun togglePlay() {
        val p = player ?: return
        val av = audioViews ?: return
        if (p.isPlaying) { p.pause(); av.spin.pause(); setPlayIcon(false) }
        else { p.start(); if (av.spin.isStarted) av.spin.resume() else av.spin.start(); setPlayIcon(true); tickAudio() }
        av.play.animate().scaleX(1.12f).scaleY(1.12f).setDuration(90).withEndAction { av.play.animate().scaleX(1f).scaleY(1f).setDuration(160).start() }.start()
    }

    private fun setPlayIcon(playing: Boolean) { audioViews?.play?.setImageDrawable(Ic(if (playing) "pause" else "play", 0xFF1B1530.toInt())) }

    private fun tickAudio() {
        val p = player ?: return
        val av = audioViews ?: return
        try { av.seek.progress = p.currentPosition; av.cur.text = mmss(p.currentPosition) } catch (_: Exception) {}
        root.removeCallbacks(tick)
        root.postDelayed(tick, 400)
    }

    private fun mmss(ms: Int): String { val s = ms / 1000; return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60) }

    // ---------- PDF ----------
    private fun pdfView(): View {
        val box = FrameLayout(this).apply { setBackgroundColor(0xFF2B2F36.toInt()) }
        val r = try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            PdfRenderer(pfd!!)
        } catch (_: Exception) { null }
        pdf = r
        if (r == null) {
            box.addView(label(L.t("No se pudo abrir este PDF (puede tener contraseña)", "Couldn't open this PDF (it may be password protected)"), 15f, Color.WHITE).apply { gravity = Gravity.CENTER; setPadding(30.dp, 0, 30.dp, 0) }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
            return box
        }
        val n = r.pageCount
        val w = resources.displayMetrics.widthPixels - 16.dp
        var q = 1f   // calidad: con zoom se dibuja la página más grande para que se vea nítida
        val cache = object : LruCache<Int, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 5).toInt()) { override fun sizeOf(k: Int, v: Bitmap) = v.byteCount / 1024 }
        val ratios = FloatArray(n)
        synchronized(r) { for (i in 0 until n) r.openPage(i).use { ratios[i] = it.height.toFloat() / it.width } }
        val pageT = label("1 / $n", 13f, Color.WHITE, true).apply { background = round(0x99000000.toInt(), 14f); setPadding(14.dp, 7.dp, 14.dp, 7.dp) }
        val rv = RecyclerView(this)
        rv.layoutManager = LinearLayoutManager(this)
        rv.clipToPadding = false
        rv.setPadding(8.dp, 70.dp, 8.dp, 40.dp)
        rv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = n
            override fun onCreateViewHolder(p: ViewGroup, t: Int) = object : RecyclerView.ViewHolder(ImageView(this@ViewerActivity).apply {
                setBackgroundColor(Color.WHITE); scaleType = ImageView.ScaleType.FIT_XY
            }) {}
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
                val iv = h.itemView as ImageView
                iv.layoutParams = RecyclerView.LayoutParams(MATCH, (w * ratios[i]).toInt()).apply { bottomMargin = 8.dp }
                iv.tag = i
                val c = cache.get(i)
                if (c != null) { iv.setImageBitmap(c); return }
                if (iv.drawable == null || iv.getTag(R.id.page) != i) iv.setImageDrawable(null)
                iv.setTag(R.id.page, i)
                val qq = q
                pdfExec.execute {
                    val bm = try {
                        synchronized(r) {
                            r.openPage(i).use { pg ->
                                // con zoom, más pixeles (pero sin pasar de ~16 millones por página)
                                var bw = (w * qq).toInt(); var bh = (w * qq * ratios[i]).toInt().coerceAtLeast(1)
                                val maxPx = 16_000_000f
                                if (bw.toFloat() * bh > maxPx) { val k = Math.sqrt((maxPx / (bw.toFloat() * bh)).toDouble()).toFloat(); bw = (bw * k).toInt(); bh = (bh * k).toInt().coerceAtLeast(1) }
                                val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                                b.eraseColor(Color.WHITE); pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b
                            }
                        }
                    } catch (_: Exception) { null }
                    if (bm != null) { if (qq == q) cache.put(i, bm); iv.post { if (iv.tag == i && qq == q) { val had = iv.drawable != null; iv.setImageBitmap(bm); if (!had) { iv.alpha = 0f; iv.animate().alpha(1f).setDuration(150).start() } } } }
                }
            }
        }
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(v: RecyclerView, dx: Int, dy: Int) {
                val p = (v.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()
                if (p >= 0) pageT.text = "${p + 1} / $n"
            }
        })
        val zoom = ZoomFrame(this)
        zoom.addView(rv, FrameLayout.LayoutParams(MATCH, MATCH))
        zoom.onSettled = { sc ->
            val nq = when { sc >= 3.2f -> 4f; sc >= 2.2f -> 3f; sc >= 1.3f -> 2f; else -> 1f }
            if (nq != q) { q = nq; cache.evictAll(); rv.adapter?.notifyDataSetChanged() }
        }
        box.addView(zoom, FrameLayout.LayoutParams(MATCH, MATCH))
        box.addView(pageT, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 18.dp })
        return box
    }

    // ---------- Texto ----------
    private var code: CodeEdit? = null
    private var tools: View? = null
    private var findBar: View? = null

    private fun textView(): View {
        val bg = if (Pal.dark) 0xFF0F1115.toInt() else 0xFFFAFAFC.toInt()
        val box = FrameLayout(this).apply { setBackgroundColor(bg) }
        val sv = ScrollView(this).apply { isFillViewport = true }
        val ce = CodeEdit(this, extOf(file.name)).apply {
            textSize = 14f; setTextColor(Pal.text); background = null; gravity = Gravity.TOP or Gravity.START
            setLineSpacing(0f, 1.25f)
            setBasePadding(10.dp, 78.dp, 16.dp, 140.dp)
            numbers = Prefs.sp.getBoolean("txt_numbers", true)
            if (extOf(file.name) in setOf("txt", "md", "srt", "csv")) typeface = Typeface.DEFAULT
            readOnlyMode(this)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            onChanged = { dirty = true; paintTools() }
        }
        sv.addView(ce, FrameLayout.LayoutParams(MATCH, WRAP))
        box.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))
        box.addView(buildTools(), FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        (top as? View)?.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xE6000000.toInt(), 0x99000000.toInt()))
        val f = file
        Ops.io.execute {
            val max = 1_500_000
            tooBig = f.length() > max
            val txt = try {
                val bytes = f.inputStream().use { s -> val b = ByteArray(minOf(f.length(), max.toLong()).toInt()); var o = 0; while (o < b.size) { val r = s.read(b, o, b.size - o); if (r < 0) break; o += r }; b }
                String(bytes, Charsets.UTF_8) + if (f.length() > max) L.t("\n\n… (archivo muy largo, se muestra solo el principio)", "\n\n… (very long file, only the beginning is shown)") else ""
            } catch (e: Exception) { L.t("No se pudo leer el archivo", "Couldn't read the file") }
            Ops.main.post {
                ce.setText(txt); ce.resetHistory(); dirty = false; ce.paintSyntax(); textLoaded = true; paintTools()
                if (intent.getBooleanExtra("edit", false) && !editing) startEdit()
            }
        }
        code = ce; textScroll = sv
        return box
    }

    private fun readOnlyMode(e: CodeEdit) {
        e.showSoftInputOnFocus = false; e.isCursorVisible = false; e.setTextIsSelectable(true)
        e.keyListener = null
    }

    // barra de abajo: deshacer, rehacer, buscar, ir a línea, números
    private val undoB by lazy { iconBtn("undo", Color.WHITE) { code?.undo() } }
    private val redoB by lazy { iconBtn("redo", Color.WHITE) { code?.redo() } }
    private fun buildTools(): View {
        val col = vbox()
        val fb = vbox().apply { background = round(0xF2202229.toInt(), 18f); setPadding(10.dp, 8.dp, 10.dp, 8.dp); visibility = View.GONE; elevation = 8f.dp }
        val q = inputField("", L.t("Buscar", "Find")).apply { setTextColor(Color.WHITE); setHintTextColor(0x99FFFFFF.toInt()); background = round(0x33FFFFFF, 12f); setPadding(12.dp, 10.dp, 12.dp, 10.dp); isSingleLine = true }
        val cnt = label("", 12.5f, 0xCCFFFFFF.toInt())
        val r1 = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        r1.addView(q, lp(0, WRAP, 1f)); r1.addView(cnt, lp(WRAP, WRAP).m(l = 8.dp, r = 4.dp))
        r1.addView(iconBtn("up", Color.WHITE) { code?.next(-1); cnt.text = pos() })
        r1.addView(iconBtn("chev", Color.WHITE) { code?.next(1); cnt.text = pos() }.apply { rotation = 90f })
        fb.addView(r1, lp(MATCH, WRAP))
        val rep = inputField("", L.t("Reemplazar con", "Replace with")).apply { setTextColor(Color.WHITE); setHintTextColor(0x99FFFFFF.toInt()); background = round(0x33FFFFFF, 12f); setPadding(12.dp, 10.dp, 12.dp, 10.dp); isSingleLine = true }
        val r2 = hbox().apply { gravity = Gravity.CENTER_VERTICAL; tag = "rep" }
        r2.addView(rep, lp(0, WRAP, 1f))
        fun small(t: String, go: () -> Unit) = label(t, 13.5f, Color.WHITE, true).apply { setPadding(12.dp, 10.dp, 12.dp, 10.dp); background = ripple(round(0x33FFFFFF, 12f), 12f); setOnClickListener { go() } }
        r2.addView(small(L.t("Uno", "One")) { if (!editing) startEdit(); code?.replaceCurrent(rep.text.toString()); cnt.text = pos() }, lp(WRAP, WRAP).m(l = 6.dp))
        r2.addView(small(L.t("Todos", "All")) { if (!editing) startEdit(); val n = code?.replaceAll(rep.text.toString()) ?: 0; toast(L.t("$n reemplazados", "$n replaced")); cnt.text = pos() }, lp(WRAP, WRAP).m(l = 6.dp))
        fb.addView(r2, lp(MATCH, WRAP).m(t = 8.dp))
        q.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { code?.find(s.toString()); cnt.text = pos() }
        })
        q.setOnEditorActionListener { _, _, _ -> code?.next(1); cnt.text = pos(); true }
        findBar = fb
        col.addView(fb, lp(MATCH, WRAP).m(10.dp, 0, 10.dp, 8.dp))
        val bar = hbox().apply { gravity = Gravity.CENTER; background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xE6000000.toInt(), 0x99000000.toInt())); setPadding(6.dp, 4.dp, 6.dp, 6.dp) }
        bar.addView(undoB); bar.addView(redoB)
        bar.addView(iconBtn("search", Color.WHITE) {
            val show = fb.visibility != View.VISIBLE
            fb.visibility = if (show) View.VISIBLE else View.GONE
            if (show) { fb.alpha = 0f; fb.translationY = 20f.dp; fb.animate().alpha(1f).translationY(0f).setDuration(200).start(); q.requestFocus()
                (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(q, 0) }
            else code?.find("")
        })
        bar.addView(label(L.t("Ir a línea", "Go to line"), 13.5f, Color.WHITE, true).apply { setPadding(12.dp, 10.dp, 12.dp, 10.dp); background = ripple(null, 12f); setOnClickListener { goLine() } })
        bar.addView(iconBtn("list", Color.WHITE) {
            val c = code ?: return@iconBtn
            c.numbers = !c.numbers; Prefs.sp.edit().putBoolean("txt_numbers", c.numbers).apply(); c.invalidate()
            toast(if (c.numbers) L.t("Números de línea: sí", "Line numbers: on") else L.t("Números de línea: no", "Line numbers: off"))
        })
        col.addView(bar, lp(MATCH, WRAP))
        tools = col
        return col
    }
    private fun pos(): String { val c = code ?: return ""; return if (c.count() == 0) "0" else "${c.current + 1}/${c.count()}" }
    private fun paintTools() {
        undoB.alpha = if (code?.canUndo() == true) 1f else 0.35f
        redoB.alpha = if (code?.canRedo() == true) 1f else 0.35f
        findBar?.findViewWithTag<View>("rep")?.visibility = if (readOnly) View.GONE else View.VISIBLE
    }

    private fun goLine() {
        val c = code ?: return
        val et = inputField("", L.t("Número de línea (1 a ${c.lineCount()})", "Line number (1 to ${c.lineCount()})")).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        Dlg(this).title(L.t("Ir a la línea", "Go to line")).add(et).btn(L.t("Cancelar", "Cancel"), Pal.sub).btn(L.t("Ir", "Go")) { et.text.toString().toIntOrNull()?.let { c.goToLine(it) } }.show()
        et.requestFocus()
    }

    private fun startEdit() {
        if (!textLoaded) return
        if (tooBig) { toast(L.t("El archivo es muy grande para editarlo aquí", "The file is too big to edit here")); return }
        if (readOnly) return
        val et = code ?: return
        et.keyListener = android.text.method.TextKeyListener.getInstance()
        et.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        et.showSoftInputOnFocus = true; et.isCursorVisible = true; et.isFocusable = true; et.isFocusableInTouchMode = true
        editBox = et; editing = true
        (top as? android.view.ViewGroup)?.findViewWithTag<ImageView>("edit")?.setImageDrawable(Ic("check", Color.WHITE, 2.4f))
        titleT.text = L.t("Editando: ", "Editing: ") + file.name
        et.requestFocus(); if (et.selectionStart <= 0) et.setSelection(et.text.length)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(et, 0)
        paintTools()
    }

    private fun save(close: Boolean = false) {
        val et = editBox ?: return
        val text = et.text.toString()
        try {
            val tmp = File(file.parentFile, ".${file.name}.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() }
            Ops.scan(this, listOf(file))
            dirty = false
            toast(L.t("Guardado", "Saved"))
        } catch (e: Exception) { toast(L.t("No se pudo guardar: ", "Couldn't save: ") + (e.message ?: "")); return }
        if (close) { finish(); return }
        editing = false
        (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(et.windowToken, 0)
        code?.let { readOnlyMode(it) }
        (top as? android.view.ViewGroup)?.findViewWithTag<ImageView>("edit")?.setImageDrawable(Ic("edit", Color.WHITE))
        setTitle()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (editing && dirty) {
            Dlg(this).title(L.t("¿Guardar los cambios?", "Save changes?"))
                .btn(L.t("No guardar", "Don't save"), Pal.danger) { finish() }
                .btn(L.t("Guardar", "Save")) { save(true) }.show()
            return
        }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    private fun info() {
        if (kindOf(fname, false) == Kind.IMAGE && !file.absolutePath.startsWith(cacheDir.absolutePath)) { PhotoDetails.show(this, file); return }
        val col = vbox()
        fun row(k: String, v: String) {
            col.addView(label(k, 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 10.dp))
            col.addView(label(v, 15f, Pal.text).apply { setTextIsSelectable(true) }, lp(MATCH, WRAP).m(t = 3.dp))
        }
        row(L.t("Nombre", "Name"), fname)
        row(L.t("Ubicación", "Location"), file.parent ?: "")
        row(L.t("Tamaño", "Size"), fmtSize(file.length()))
        row(L.t("Modificado", "Modified"), fmtDate(file.lastModified()))
        if (kindOf(fname, false) == Kind.IMAGE) {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.absolutePath, o)
            if (o.outWidth > 0) row(L.t("Resolución", "Resolution"), "${o.outWidth} × ${o.outHeight}")
        }
        Dlg(this).title(L.t("Detalles", "Details")).scrollable(col).btn(L.t("Cerrar", "Close")).show()
    }

    override fun onUserLeaveHint() { super.onUserLeaveHint(); AppLock.left(); Vault.unlocked = false }
    // al volver se pide el PIN aquí mismo (antes se cerraba el archivo); así sigues donde estabas
    override fun onResume() { super.onResume(); AppLock.check(this) }

    override fun onPause() { super.onPause(); if (isFinishing) player?.pause(); video?.pause() }

    override fun onDestroy() {
        super.onDestroy()
        root.removeCallbacks(tick)
        player?.release(); player = null
        video?.release(); video = null
        try { pdfExec.shutdownNow(); pdf?.let { synchronized(it) { it.close() } }; pfd?.close() } catch (_: Exception) {}
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION") overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
}

/** Foto con zoom (pellizcar, doble toque) y deslizar para la siguiente */
class ZoomImageView(c: Context) : ImageView(c) {
    var onTap: () -> Unit = {}
    var onSwipe: (Int) -> Unit = {}
    private val m = Matrix()
    private var base = 1f
    private val vals = FloatArray(9)
    private var anim: ValueAnimator? = null

    init { scaleType = ScaleType.MATRIX }

    private fun scale(): Float { m.getValues(vals); return vals[Matrix.MSCALE_X] / base }

    private fun fit() {
        val d = drawable ?: return
        if (width == 0 || d.intrinsicWidth <= 0) return
        val s = minOf(width.toFloat() / d.intrinsicWidth, height.toFloat() / d.intrinsicHeight)
        base = s
        m.reset(); m.postScale(s, s)
        m.postTranslate((width - d.intrinsicWidth * s) / 2, (height - d.intrinsicHeight * s) / 2)
        imageMatrix = m
    }

    override fun setImageDrawable(drawable: Drawable?) { super.setImageDrawable(drawable); post { fit() } }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); fit() }

    private fun clamp() {
        val d = drawable ?: return
        val r = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        m.mapRect(r)
        var dx = 0f; var dy = 0f
        if (r.width() <= width) dx = (width - r.width()) / 2 - r.left else { if (r.left > 0) dx = -r.left; if (r.right < width) dx = width - r.right }
        if (r.height() <= height) dy = (height - r.height()) / 2 - r.top else { if (r.top > 0) dy = -r.top; if (r.bottom < height) dy = height - r.bottom }
        m.postTranslate(dx, dy)
    }

    private fun animateTo(target: Float, fx: Float, fy: Float) {
        anim?.cancel()
        val start = scale()
        var last = start
        anim = ValueAnimator.ofFloat(start, target).apply {
            duration = 260; interpolator = DecelerateInterpolator(2f)
            addUpdateListener {
                val v = it.animatedValue as Float
                m.postScale(v / last, v / last, fx, fy); last = v
                clamp(); imageMatrix = m
            }
            start()
        }
    }

    private val sgd = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            var f = d.scaleFactor
            val s = scale()
            if (s * f > 8f) f = 8f / s
            if (s * f < 0.8f) f = 0.8f / s
            m.postScale(f, f, d.focusX, d.focusY); clamp(); imageMatrix = m
            return true
        }
        override fun onScaleEnd(d: ScaleGestureDetector) { if (scale() < 1f) animateTo(1f, width / 2f, height / 2f) }
    })

    private val gd = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { onTap(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { animateTo(if (scale() > 1.2f) 1f else 2.6f, e.x, e.y); return true }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scale() <= 1.02f) return false
            m.postTranslate(-dx, -dy); clamp(); imageMatrix = m; return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (scale() > 1.02f || e1 == null) return false
            val ddx = e2.x - e1.x
            if (abs(ddx) > 80f.dp && abs(ddx) > abs(e2.y - e1.y)) { onSwipe(if (ddx < 0) 1 else -1); return true }
            return false
        }
    })

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        sgd.onTouchEvent(e)
        if (!sgd.isInProgress) gd.onTouchEvent(e)
        return true
    }
}
