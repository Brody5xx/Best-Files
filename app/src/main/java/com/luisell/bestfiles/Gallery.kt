package com.luisell.bestfiles

import android.graphics.Color
import android.provider.MediaStore
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.AnimationSet
import android.view.animation.DecelerateInterpolator
import android.view.animation.LayoutAnimationController
import android.view.animation.ScaleAnimation
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Galería: fotos y videos por fecha y por álbum (carpeta) */
class GalleryScreen(a: MainActivity, private val album: File? = null) : Screen(a) {
    override val view = FrameLayout(a)
    private sealed class Row { class Head(val text: String) : Row(); class Pic(val it: FItem) : Row(); class Album(val dir: File, val cover: FItem, val count: Int) : Row() }
    private val rows = ArrayList<Row>()
    private var photos: List<FItem> = emptyList()
    private var showAlbums = false
    private var cols = Prefs.sp.getInt("galCols", 4)
    private val rv = RecyclerView(a)
    private val sub = a.label("", 12.5f, Pal.sub, lines = 1)
    private val spin = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
    private val chips = a.hbox().apply { setPadding(14.dp, 0, 14.dp, 8.dp) }

    private val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(p: Int) = when (rows[p]) { is Row.Head -> 0; is Row.Pic -> 1; is Row.Album -> 2 }
        override fun onCreateViewHolder(p: ViewGroup, t: Int): RecyclerView.ViewHolder {
            val v: View = when (t) {
                0 -> a.label("", 15f, Pal.text, true).apply { setPadding(8.dp, 18.dp, 8.dp, 8.dp) }
                1 -> SquareFrame(a).apply {
                    setPadding(1.dp, 1.dp, 1.dp, 1.dp)
                    addView(ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(Pal.card2) }, FrameLayout.LayoutParams(MATCH, MATCH))
                    addView(ImageView(a).apply { setImageDrawable(Ic("play", Color.WHITE)); setPadding(4.dp, 4.dp, 3.dp, 4.dp); background = round(0x88000000.toInt(), 12f) }, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.END or Gravity.TOP).apply { setMargins(0, 6.dp, 6.dp, 0) })
                    foreground = ripple(null, 2f)
                }
                else -> a.vbox().apply {
                    setPadding(6.dp, 6.dp, 6.dp, 10.dp)
                    val sq = SquareFrame(a)
                    sq.addView(ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = RoundOutline(18f.dp); setBackgroundColor(Pal.card2) }, FrameLayout.LayoutParams(MATCH, MATCH))
                    addView(sq, lp(MATCH, WRAP))
                    addView(a.label("", 14.5f, Pal.text, true, 1), lp(MATCH, WRAP).m(t = 8.dp, l = 4.dp))
                    addView(a.label("", 12f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 2.dp, l = 4.dp))
                    background = ripple(null, 18f)
                }
            }
            v.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, p: Int) {
            when (val r = rows[p]) {
                is Row.Head -> (h.itemView as TextView).text = r.text
                is Row.Pic -> {
                    val f = h.itemView as FrameLayout
                    val iv = f.getChildAt(0) as ImageView
                    iv.setImageDrawable(null)
                    f.getChildAt(1).visibility = if (r.it.kind == Kind.VIDEO) View.VISIBLE else View.GONE
                    Thumbs.load(iv, r.it.file, r.it.kind, if (cols <= 3) 360 else 240) { fresh -> if (fresh) { iv.alpha = 0f; iv.animate().alpha(1f).setDuration(160).start() } }
                    f.setOnClickListener { ViewerActivity.open(a, r.it.file) }
                    f.setOnLongClickListener { menu(r.it); true }
                }
                is Row.Album -> {
                    val c = h.itemView as ViewGroup
                    val iv = (c.getChildAt(0) as FrameLayout).getChildAt(0) as ImageView
                    iv.setImageDrawable(null)
                    Thumbs.load(iv, r.cover.file, r.cover.kind, 360) {}
                    (c.getChildAt(1) as TextView).text = r.dir.name
                    (c.getChildAt(2) as TextView).text = fmtItems(r.count)
                    c.setOnClickListener { a.push(GalleryScreen(a, r.dir)) }
                }
            }
        }
    }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox(); tc.addView(a.label(album?.name ?: L.t("Galería", "Gallery"), 20f, Pal.text, true, 1), lp(MATCH, WRAP)); tc.addView(sub, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("sort") { SortPick.show(a, "gal", listOf(SortPick.DATE, SortPick.NAME, SortPick.SIZE, SortPick.TYPE), 0, true) { build(); rv.scrollToPosition(0) } })
        bar.addView(a.iconBtn("pin") { a.push(PhotoMapScreen(a)) })
        bar.addView(a.iconBtn("search") { a.push(PhotoSearchScreen(a)) })
        if (album != null) bar.addView(a.iconBtn("folder") { a.push(FilesScreen(a, Mode.Folder(album))) })
        outer.addView(bar, lp(MATCH, WRAP))
        if (album == null) {
            fun chip(t: String, albums: Boolean) = a.label(t, 14f, Pal.text, true).apply {
                setPadding(18.dp, 9.dp, 18.dp, 9.dp)
                setOnClickListener { if (showAlbums != albums) { showAlbums = albums; paintChips(); build(); rv.scheduleLayoutAnimation() } }
            }
            chips.addView(chip(L.t("Fotos", "Photos"), false), lp(WRAP, WRAP).m(r = 8.dp))
            chips.addView(chip(L.t("Álbumes", "Albums"), true), lp(WRAP, WRAP))
            outer.addView(chips, lp(MATCH, WRAP))
        }
        run {
            // buscar por nombre de foto o de álbum (la lupa de arriba busca por lo que hay dentro de la foto)
            val sb = a.hbox().apply { background = round(Pal.card, 18f); setPadding(14.dp, 0, 6.dp, 0); gravity = Gravity.CENTER_VERTICAL }
            sb.addView(ImageView(a).apply { setImageDrawable(Ic("search", Pal.sub)) }, lp(18.dp, 18.dp))
            val et = a.inputField("", L.t("Buscar por nombre o álbum", "Search by name or album")).apply { background = null; setPadding(10.dp, 11.dp, 6.dp, 11.dp); textSize = 15f; typeface = android.graphics.Typeface.DEFAULT }
            et.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { query = s?.toString() ?: ""; build() }
            })
            sb.addView(et, lp(0, WRAP, 1f))
            outer.addView(sb, lp(MATCH, WRAP).m(l = 14.dp, r = 14.dp, b = 8.dp))
            paintChips()
        }
        val box = FrameLayout(a)
        box.addView(rv, FrameLayout.LayoutParams(MATCH, MATCH))
        box.addView(spin, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        outer.addView(box, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        rv.adapter = adapter
        rv.clipToPadding = false; rv.setPadding(6.dp, 0, 6.dp, 40.dp)
        val set = AnimationSet(true).apply { addAnimation(AlphaAnimation(0f, 1f)); addAnimation(ScaleAnimation(0.85f, 1f, 0.85f, 1f, 1, 0.5f, 1, 0.5f)); duration = 260; interpolator = DecelerateInterpolator(2f) }
        rv.layoutAnimation = LayoutAnimationController(set, 0.03f)
        // pellizcar para cambiar el tamaño de las fotos
        val sg = ScaleGestureDetector(a, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            var acc = 1f
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean { acc = 1f; return true }
            override fun onScale(d: ScaleGestureDetector): Boolean {
                acc *= d.scaleFactor
                val n = if (acc > 1.3f) cols - 1 else if (acc < 0.75f) cols + 1 else cols
                if (n != cols && n in 2..6 && !showAlbums) { cols = n; acc = 1f; Prefs.sp.edit().putInt("galCols", n).apply(); layout(); rv.scheduleLayoutAnimation() }
                return true
            }
        })
        rv.setOnTouchListener { _, e -> sg.onTouchEvent(e); false }
        load()
    }

    private fun paintChips() {
        for (i in 0 until chips.childCount) {
            val on = (i == 1) == showAlbums
            (chips.getChildAt(i) as TextView).apply { setTextColor(if (on) Color.WHITE else Pal.text); background = ripple(round(if (on) Pal.accent else Pal.card, 16f), 16f) }
        }
    }

    private fun layout() {
        val span = if (showAlbums) 2 else cols
        rv.layoutManager = GridLayoutManager(a, span).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(p: Int) = if (rows.getOrNull(p) is Row.Head) span else 1 }
        }
    }

    private fun load() {
        Ops.io.execute {
            val out = ArrayList<FItem>()
            val uri = MediaStore.Files.getContentUri("external")
            val t = MediaStore.Files.FileColumns.MEDIA_TYPE
            val data = MediaStore.Files.FileColumns.DATA
            var sel = "($t=1 OR $t=3) AND $data NOT LIKE '%/.%'"
            val args = album?.let { sel += " AND $data LIKE ?"; arrayOf(it.absolutePath + "/%") }
            try {
                a.contentResolver.query(uri, arrayOf(data, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED, "datetaken"), sel, args, "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")?.use { c ->
                    while (c.moveToNext()) {
                        val p = c.getString(0) ?: continue
                        val f = File(p)
                        if (album != null && f.parentFile?.absolutePath != album.absolutePath) continue
                        if (!FolderLock.visible(f)) continue
                        val taken = c.getLong(3).takeIf { it > 0 } ?: (c.getLong(2) * 1000)
                        out.add(FItem(f, f.name, false, c.getLong(1), taken))
                    }
                }
            } catch (_: Exception) {}
            out.sortByDescending { it.modified }
            Ops.main.post { photos = out; spin.visibility = View.GONE; sub.text = fmtItems(out.size); build(); rv.scheduleLayoutAnimation() }
        }
    }

    private fun dayLabel(ms: Long): String {
        val c = Calendar.getInstance(); val today = c.get(Calendar.DAY_OF_YEAR) to c.get(Calendar.YEAR)
        c.timeInMillis = ms
        val d = c.get(Calendar.DAY_OF_YEAR) to c.get(Calendar.YEAR)
        c.timeInMillis = System.currentTimeMillis() - 86_400_000L
        val yest = c.get(Calendar.DAY_OF_YEAR) to c.get(Calendar.YEAR)
        return when (d) {
            today -> L.t("Hoy", "Today"); yest -> L.t("Ayer", "Yesterday")
            else -> SimpleDateFormat(if (d.second == today.second) "EEEE d 'de' MMMM" else "d 'de' MMMM yyyy", if (L.es) Locale("es") else Locale.ENGLISH)
                .let { if (!L.es) SimpleDateFormat(if (d.second == today.second) "EEEE, MMMM d" else "MMMM d, yyyy", Locale.ENGLISH) else it }
                .format(Date(ms)).replaceFirstChar { it.uppercase() }
        }
    }

    private var query = ""
    private fun nrm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
    private fun build() {
        rows.clear()
        val w = nrm(query).split(' ').filter { it.isNotBlank() }
        val found = if (w.isEmpty()) photos else photos.filter { p -> val t = nrm(p.name + " " + (p.file.parentFile?.name ?: "")); w.all { t.contains(it) } }
        val by = SortPick.by("gal", 0); val desc = SortPick.desc("gal", true)
        if (showAlbums) {
            val groups = found.groupBy { it.file.parentFile }.entries.filter { it.key != null }.map { Triple(it.key!!, it.value.maxByOrNull { p -> p.modified }!!, it.value) }
            val c: Comparator<Triple<File, FItem, List<FItem>>> = when (by) { 1, 3 -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.first.name }; 2 -> compareBy { t -> t.third.sumOf { it.size } }; else -> compareBy { it.second.modified } }
            groups.sortedWith(if (desc) c.reversed() else c).forEach { (d, cover, l) -> rows.add(Row.Album(d, cover, l.size)) }
        } else {
            val sorted = SortPick.sort("gal", found, listOf(compareBy { it.modified }, compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }, compareBy { it.size }, compareBy<FItem> { it.name.substringAfterLast('.', "").lowercase() }.thenBy { it.modified }), 0, true)
            if (by == 0) {
                var last = ""
                for (p in sorted) { val h = dayLabel(p.modified); if (h != last) { rows.add(Row.Head(h)); last = h }; rows.add(Row.Pic(p)) }
            } else sorted.forEach { rows.add(Row.Pic(it)) }
        }
        layout()
        adapter.notifyDataSetChanged()
    }

    private fun menu(it: FItem) {
        Dlg(a).title(it.name).message(fmtSize(it.size) + "  ·  " + fmtDate(it.modified))
            .option("share", L.t("Compartir", "Share")) { Open.share(a, listOf(it.file)) }
            .option("tv", L.t("Ver en la TV", "Show on TV")) { Cast.show(a, it.file) }
            .option("lock", L.t("Mover a la bóveda", "Move to vault")) { Vault.moveIn(a, listOf(it.file)) { load() } }
            .option("folder", L.t("Ir a la carpeta", "Go to folder")) { it.file.parentFile?.let { d -> a.push(FilesScreen(a, Mode.Folder(d))) } }
            .option("trash", L.t("Borrar", "Delete"), Pal.danger) {
                var old: List<File> = emptyList()
                Ops.run(a, L.t("Borrando", "Deleting"), { job -> old = listOf(it.file); History.addTrash(Trash.put(listOf(it.file), job), L.t("Galería", "Gallery")) }) { Ops.scan(a, old); load(); Snack.show(view, L.t("Movido a la papelera", "Moved to trash")) }
            }.show()
    }

    override fun resume() { load() }
}
