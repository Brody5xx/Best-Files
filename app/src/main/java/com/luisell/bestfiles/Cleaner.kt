package com.luisell.bestfiles

import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/** Anillo que gira mientras busca */
class Ring(c: Context) : View(c) {
    var sweep = 300f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    override fun onDraw(cv: Canvas) {
        val sw = width * 0.07f; p.strokeWidth = sw
        val r = RectF(sw, sw, width - sw, height - sw)
        p.color = Pal.card2; cv.drawArc(r, 0f, 360f, false, p)
        p.color = Pal.accent; cv.drawArc(r, -90f, sweep, false, p)
    }
}

/** Limpiador inteligente: junta todo lo que se puede borrar con un toque */
class CleanerScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)

    private class Group(val id: String, val icon: String, val color: Int, val title: String, val desc: String, val forever: Boolean) {
        var items: List<File> = emptyList()
        val size get() = items.sumOf { Ops.sizeOf(it) }
        var cached = 0L
        var check: CheckBox? = null
    }

    private val groups = listOf(
        Group("junk", "broom", 0xFFF97316.toInt(), L.t("Archivos basura", "Junk files"), L.t("Temporales, registros y miniaturas viejas", "Temp files, logs and old thumbnails"), true),
        Group("apks", "apk", 0xFF16A34A.toInt(), L.t("APKs ya instalados", "Installed APKs"), L.t("Instaladores de apps que ya tienes", "Installers of apps you already have"), false),
        Group("dupes", "copies", 0xFFEC4899.toInt(), L.t("Copias repetidas", "Duplicate copies"), L.t("Se deja el original", "The original is kept"), false),
        Group("old", "download", 0xFF0EA5E9.toInt(), L.t("Descargas viejas", "Old downloads"), L.t("En Descargas, de hace más de 3 meses", "In Downloads, older than 3 months"), false),
        Group("empty", "folder", 0xFF64748B.toInt(), L.t("Carpetas vacías", "Empty folders"), L.t("No tienen nada adentro", "Nothing inside"), true),
        Group("cache", "trash", 0xFF8B5CF6.toInt(), L.t("Caché de Best Files", "Best Files cache"), L.t("Archivos temporales de esta app", "This app's temporary files"), true),
        Group("trash", "trash", 0xFFE5484D.toInt(), L.t("Vaciar la papelera", "Empty the trash"), L.t("Lo que ya borraste antes", "What you already deleted"), true),
        Group("similar", "gallery", 0xFF22B07D.toInt(), L.t("Fotos parecidas", "Similar photos"), L.t("Se deja la mejor de cada grupo. Revísalas primero", "The best of each group is kept. Check them first"), false),
    )
    private var videoSave = 0L

    private val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 40.dp); gravity = Gravity.CENTER_HORIZONTAL }
    private val ring = Ring(a)
    private val big = a.label("", 30f, Pal.text, true).apply { gravity = Gravity.CENTER }
    private val small = a.label(L.t("Revisando tu teléfono...", "Checking your phone..."), 13.5f, Pal.sub).apply { gravity = Gravity.CENTER }
    private val list = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
    private val go = a.label("", 16f, Color.WHITE, true)
    @Volatile private var alive = true
    private var spin: ValueAnimator? = null

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Limpiador", "Cleaner"), 20f, Pal.text, true), lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("help") { a.push(GuideScreen(a, "cleaner")) })
        outer.addView(bar, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        val rb = FrameLayout(a)
        rb.addView(ring, FrameLayout.LayoutParams(MATCH, MATCH))
        val mid = a.vbox().apply { gravity = Gravity.CENTER }
        mid.addView(big, lp(WRAP, WRAP)); mid.addView(small, lp(170.dp, WRAP).m(t = 4.dp))
        rb.addView(mid, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        col.addView(rb, lp(220.dp, 220.dp).m(t = 10.dp, b = 20.dp))
        col.addView(list, lp(MATCH, WRAP))
        go.apply { gravity = Gravity.CENTER; setPadding(20.dp, 16.dp, 20.dp, 16.dp); background = ripple(round(Pal.accent, 20f), 20f); visibility = View.GONE; setOnClickListener { clean() }; press() }
        col.addView(go, lp(MATCH, WRAP).m(t = 18.dp))
        scan()
    }

    private fun startSpin() {
        spin = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 1100; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { ring.rotation = it.animatedValue as Float; ring.sweep = 90f; ring.invalidate() }
            start()
        }
    }

    private fun scan() {
        list.removeAllViews(); go.visibility = View.GONE
        big.text = ""; small.text = L.t("Revisando tu teléfono...", "Checking your phone...")
        startSpin()
        Thread {
            val ctx = a
            for (g in groups) {
                if (!alive) return@Thread
                Ops.main.post { small.text = g.title + "..." }
                g.items = try { find(ctx, g.id) } catch (_: Exception) { emptyList() }
                g.cached = g.size
            }
            videoSave = try { bigVideoSaving(ctx) } catch (_: Exception) { 0L }
            Ops.main.post { if (alive) showResults() }
        }.start()
    }

    private fun find(c: Context, id: String): List<File> = when (id) {
        "junk" -> {
            val out = ArrayList<File>()
            for (d in listOf("DCIM/.thumbnails", "Pictures/.thumbnails", "Movies/.thumbnails", "Music/.thumbnails")) {
                File(Storage.root, d).listFiles()?.forEach { out.add(it) }
            }
            val stack = ArrayDeque<File>(); stack.add(Storage.root)
            while (stack.isNotEmpty() && alive) {
                val dir = stack.removeLast()
                val p = dir.absolutePath
                if (p.endsWith("/Android/data") || p.endsWith("/Android/obb") || p == Trash.dir.absolutePath || p == Vault.path) continue
                for (f in dir.listFiles() ?: continue) {
                    if (f.isDirectory) stack.add(f)
                    else { val n = f.name.lowercase(); if (n.endsWith(".tmp") || n.endsWith(".temp") || n.endsWith(".log") || n == "thumbs.db" || n == ".ds_store" || n.endsWith(".crdownload") || n.endsWith(".part")) out.add(f) }
                }
            }
            out
        }
        "apks" -> Cats.query(c, Cat.APKS).map { it.file }.filter { f ->
            try {
                val info = c.packageManager.getPackageArchiveInfo(f.absolutePath, 0) ?: return@filter false
                val inst = c.packageManager.getPackageInfo(info.packageName, 0)
                val vNew = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
                val vOld = if (Build.VERSION.SDK_INT >= 28) inst.longVersionCode else @Suppress("DEPRECATION") inst.versionCode.toLong()
                vOld >= vNew
            } catch (_: PackageManager.NameNotFoundException) { false } catch (_: Exception) { false }
        }
        "dupes" -> {
            val all = Finder.load(c, Find.DUPES) { !alive }
            val seen = HashSet<Any?>()
            all.filter { !seen.add(it.extra) }.map { it.file }
        }
        "old" -> {
            val limit = System.currentTimeMillis() - 90L * 86_400_000
            (File(Storage.root, "Download").listFiles() ?: emptyArray()).filter { it.isFile && it.lastModified() < limit }
        }
        "empty" -> Finder.load(c, Find.EMPTY) { !alive }.map { it.file }
        "cache" -> (c.cacheDir.listFiles() ?: emptyArray()).toList()
        "trash" -> Trash.load().map { it.file }
        "similar" -> {
            val all = Similar.find(c) { !alive }
            all.filterIndexed { i, it -> i > 0 && all[i - 1].extra == it.extra }.map { it.file }
        }
        else -> emptyList()
    }

    /** Cuánto se ahorraría reduciendo los videos grandes a 720p */
    private fun bigVideoSaving(c: Context): Long {
        var sum = 0L
        c.contentResolver.query(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(android.provider.MediaStore.Video.Media.SIZE, android.provider.MediaStore.Video.Media.DURATION, android.provider.MediaStore.Video.Media.DATA), null, null, null)?.use { cur ->
            while (cur.moveToNext()) {
                val p = cur.getString(2) ?: continue
                if (p.startsWith(Trash.dir.absolutePath) || p.contains("(720p)")) continue
                val size = cur.getLong(0); val d = cur.getLong(1)
                val after = if (d <= 0) size / 4 else minOf(size, d / 1000 * (2_500_000L + 128_000L) / 8)
                if (size - after > 15L * 1024 * 1024) sum += size - after
            }
        }
        return sum
    }

    private fun total() = groups.filter { it.check?.isChecked == true }.sumOf { it.cached }

    private fun showResults() {
        spin?.cancel(); ring.rotation = 0f
        ValueAnimator.ofFloat(0f, 360f).apply { duration = 900; interpolator = DecelerateInterpolator(2f); addUpdateListener { ring.sweep = it.animatedValue as Float; ring.invalidate() }; start() }
        val sum = groups.sumOf { it.cached }
        small.text = L.t("se pueden liberar", "can be freed")
        ValueAnimator.ofFloat(0f, sum.toFloat()).apply { duration = 900; addUpdateListener { big.text = fmtSize((it.animatedValue as Float).toLong()) }; start() }
        list.removeAllViews()
        groups.forEachIndexed { i, g ->
            val r = a.hbox().apply { setPadding(8.dp, 10.dp, 10.dp, 10.dp); background = ripple(null, 16f) }
            val cb = a.checkRow("", g.items.isNotEmpty() && g.id != "old" && g.id != "similar").apply { isEnabled = g.items.isNotEmpty(); setOnCheckedChangeListener { _, _ -> updateGo() } }
            g.check = cb
            r.addView(cb, lp(WRAP, WRAP))
            val ic = FrameLayout(a).apply { background = round(g.color and 0x00FFFFFF or 0x24000000, 12f) }
            ic.addView(ImageView(a).apply { setImageDrawable(Ic(g.icon, g.color)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
            r.addView(ic, lp(38.dp, 38.dp).m(r = 12.dp))
            val tc = a.vbox()
            tc.addView(a.label(g.title, 15f, Pal.text, lines = 1), lp(MATCH, WRAP))
            tc.addView(a.label(if (g.items.isEmpty()) L.t("Nada que limpiar", "Nothing to clean") else "${fmtItems(g.items.size).lowercase()}  ·  ${g.desc}", 12f, Pal.sub, lines = 2), lp(MATCH, WRAP).m(t = 3.dp))
            r.addView(tc, lp(0, WRAP, 1f))
            r.addView(a.label(fmtSize(g.cached), 13.5f, if (g.items.isEmpty()) Pal.sub else Pal.text, true), lp(WRAP, WRAP).m(l = 8.dp))
            if (g.items.isNotEmpty() && g.id != "cache") r.setOnClickListener {
                when (g.id) {
                    "trash" -> a.push(FilesScreen(a, Mode.TrashBin))
                    "similar" -> a.push(FilesScreen(a, Mode.Finder(Find.SIMILAR)))
                    else -> a.push(FilesScreen(a, Mode.Items(g.title, g.items.map { FItem(it) })))
                }
            }
            list.addView(r, lp(MATCH, WRAP))
            r.popIn(60L * i, 10f)
        }
        if (videoSave > 0) {
            val r = a.hbox().apply { setPadding(14.dp, 12.dp, 10.dp, 12.dp); background = ripple(round(0x1AE5484D, 16f), 16f); gravity = Gravity.CENTER_VERTICAL }
            val ic = FrameLayout(a).apply { background = round(0x24E5484D, 12f) }
            ic.addView(ImageView(a).apply { setImageDrawable(Ic("video", 0xFFE5484D.toInt())) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
            r.addView(ic, lp(38.dp, 38.dp).m(r = 12.dp))
            val tc = a.vbox()
            tc.addView(a.label(L.t("Videos grandes", "Big videos"), 15f, Pal.text, lines = 1))
            tc.addView(a.label(L.t("Reduciéndolos a 720p ahorras ~", "Shrinking them to 720p saves ~") + fmtSize(videoSave), 12f, Pal.sub, lines = 2), lp(MATCH, WRAP).m(t = 3.dp))
            r.addView(tc, lp(0, WRAP, 1f))
            r.addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(18.dp, 18.dp))
            r.setOnClickListener { a.push(BigVideosScreen(a)) }
            list.addView(r, lp(MATCH, WRAP).m(t = 6.dp))
            r.popIn(60L * groups.size, 10f)
        }
        list.addView(a.label(L.t("Toca un grupo para ver los archivos uno por uno.", "Tap a group to see the files one by one."), 12f, Pal.sub).apply { setPadding(12.dp, 6.dp, 12.dp, 10.dp) })
        updateGo()
        go.visibility = View.VISIBLE; go.popIn(300, 20f)
    }

    private fun updateGo() {
        val t = total()
        go.text = if (t > 0) L.t("Limpiar ", "Clean ") + fmtSize(t) else L.t("Elige qué limpiar", "Choose what to clean")
        go.alpha = if (t > 0) 1f else 0.5f
    }

    private fun clean() {
        val sel = groups.filter { it.check?.isChecked == true && it.items.isNotEmpty() }
        if (sel.isEmpty()) return
        val t = total()
        Dlg(a).title(L.t("¿Limpiar ${fmtSize(t)}?", "Clean ${fmtSize(t)}?"))
            .message(L.t("Las copias, fotos parecidas, APKs y descargas van a la Papelera (se pueden recuperar 30 días). La basura, carpetas vacías, caché y lo que ya estaba en la papelera se borran para siempre.",
                "Copies, similar photos, APKs and downloads go to the Trash (recoverable for 30 days). Junk, empty folders, cache and what was already in the trash are deleted forever."))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Limpiar", "Clean")) {
                var old: List<File> = emptyList()
                Ops.run(a, L.t("Limpiando", "Cleaning"), { job ->
                    old = Ops.filePaths(sel.filter { it.id != "cache" && it.id != "trash" }.flatMap { it.items })
                    for (g in sel) {
                        if (g.id == "trash") { Trash.remove(Trash.load(), job); continue }
                        val ex = g.items.filter { it.exists() }
                        if (g.forever) Ops.deleteForever(ex, job) else History.addTrash(Trash.put(ex, job), L.t("Limpiador", "Cleaner"))
                    }
                }) { err ->
                    Ops.scan(a, old)
                    if (err != null && err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
                    done(t)
                }
            }.show()
    }

    private fun done(freed: Long) {
        list.removeAllViews(); go.visibility = View.GONE
        small.text = L.t("liberados", "freed")
        ValueAnimator.ofFloat(0f, freed.toFloat()).apply { duration = 1200; interpolator = DecelerateInterpolator(2f); addUpdateListener { big.text = fmtSize((it.animatedValue as Float).toLong()) }; start() }
        ring.animate().scaleX(1.08f).scaleY(1.08f).setDuration(250).withEndAction { ring.animate().scaleX(1f).scaleY(1f).setDuration(350).start() }.start()
        val again = a.label(L.t("Revisar otra vez", "Check again"), 15f, Pal.accent, true).apply {
            gravity = Gravity.CENTER; setPadding(16.dp, 14.dp, 16.dp, 14.dp); background = ripple(round(Pal.accentSoft, 18f), 18f)
            setOnClickListener { scan() }
        }
        list.addView(again, lp(MATCH, WRAP))
    }

    override fun back(): Boolean { alive = false; spin?.cancel(); return false }
}

@Suppress("unused") private fun TextView.n() {}
