package com.luisell.bestfiles

import android.graphics.Color
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import java.io.File

/** Videos grandes primero: cuánto pesan, cuánto pesarían en 720p, y reducirlos todos juntos */
class BigVideosScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private class V(val file: File, val size: Long, val dur: Long, val w: Int, val h: Int) {
        // 720p a 2.5 Mbps + audio 128 kbps
        val after: Long get() = if (dur <= 0) size / 4 else minOf(size, dur / 1000 * (2_500_000L + 128_000L) / 8)
        val saves: Long get() = size - after
        var check: CheckBox? = null
    }
    private val list = a.vbox()
    private val big = a.label("", 30f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
    private val small = a.label(L.t("Buscando videos...", "Looking for videos..."), 13.5f, 0xD9FFFFFF.toInt()).apply { gravity = Gravity.CENTER }
    private val go = a.label("", 16f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
    private var items: List<V> = emptyList()

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Videos grandes", "Big videos"), 20f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("sort") { SortPick.show(a, "bigvid", listOf(SortPick.Opt("shrink", "Lo que se ahorra", "Space saved", true), SortPick.SIZE, SortPick.Opt("clock", "Duración", "Length", true), SortPick.DATE, SortPick.NAME), 0, true) { items = sortV(items); paint() } })
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 110.dp) }
        val head = a.vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL; setPadding(16.dp, 18.dp, 16.dp, 18.dp); elevation = 6f.dp
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFE5484D.toInt(), 0xFFF97316.toInt())).apply { cornerRadius = 24f.dp }
        }
        head.addView(a.label(L.t("Puedes ahorrar", "You can save"), 13f, 0xD9FFFFFF.toInt(), true).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
        head.addView(big, lp(MATCH, WRAP).m(t = 2.dp)); head.addView(small, lp(MATCH, WRAP).m(t = 4.dp))
        col.addView(head, lp(MATCH, WRAP).m(t = 4.dp, b = 14.dp))
        col.addView(list, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        go.apply { setPadding(20.dp, 16.dp, 20.dp, 16.dp); background = ripple(round(Pal.accent, 18f), 18f); elevation = 8f.dp; visibility = View.GONE; setOnClickListener { reduce() }; press(0.96f) }
        view.addView(go, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(16.dp, 0, 16.dp, 20.dp) })
        head.popIn(0, 16f)
        load()
    }

    private fun load() {
        Ops.io.execute {
            val out = ArrayList<V>()
            val proj = arrayOf(MediaStore.Video.Media.DATA, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT)
            try {
                a.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, null, null, MediaStore.Video.Media.SIZE + " DESC")?.use { c ->
                    while (c.moveToNext()) {
                        val p = c.getString(0) ?: continue
                        if (p.startsWith(Trash.dir.absolutePath) || p.startsWith(Vault.path)) continue
                        val f = File(p); if (!f.exists()) continue
                        if (f.name.contains("(720p)")) continue
                        val v = V(f, c.getLong(1), c.getLong(2), c.getInt(3), c.getInt(4))
                        if (v.saves > 15L * 1024 * 1024) out.add(v)
                    }
                }
            } catch (_: Exception) {}
            items = sortV(out)
            Ops.main.post { paint() }
        }
    }

    private fun sortV(l: List<V>) = SortPick.sort("bigvid", l, listOf(compareBy { it.saves }, compareBy { it.size }, compareBy { it.dur }, compareBy { it.file.lastModified() }, compareBy(String.CASE_INSENSITIVE_ORDER) { it.file.name }), 0, true)

    private fun paint() {
        list.removeAllViews()
        if (items.isEmpty()) {
            big.text = "0 MB"; small.text = L.t("Tus videos ya pesan poco. Nada que reducir.", "Your videos are already small. Nothing to reduce.")
            return
        }
        for ((i, v) in items.withIndex()) {
            val r = a.hbox().apply { background = ripple(round(Pal.card, 18f), 18f); setPadding(10.dp, 10.dp, 8.dp, 10.dp); gravity = Gravity.CENTER_VERTICAL }
            val th = FrameLayout(a).apply { background = round(0xFF111318.toInt(), 12f); clipToOutline = true; outlineProvider = RoundOutline(12f.dp) }
            val iv = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            th.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            th.addView(ImageView(a).apply { setImageDrawable(Ic("play", Color.WHITE, 2.4f)) }, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
            Thumbs.load(iv, v.file, Kind.VIDEO, 200) {}
            th.setOnClickListener { ViewerActivity.open(a, v.file) }
            r.addView(th, lp(74.dp, 56.dp).m(r = 12.dp))
            val c = a.vbox()
            c.addView(a.label(v.file.name, 14f, Pal.text, true, 1), lp(MATCH, WRAP))
            c.addView(a.label(fmtSize(v.size) + "  →  ~" + fmtSize(v.after), 13.5f, 0xFF22B07D.toInt(), true, 1), lp(MATCH, WRAP).m(t = 2.dp))
            val res = minOf(v.w, v.h).let { if (it >= 2160) "4K" else if (it >= 1080) "1080p" else if (it > 0) "${it}p" else "" }
            val d = v.dur / 1000
            c.addView(a.label(listOf(res, if (d > 0) String.format("%d:%02d", d / 60, d % 60) else "").filter { it.isNotEmpty() }.joinToString("  ·  "), 12f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 1.dp))
            r.addView(c, lp(0, WRAP, 1f))
            val cb = CheckBox(a).apply { isChecked = v.saves > 100L * 1024 * 1024 || i < 5; buttonTintList = android.content.res.ColorStateList.valueOf(Pal.accent); setOnCheckedChangeListener { _, _ -> sum() } }
            v.check = cb
            r.addView(cb)
            r.setOnClickListener { cb.isChecked = !cb.isChecked }
            list.addView(r, lp(MATCH, WRAP).m(b = 8.dp))
            r.popIn(30L * minOf(i, 12), 16f)
        }
        sum()
    }

    private fun sum() {
        val sel = items.filter { it.check?.isChecked == true }
        val total = items.sumOf { it.saves }
        big.text = "~" + fmtSize(sel.sumOf { it.saves })
        small.text = L.t("con los ${sel.size} videos marcados (de ${items.size} que se pueden reducir, ~${fmtSize(total)} en total)", "with the ${sel.size} checked videos (of ${items.size} that can be reduced, ~${fmtSize(total)} total)")
        go.text = if (sel.isEmpty()) L.t("Marca los videos que quieras reducir", "Check the videos to reduce") else L.t("Reducir ${sel.size} videos", "Reduce ${sel.size} videos")
        go.isEnabled = sel.isNotEmpty(); go.alpha = if (sel.isEmpty()) 0.6f else 1f
        if (go.visibility != View.VISIBLE) { go.visibility = View.VISIBLE; go.popIn(0, 40f) }
    }

    private fun reduce() {
        val sel = items.filter { it.check?.isChecked == true }.map { it.file }
        if (sel.isEmpty()) return
        MediaTools.compress(a, sel, view, replaceDefault = true, note = L.t("Deja la app abierta mientras trabaja. Los videos quedan en 720p: se ven bien en el teléfono y en la TV pequeña.", "Keep the app open while it works. Videos become 720p: they look good on the phone and small TVs.")) { load() }
    }
}
