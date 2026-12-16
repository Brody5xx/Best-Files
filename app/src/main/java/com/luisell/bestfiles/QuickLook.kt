package com.luisell.bestfiles

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.pdf.PdfRenderer
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.VideoView
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs

/**
 * Vista rápida: tocar la miniatura (el dibujito de la izquierda) muestra el archivo en grande sin abrirlo.
 * Desliza a los lados (o usa las flechas) para ver el siguiente.
 */
class QuickLook(private val a: MainActivity, list0: List<FItem>, idx0: Int, private val select: (FItem) -> Unit, private val more: ((FItem) -> Unit)? = null) {
    /** Cada nivel: la lista que se está viendo y en cuál vas (al entrar a una carpeta se agrega un nivel) */
    private val levels = arrayListOf(list0 to idx0)
    private val list get() = levels.last().first
    private var idx: Int
        get() = levels.last().second
        set(v) { levels[levels.size - 1] = levels.last().first to v }
    private val nested get() = levels.size > 1
    private val backBtn = ImageView(a)
    private val starBtn = ImageView(a)
    private fun paintStar() { val on = Favs.has(list[idx].file); starBtn.setImageDrawable(Ic(if (on) "starfill" else "star", if (on) 0xFFF5A524.toInt() else Pal.text)) }
    private val d = Dialog(a)
    private val card = a.vbox().apply { background = round(Pal.card, 28f); setPadding(0, 10.dp, 0, 12.dp) }
    private val name = a.label("", 16.5f, Pal.text, true, 2)
    private val info = a.label("", 12.5f, Pal.sub, lines = 1)
    private val count = a.label("", 12f, Pal.sub)
    private val stage = FrameLayout(a)
    private var player: MediaPlayer? = null
    private var video: VideoView? = null
    private val h = (a.resources.displayMetrics.heightPixels * 0.52f).toInt()
    private var token = 0

    init {
        // barrita de arriba para indicar que se puede bajar
        card.addView(View(a).apply { background = round(Pal.line, 3f) }, lp(40.dp, 5.dp).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = 10.dp })
        val head = a.hbox().apply { setPadding(8.dp, 0, 8.dp, 0); gravity = Gravity.CENTER_VERTICAL }
        backBtn.apply { setImageDrawable(Ic("back", Pal.text)); setPadding(10.dp, 10.dp, 10.dp, 10.dp); background = ripple(null, 20f); visibility = View.GONE; setOnClickListener { up() } }
        head.addView(backBtn, lp(42.dp, 42.dp).m(r = 2.dp))
        val tc = a.vbox().apply { setPadding(8.dp, 0, 0, 0) }; tc.addView(name); tc.addView(info, lp(MATCH, WRAP).m(t = 2.dp))
        head.addView(tc, lp(0, WRAP, 1f))
        head.addView(starBtn.apply { setPadding(10.dp, 10.dp, 10.dp, 10.dp); background = ripple(null, 20f); setOnClickListener { val f = list[idx].file; val on = Favs.toggle(f); paintStar(); animate().scaleX(1.3f).scaleY(1.3f).setDuration(110).withEndAction { animate().scaleX(1f).scaleY(1f).setDuration(140).start() }.start(); a.toast(if (on) L.t("Agregado a favoritos", "Added to favorites") else L.t("Quitado de favoritos", "Removed from favorites")) } }, lp(44.dp, 44.dp))
        head.addView(a.iconBtn("close") { d.dismiss() })
        card.addView(head, lp(MATCH, WRAP))
        stage.background = round(if (Pal.dark) 0xFF0C0D11.toInt() else 0xFFF1F3F7.toInt(), 18f); stage.clipToOutline = true; stage.outlineProvider = RoundOutline(18f.dp)
        card.addView(stage, lp(MATCH, h).m(12.dp, 10.dp, 12.dp, 10.dp))

        val nav = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(8.dp, 0, 8.dp, 0) }
        nav.addView(a.iconBtn("back") { go(-1) })
        nav.addView(count.apply { gravity = Gravity.CENTER }, lp(0, WRAP, 1f))
        nav.addView(a.iconBtn("chev") { go(1) })
        card.addView(nav, lp(MATCH, WRAP))

        val acts = a.hbox().apply { setPadding(12.dp, 6.dp, 12.dp, 0) }
        fun act(icon: String, t: String, main: Boolean = false, go: () -> Unit) = a.vbox().apply {
            gravity = Gravity.CENTER; setPadding(6.dp, 10.dp, 6.dp, 10.dp)
            background = ripple(round(if (main) Pal.accent else Pal.bg, 16f), 16f)
            addView(ImageView(a).apply { setImageDrawable(Ic(icon, if (main) Color.WHITE else Pal.text)) }, lp(20.dp, 20.dp))
            addView(a.label(t, 13.5f, if (main) Color.WHITE else Pal.text, true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = null }, lp(WRAP, WRAP).m(t = 4.dp))
            setOnClickListener { go() }; press()
        }
        acts.addView(act("eye", L.t("Abrir", "Open"), true) { val f = list[idx]; d.dismiss(); if (f.isDir) a.push(FilesScreen(a, Mode.Folder(f.file))) else {
                // fotos y audios: se abre grande y se puede deslizar a los demás de esta lista
                val k = kindOf(f.name, false)
                val same = if (k == Kind.IMAGE || k == Kind.AUDIO) list.filter { !it.isDir && kindOf(it.name, false) == k }.map { it.file } else emptyList()
                if (same.size > 1) ViewerActivity.open(a, f.file, list = same) else Open.smart(a, f.file)
            } }, lp(0, WRAP, 1f).m(r = 3.dp))
        acts.addView(act("share", L.t("Compartir", "Share")) { Open.share(a, listOf(list[idx].file)) }, lp(0, WRAP, 1f).m(l = 3.dp, r = 3.dp))
        acts.addView(act("check", L.t("Marcar", "Select")) { val f = list[idx]; d.dismiss(); if (nested) inFolder(f, false) else select(f) }, lp(0, WRAP, 1f).m(l = 3.dp, r = 3.dp))
        acts.addView(act("more", L.t("Más", "More")) { val f = list[idx]; d.dismiss(); if (nested || more == null) inFolder(f, true) else more.invoke(f) }, lp(0, WRAP, 1f).m(l = 3.dp))
        card.addView(acts, lp(MATCH, WRAP))

        // deslizar a los lados = siguiente / anterior; hacia abajo = cerrar
        val gd = GestureDetector(a, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = e2.x - (e1?.x ?: e2.x); val dy = e2.y - (e1?.y ?: e2.y)
                if (abs(dx) > abs(dy) && abs(dx) > 60.dp) { go(if (dx < 0) 1 else -1); return true }
                if (dy > 90.dp && abs(dy) > abs(dx)) { d.dismiss(); return true }
                return false
            }
        })
        stage.setOnTouchListener { _, e -> gd.onTouchEvent(e); true }

        val root = FrameLayout(a).apply { setOnClickListener { d.dismiss() } }
        root.addView(card, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(8.dp, 0, 8.dp, 8.dp) })
        card.setOnClickListener { }
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(0x66000000)); setLayout(MATCH, MATCH)
        }
        d.setOnDismissListener { stop() }
        // atrás del teléfono: si estás dentro de una carpeta, vuelve a la de antes
        d.setOnKeyListener { _, code, e -> if (code == android.view.KeyEvent.KEYCODE_BACK && e.action == android.view.KeyEvent.ACTION_UP && nested) { up(); true } else code == android.view.KeyEvent.KEYCODE_BACK && nested }
        show(0)
        d.show()
        card.translationY = 600f.dp
        card.animate().translationY(0f).setDuration(320).setInterpolator(android.view.animation.DecelerateInterpolator(2.2f)).start()
    }

    /** Entrar a algo de la carpeta que se está viendo */
    private fun enter(kids: List<FItem>, i: Int) {
        levels += kids to i
        show(2)
    }

    /** Volver a la carpeta de antes */
    private fun up() {
        if (!nested) return
        levels.removeAt(levels.size - 1)
        show(-2)
    }

    /** Abre la carpeta donde está, lo marca, y si se pidió, muestra todas las opciones */
    private fun inFolder(f: FItem, showMore: Boolean) {
        val parent = f.file.parentFile ?: return
        val fs = FilesScreen(a, Mode.Folder(parent))
        a.push(fs)
        fs.view.postDelayed({ fs.selectFile(f.file, showMore) }, 450)
    }

    private fun go(step: Int) {
        val n = idx + step
        if (n !in list.indices) { stage.animate().translationX(step * -24f.dp).setDuration(90).withEndAction { stage.animate().translationX(0f).setDuration(150).start() }.start(); return }
        idx = n
        show(step)
    }

    private fun stop() {
        try { player?.release() } catch (_: Exception) {}
        player = null
        try { video?.stopPlayback() } catch (_: Exception) {}
        video = null
    }

    private fun show(dir: Int) {
        stop()
        val it = list[idx]
        val my = ++token
        name.text = it.name
        backBtn.visibility = if (nested) View.VISIBLE else View.GONE
        paintStar()
        val n = if (it.isDir) (it.file.list()?.size ?: 0) else 0
        info.text = (if (it.isDir) fmtItems(n) + "  ·  …" else fmtSize(it.size)) + "  ·  " + fmtDate(it.modified)
        if (it.isDir) FolderSize.get(it.file) { sz -> if (my == token) info.text = fmtItems(n) + "  ·  " + fmtSize(sz) + "  ·  " + fmtDate(it.modified) }
        count.text = (if (nested) it.file.parentFile?.name?.let { p -> "$p  ·  " } ?: "" else "") + "${idx + 1} / ${list.size}"
        stage.removeAllViews()
        if (dir != 0) { val dx = if (dir == 2) 1 else if (dir == -2) -1 else dir; stage.translationX = dx * 40f.dp; stage.alpha = 0f; stage.animate().translationX(0f).alpha(1f).setDuration(200).start() }
        val spin = android.widget.ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
        stage.addView(spin, FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.CENTER))
        val f = it.file
        val k = it.kind
        fun put(v: View, lpv: FrameLayout.LayoutParams = FrameLayout.LayoutParams(MATCH, MATCH)) { if (my != token) return; stage.removeAllViews(); stage.addView(v, lpv); v.alpha = 0f; v.animate().alpha(1f).setDuration(180).start() }
        when {
            it.isDir -> Ops.io.execute {
                val kids = (f.listFiles() ?: emptyArray()).filter { (Prefs.hidden || !it.name.startsWith(".")) && FolderLock.visible(it) }
                    .sortedWith(compareBy<File> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }).map { c -> FItem(c) }
                Ops.main.post { put(folderView(kids)) }
            }
            k == Kind.IMAGE -> Ops.io.execute {
                val bm = Thumbs.decodeSampled(f, 1400, 1400)
                Ops.main.post {
                    if (bm == null) { put(iconView(it)); return@post }
                    val iv = ImageView(a).apply { setImageBitmap(bm); scaleType = ImageView.ScaleType.FIT_CENTER }
                    put(iv)
                }
            }
            k == Kind.VIDEO -> {
                val vv = VideoView(a)
                video = vv
                vv.setVideoPath(f.absolutePath)
                vv.setOnPreparedListener { mp -> mp.isLooping = true; mp.setVolume(0f, 0f); vv.start() }
                vv.setOnErrorListener { _, _, _ -> put(iconView(it)); true }
                val box = FrameLayout(a); box.addView(vv, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
                val mute = a.label(L.t("Sin sonido · toca para oír", "Muted · tap to hear"), 12.5f, Color.WHITE, true).apply { setPadding(12.dp, 6.dp, 12.dp, 6.dp); background = round(0x99000000.toInt(), 12f) }
                box.addView(mute, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 10.dp })
                var on = false
                mute.setOnClickListener { on = !on; try { vv.setOnPreparedListener(null) } catch (_: Exception) {}; mute.text = if (on) L.t("Con sonido", "Sound on") else L.t("Sin sonido · toca para oír", "Muted · tap to hear"); soundOn(vv, on) }
                put(box)
            }
            k == Kind.AUDIO -> put(audioView(f))
            k == Kind.PDF -> Ops.io.execute {
                val r = try { ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd -> PdfRenderer(pfd).use { pr -> pr.openPage(0).use { p -> val w = 1100; val bh = (w * p.height.toFloat() / p.width).toInt(); val b = Bitmap.createBitmap(w, bh, Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b } to pr.pageCount } } } catch (_: Exception) { null }
                Ops.main.post {
                    if (r == null) { put(iconView(it)); return@post }
                    val box = FrameLayout(a)
                    box.addView(ImageView(a).apply { setImageBitmap(r.first); scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(10.dp, 10.dp, 10.dp, 10.dp) }, FrameLayout.LayoutParams(MATCH, MATCH))
                    box.addView(a.label(L.t("Página 1 de ${r.second}", "Page 1 of ${r.second}"), 12.5f, Color.WHITE, true).apply { setPadding(12.dp, 6.dp, 12.dp, 6.dp); background = round(0x99000000.toInt(), 12f) }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = 10.dp })
                    put(box)
                }
            }
            k == Kind.TEXT || k == Kind.DOC || k == Kind.BOOK -> Ops.io.execute {
                val t = try { if (k == Kind.TEXT) f.inputStream().use { s -> String(s.readNBytes2(6000), Charsets.UTF_8) } else ContentIndex.text(f)?.take(6000) } catch (_: Exception) { null }
                Ops.main.post {
                    if (t.isNullOrBlank()) { put(iconView(it)); return@post }
                    val sv = ScrollView(a); sv.addView(a.label(t, 13f, Pal.text).apply { setPadding(14.dp, 12.dp, 14.dp, 12.dp); if (k == Kind.TEXT) typeface = android.graphics.Typeface.MONOSPACE; setLineSpacing(0f, 1.2f) })
                    put(sv)
                }
            }
            k == Kind.APK -> Ops.io.execute {
                val pm = a.packageManager
                val pi = try { pm.getPackageArchiveInfo(f.absolutePath, 0)?.also { p -> p.applicationInfo?.let { ai -> ai.sourceDir = f.absolutePath; ai.publicSourceDir = f.absolutePath } } } catch (_: Exception) { null }
                val icon = try { pi?.applicationInfo?.loadIcon(pm) } catch (_: Exception) { null }
                val label = try { pi?.applicationInfo?.loadLabel(pm)?.toString() } catch (_: Exception) { null }
                val installed = pi?.let { p -> try { pm.getPackageInfo(p.packageName, 0).versionName } catch (_: Exception) { null } }
                Ops.main.post {
                    val box = a.vbox().apply { gravity = Gravity.CENTER }
                    box.addView(ImageView(a).apply { if (icon != null) setImageDrawable(icon) else setImageDrawable(Ic("apk", Kind.APK.color)) }, lp(88.dp, 88.dp))
                    box.addView(a.label(label ?: f.name, 18f, Pal.text, true).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).m(t = 14.dp))
                    box.addView(a.label(listOfNotNull(pi?.versionName?.let { v -> L.t("Versión ", "Version ") + v }, pi?.packageName).joinToString("\n"), 13f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).m(t = 6.dp))
                    box.addView(a.label(if (installed != null) L.t("Instalada en tu teléfono: $installed", "Installed on your phone: $installed") else L.t("No está instalada", "Not installed"), 13f, if (installed != null) Pal.accent else Pal.sub, true).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).m(t = 10.dp))
                    put(box, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
                }
            }
            k == Kind.ZIP && extOf(f.name) in setOf("zip", "apks", "xapk", "jar", "cbz") -> Ops.io.execute {
                val names = try { ZipFile(f).use { z -> z.entries().asSequence().filter { e -> !e.isDirectory }.map { e -> e.name to e.size }.toList() } } catch (_: Exception) { null }
                Ops.main.post {
                    if (names == null) { put(iconView(it)); return@post }
                    put(listView(names.take(60).map { (n, s) -> kindOf(n, false).icon to (n + "   " + fmtSize(s)) }, if (names.size > 60) L.t("y ${names.size - 60} más", "and ${names.size - 60} more") else null, head = L.t("${names.size} archivos adentro", "${names.size} files inside")))
                }
            }
            else -> put(iconView(it))
        }
    }

    /** Lo que hay dentro de una carpeta: se puede tocar cada cosa para verla aquí mismo */
    private fun folderView(kids: List<FItem>): View {
        if (kids.isEmpty()) return a.label(L.t("Carpeta vacía", "Empty folder"), 15f, Pal.sub).apply { gravity = Gravity.CENTER }
        val rv = androidx.recyclerview.widget.RecyclerView(a)
        rv.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(a)
        rv.setPadding(0, 6.dp, 0, 6.dp); rv.clipToPadding = false
        class KidVH(v: View, val box: FrameLayout, val ic: ImageView, val th: ImageView, val n: TextView, val s: TextView) : androidx.recyclerview.widget.RecyclerView.ViewHolder(v)
        rv.adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<KidVH>() {
            override fun getItemCount() = kids.size
            override fun onCreateViewHolder(p: ViewGroup, t: Int): KidVH {
                val r = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(12.dp, 7.dp, 12.dp, 7.dp); background = ripple(null, 12f); layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(MATCH, WRAP) }
                val box = FrameLayout(a)
                val ic = ImageView(a); box.addView(ic, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
                val th = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }; box.addView(th, FrameLayout.LayoutParams(MATCH, MATCH))
                r.addView(box, lp(36.dp, 36.dp).m(r = 12.dp))
                val n = a.label("", 14.5f, Pal.text, lines = 1); val s = a.label("", 11.5f, Pal.sub, lines = 1)
                val c = a.vbox(); c.addView(n); c.addView(s)
                r.addView(c, lp(0, WRAP, 1f))
                r.addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(16.dp, 16.dp))
                return KidVH(r, box, ic, th, n, s)
            }
            override fun onBindViewHolder(h: KidVH, i: Int) {
                val it = kids[i]; val v = h.itemView; val k = it.kind
                val box = h.box; box.background = round(k.color and 0x00FFFFFF or 0x24000000, 10f); box.clipToOutline = true; box.outlineProvider = RoundOutline(10f.dp)
                h.ic.setImageDrawable(Ic(if (it.isDir) "folderfill" else k.icon, k.color))
                val th = h.th; th.setImageDrawable(null)
                if (Thumbs.has(k)) Thumbs.load(th, it.file, k, 96) {}
                h.n.text = it.name
                val s = h.s
                if (it.isDir) {
                    val n = it.file.list()?.size ?: 0
                    s.text = fmtItems(n) + "  ·  " + (FolderSize.cached(it.file)?.let { z -> fmtSize(z) } ?: "…")
                    if (FolderSize.cached(it.file) == null) FolderSize.get(it.file) { z -> if (h.bindingAdapterPosition == i) s.text = fmtItems(n) + "  ·  " + fmtSize(z) }
                } else s.text = fmtSize(it.size) + "  ·  " + fmtDate(it.modified)
                v.setOnClickListener { _ -> enter(kids, h.bindingAdapterPosition.coerceAtLeast(0)) }
                v.setOnLongClickListener { _ -> d.dismiss(); inFolder(it, true); true }
            }
        }
        return rv
    }

    private fun soundOn(vv: VideoView, on: Boolean) {
        // VideoView no deja cambiar el volumen después; se usa el reproductor por dentro
        try {
            val f = VideoView::class.java.getDeclaredField("mMediaPlayer"); f.isAccessible = true
            (f.get(vv) as? MediaPlayer)?.setVolume(if (on) 1f else 0f, if (on) 1f else 0f)
        } catch (_: Exception) {}
    }

    private fun iconView(it: FItem): View = a.vbox().apply {
        gravity = Gravity.CENTER
        val k = it.kind
        val ic = FrameLayout(a).apply { background = round(k.color and 0x00FFFFFF or 0x24000000, 28f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic(k.icon, k.color)) }, FrameLayout.LayoutParams(48.dp, 48.dp, Gravity.CENTER))
        addView(ic, lp(96.dp, 96.dp))
        addView(a.label(extOf(it.name).uppercase().ifEmpty { L.t("Archivo", "File") }, 15f, Pal.sub, true), lp(WRAP, WRAP).m(t = 12.dp))
    }

    private fun listView(rows: List<Pair<String, String>>, more: String?, head: String? = null, empty: String? = null): View {
        if (rows.isEmpty() && empty != null) return a.label(empty, 15f, Pal.sub).apply { gravity = Gravity.CENTER }
        val col = a.vbox().apply { setPadding(14.dp, 10.dp, 14.dp, 10.dp) }
        head?.let { col.addView(a.label(it, 13f, Pal.sub, true), lp(MATCH, WRAP).m(b = 6.dp)) }
        for ((icon, t) in rows) {
            val r = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, 6.dp, 0, 6.dp) }
            val k = Kind.values().firstOrNull { it.icon == icon }
            r.addView(ImageView(a).apply { setImageDrawable(Ic(icon, if (icon == "folderfill") Kind.FOLDER.color else k?.color ?: Pal.sub)) }, lp(20.dp, 20.dp).m(r = 10.dp))
            r.addView(a.label(t, 14f, Pal.text, lines = 1), lp(0, WRAP, 1f))
            col.addView(r, lp(MATCH, WRAP))
        }
        more?.let { col.addView(a.label(it, 13f, Pal.sub), lp(MATCH, WRAP).m(t = 6.dp)) }
        return ScrollView(a).apply { addView(col) }
    }

    private fun audioView(f: File): View {
        val col = a.vbox().apply { gravity = Gravity.CENTER; setPadding(24.dp, 0, 24.dp, 0) }
        val art = ImageView(a).apply { setImageDrawable(Ic("audio", Kind.AUDIO.color)); background = round(Kind.AUDIO.color and 0x00FFFFFF or 0x24000000, 28f); setPadding(28.dp, 28.dp, 28.dp, 28.dp) }
        col.addView(art, lp(120.dp, 120.dp))
        Ops.io.execute {
            val pic = try { android.media.MediaMetadataRetriever().use { r -> r.setDataSource(f.absolutePath); r.embeddedPicture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } } } catch (_: Exception) { null }
            if (pic != null) Ops.main.post { art.setImageBitmap(pic); art.setPadding(0, 0, 0, 0); art.scaleType = ImageView.ScaleType.CENTER_CROP; art.clipToOutline = true; art.outlineProvider = RoundOutline(28f.dp) }
        }
        val seek = SeekBar(a).apply { progressTintList = android.content.res.ColorStateList.valueOf(Pal.accent); thumbTintList = progressTintList }
        val time = a.label("0:00", 12.5f, Pal.sub)
        val play = ImageView(a).apply { setImageDrawable(Ic("play", Color.WHITE)); setPadding(16.dp, 16.dp, 16.dp, 16.dp); background = ripple(round(Pal.accent, 30f), 30f) }
        col.addView(seek, lp(MATCH, WRAP).m(t = 20.dp)); col.addView(time, lp(WRAP, WRAP).m(t = 2.dp))
        col.addView(play, lp(60.dp, 60.dp).m(t = 10.dp))
        val mp = try { MediaPlayer().apply { setDataSource(f.absolutePath); prepare() } } catch (_: Exception) { null }
        player = mp
        if (mp == null) { play.alpha = 0.4f; return col }
        seek.max = mp.duration.coerceAtLeast(1)
        val tick = object : Runnable { override fun run() { val p = player ?: return; try { seek.progress = p.currentPosition; time.text = mmss(p.currentPosition.toLong()) + " / " + mmss(p.duration.toLong()) } catch (_: Exception) { return }; col.postDelayed(this, 400) } }
        play.setOnClickListener { if (mp.isPlaying) mp.pause() else { mp.start(); col.post(tick) }; play.setImageDrawable(Ic(if (mp.isPlaying) "pause" else "play", Color.WHITE)) }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { if (u) mp.seekTo(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        mp.start(); col.post(tick); play.setImageDrawable(Ic("pause", Color.WHITE))
        return col
    }
}
