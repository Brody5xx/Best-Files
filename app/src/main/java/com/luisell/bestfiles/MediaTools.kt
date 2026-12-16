package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import java.io.FileOutputStream

object MediaTools {

    /** Reducir fotos (máx. 2048 px, JPEG 82%) y videos (720p) */
    fun compress(a: MainActivity, files: List<File>, root: android.view.ViewGroup, replaceDefault: Boolean = false, note: String? = null, done: () -> Unit) {
        val imgs = files.filter { kindOf(it.name, false) == Kind.IMAGE }
        val vids = files.filter { kindOf(it.name, false) == Kind.VIDEO }
        if (imgs.isEmpty() && vids.isEmpty()) { a.toast(L.t("Elige fotos o videos", "Pick photos or videos")); return }
        val replace = a.checkRow(L.t("Reemplazar los originales (van a la papelera)", "Replace originals (they go to the trash)"), replaceDefault)
        Dlg(a).title(L.t("Reducir tamaño", "Reduce size"))
            .message(L.t("Las fotos quedan de máximo 2048 px y los videos en 720p. Se ven bien en el teléfono y pesan mucho menos.",
                "Photos become max 2048 px and videos 720p. They look good on the phone and weigh much less.") + (note?.let { "\n\n$it" } ?: ""))
            .add(replace, lp(MATCH, WRAP).m(t = 6.dp))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Reducir", "Reduce")) {
                val before = files.sumOf { it.length() }
                val outs = ArrayList<File>()
                Ops.run(a, L.t("Reduciendo fotos", "Reducing photos"), { job ->
                    job.total = imgs.size.toLong()
                    for (f in imgs) { job.check(); job.current = f.name; photo(f)?.let { outs.add(it) }; job.done++ }
                }) { err ->
                    if (err is Cancelled) return@run
                    videos(a, vids, outs) {
                        val oldFiles = if (replace.isChecked) files.filter { f -> outs.any { o -> o.nameWithoutExtension.startsWith(f.nameWithoutExtension) } } else emptyList()
                        val finish = {
                            Ops.scan(a, outs + oldFiles)
                            val after = outs.sumOf { it.length() }
                            Snack.show(root, L.t("Listo: ${fmtItems(outs.size).lowercase()}  ·  ahora pesan ${fmtSize(after)} (antes ${fmtSize(before)})", "Done: ${fmtItems(outs.size)}  ·  now ${fmtSize(after)} (was ${fmtSize(before)})"))
                            done()
                        }
                        if (oldFiles.isNotEmpty()) Ops.run(a, L.t("Moviendo originales", "Moving originals"), { job -> Trash.put(oldFiles, job) }) { finish() } else finish()
                    }
                }
            }.show()
    }

    private fun photo(f: File): File? {
        val bm = Thumbs.decodeSampled(f, 1024, 1024) ?: return null
        val max = 2048
        val s = minOf(1f, max.toFloat() / maxOf(bm.width, bm.height))
        val out = if (s < 1f) Bitmap.createScaledBitmap(bm, (bm.width * s).toInt(), (bm.height * s).toInt(), true) else bm
        val dst = Ops.unique(f.parentFile!!, f.nameWithoutExtension + L.t(" (reducida)", " (small)") + ".jpg")
        FileOutputStream(dst).use { out.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        if (dst.length() >= f.length() && extOf(f.name) in setOf("jpg", "jpeg")) { dst.delete(); return null }
        dst.setLastModified(f.lastModified())
        return dst
    }

    /** Videos uno por uno con Media3 (usa el chip del teléfono, rápido) */
    private fun videos(a: MainActivity, vids: List<File>, outs: MutableList<File>, done: () -> Unit) {
        if (vids.isEmpty()) { done(); return }
        val pd = ProgressDlg(a, L.t("Reduciendo videos", "Reducing videos")) { cancel?.invoke() }
        pd.show()
        var i = 0
        val h = Handler(Looper.getMainLooper())
        fun next() {
            if (i >= vids.size) { pd.dismiss(); done(); return }
            val f = vids[i]
            val mr = MediaMetadataRetriever()
            var w = 1280; var hh = 720
            try {
                mr.setDataSource(f.absolutePath)
                val vw = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 1280
                val vh = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 720
                val rot = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
                val (ew, eh) = if (rot == 90 || rot == 270) vh to vw else vw to vh
                val short = minOf(ew, eh)
                val sc = if (short > 720) 720f / short else 1f
                w = ((ew * sc).toInt() / 2) * 2; hh = ((eh * sc).toInt() / 2) * 2
            } catch (_: Exception) {} finally { mr.release() }
            val dst = Ops.unique(f.parentFile!!, f.nameWithoutExtension + " (720p).mp4")
            val t = Transformer.Builder(a)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setEncoderFactory(DefaultEncoderFactory.Builder(a).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(2_500_000).build()).build())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(c: Composition, r: ExportResult) { outs.add(dst); i++; next() }
                    override fun onError(c: Composition, r: ExportResult, e: ExportException) { dst.delete(); a.toast(f.name + ": " + (e.message ?: "error")); i++; next() }
                }).build()
            val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(f)))
                .setEffects(Effects(listOf(), listOf(Presentation.createForWidthAndHeight(w, hh, Presentation.LAYOUT_SCALE_TO_FIT)))).build()
            cancel = { t.cancel(); dst.delete(); pd.dismiss(); done() }
            t.start(item, dst.absolutePath)
            val holder = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) pd.update("${i + 1}/${vids.size}  ·  ${f.name}", holder.progress / 100f)
                    else pd.update("${i + 1}/${vids.size}  ·  ${f.name}", -1f)
                    if (i < vids.size && vids.getOrNull(i) == f) h.postDelayed(this, 300)
                }
            }
            poll.run()
        }
        next()
    }
    private var cancel: (() -> Unit)? = null

    /** Unir fotos en un PDF (una foto por hoja tamaño carta/A4) */
    fun photosToPdf(a: MainActivity, files: List<File>, root: android.view.ViewGroup, done: (File) -> Unit) {
        val imgs = files.filter { kindOf(it.name, false) == Kind.IMAGE }.sortedBy { it.name.lowercase() }
        if (imgs.isEmpty()) { a.toast(L.t("Elige fotos", "Pick photos")); return }
        a.askName(L.t("Crear PDF", "Create PDF"), L.t("Documento", "Document") + ".pdf", L.t("Crear", "Create"), true) { n ->
            val dst = Ops.unique(imgs[0].parentFile!!, if (n.lowercase().endsWith(".pdf")) n else "$n.pdf")
            Ops.run(a, L.t("Creando PDF", "Creating PDF"), { job ->
                job.total = imgs.size.toLong()
                val doc = PdfDocument()
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                try {
                    imgs.forEachIndexed { i, f ->
                        job.check(); job.current = f.name
                        val bm = Thumbs.decodeSampled(f, 800, 800) ?: return@forEachIndexed
                        val land = bm.width > bm.height
                        val pw = if (land) 842 else 595; val ph = if (land) 595 else 842
                        val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
                        val c: Canvas = page.canvas
                        c.drawColor(Color.WHITE)
                        val m = 18f
                        val s = minOf((pw - 2 * m) / bm.width, (ph - 2 * m) / bm.height)
                        val dw = bm.width * s; val dh = bm.height * s
                        c.drawBitmap(bm, null, RectF((pw - dw) / 2, (ph - dh) / 2, (pw + dw) / 2, (ph + dh) / 2), paint)
                        doc.finishPage(page); bm.recycle(); job.done++
                    }
                    FileOutputStream(dst).use { doc.writeTo(it) }
                } finally { doc.close() }
            }) { err ->
                if (err != null) { dst.delete(); if (err !is Cancelled) Snack.show(root, L.t("Error: ", "Error: ") + (err.message ?: "")); return@run }
                Ops.scan(a, listOf(dst))
                Snack.show(root, L.t("PDF creado: ", "PDF created: ") + dst.name, L.t("Abrir", "Open")) { ViewerActivity.open(a, dst) }
                done(dst)
            }
        }
    }

    /** Renombrar muchos a la vez */
    fun batchRename(a: MainActivity, files: List<File>, root: android.view.ViewGroup, done: () -> Unit) {
        val sorted = files.sortedBy { it.name.lowercase() }
        var mode = 0
        val chips = a.hbox().apply { background = round(Pal.card2, 16f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        val base = a.inputField(sorted[0].parentFile?.name ?: L.t("Archivo", "File"), L.t("Nombre base", "Base name"))
        val find = a.inputField("", L.t("Buscar", "Find"))
        val repl = a.inputField("", L.t("Cambiar por", "Replace with"))
        val pre = a.inputField("", L.t("Agregar al inicio", "Add at start"))
        val suf = a.inputField("", L.t("Agregar al final", "Add at end"))
        val label = a.inputField("", L.t("Texto (opcional), por ejemplo: Playa", "Text (optional), e.g. Beach"))
        val withTime = a.checkRow(L.t("Agregar también la hora", "Also add the time"), false)
        // fecha en que se tomó cada foto o video (no la de cuando se copió)
        val taken = HashMap<String, Long>()
        fun takenOf(f: File) = taken.getOrPut(f.absolutePath) { PhotoDate.taken(f) }
        val byDate = HashMap<String, Int>()
        val preview = a.label("", 13f, Pal.sub).apply { setLineSpacing(0f, 1.25f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }
        val digits = sorted.size.toString().length.coerceAtLeast(2)
        val dayFmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val timeFmt = java.text.SimpleDateFormat("HH.mm.ss", java.util.Locale.US)
        /** Por fecha: los del mismo día se numeran en el orden en que se tomaron */
        fun dateNames(): Map<String, String> {
            val list = sorted.sortedBy { takenOf(it) }
            val count = list.groupingBy { dayFmt.format(java.util.Date(takenOf(it))) }.eachCount()
            val seen = HashMap<String, Int>()
            return list.associate { f ->
                val ext = if (f.isDirectory || !f.name.contains('.')) "" else "." + f.name.substringAfterLast('.').lowercase()
                val t = takenOf(f); val day = dayFmt.format(java.util.Date(t))
                val n = (seen[day] ?: 0) + 1; seen[day] = n
                val txt = label.text.toString().trim()
                val parts = listOfNotNull(day, if (withTime.isChecked) timeFmt.format(java.util.Date(t)) else null, txt.ifEmpty { null },
                    if (withTime.isChecked && (count[day] ?: 1) == 1) null else n.toString().padStart(2, '0'))
                f.absolutePath to (parts.joinToString(" ") + ext)
            }
        }
        var dateCache: Map<String, String>? = null
        fun newName(i: Int, f: File): String {
            val ext = if (f.isDirectory || !f.name.contains('.')) "" else "." + f.name.substringAfterLast('.')
            val stem = if (f.isDirectory) f.name else f.name.substringBeforeLast('.')
            if (mode == 3) return (dateCache ?: dateNames().also { dateCache = it })[f.absolutePath] ?: f.name
            return when (mode) {
                0 -> base.text.toString().trim() + " " + (i + 1).toString().padStart(digits, '0') + ext
                1 -> (if (find.text.isEmpty()) stem else stem.replace(find.text.toString(), repl.text.toString(), ignoreCase = true)) + ext
                else -> pre.text.toString() + stem + suf.text.toString() + ext
            }
        }
        val fields = listOf(listOf<View>(base), listOf<View>(find, repl), listOf<View>(pre, suf), listOf<View>(label, withTime))
        fun paint() {
            dateCache = null
            for (i in 0 until chips.childCount) (chips.getChildAt(i) as TextView).apply { setTextColor(if (i == mode) Color.WHITE else Pal.text); background = ripple(if (i == mode) round(Pal.accent, 12f) else null, 12f) }
            fields.forEachIndexed { i, l -> l.forEach { it.visibility = if (i == mode) View.VISIBLE else View.GONE } }
            val show = if (mode == 3) sorted.sortedBy { takenOf(it) } else sorted
            preview.text = L.t("Así quedarán:\n", "They'll look like:\n") + show.take(4).mapIndexed { i, f -> "${f.name}  →  ${newName(i, f)}" }.joinToString("\n") + if (sorted.size > 4) "\n..." else ""
        }
        listOf(L.t("Numerar", "Number"), L.t("Reemplazar", "Replace"), L.t("Agregar", "Add"), L.t("Por fecha", "By date")).forEachIndexed { i, t ->
            chips.addView(FitTitle(a, t, 13.5f).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = android.view.Gravity.CENTER; setPadding(2.dp, 10.dp, 2.dp, 10.dp); setOnClickListener { mode = i; paint() } }, lp(0, MATCH, 1f))
        }
        val tw = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) { paint() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        }
        listOf(base, find, repl, pre, suf, label).forEach { it.addTextChangedListener(tw) }
        withTime.setOnCheckedChangeListener { _, _ -> paint() }
        val form = a.vbox()
        form.addView(chips, lp(MATCH, WRAP))
        listOf<View>(base, find, repl, pre, suf, label, withTime).forEach { form.addView(it, lp(MATCH, WRAP).m(t = 10.dp)) }
        // si todo son fotos o videos, empieza en "Por fecha"
        if (sorted.all { kindOf(it.name, false) == Kind.IMAGE || kindOf(it.name, false) == Kind.VIDEO }) mode = 3
        form.addView(preview, lp(MATCH, WRAP).m(t = 12.dp))
        paint()
        Dlg(a).title(L.t("Renombrar ${sorted.size}", "Rename ${sorted.size}")).scrollable(form)
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Renombrar", "Rename")) {
                var ok = 0; val old = Ops.filePaths(sorted); val news = ArrayList<File>(); val hp = ArrayList<Pair<File, File>>()
                sorted.forEachIndexed { i, f ->
                    val n = newName(i, f).trim()
                    if (n.isEmpty() || n.contains('/') || n == f.name) return@forEachIndexed
                    val t = File(f.parentFile, n)
                    val dst = if (t.exists()) Ops.unique(f.parentFile!!, n) else t
                    if (f.renameTo(dst)) { ok++; news.add(dst); hp.add(f to dst); Tags.move(f.absolutePath, dst.absolutePath) }
                }
                History.add(History.RENAME, hp)
                Ops.scan(a, old + news)
                Snack.show(root, L.t("Renombrados: $ok", "Renamed: $ok"))
                done()
            }.show()
    }
}

@Suppress("unused") private fun LinearLayout.n() {}
@Suppress("unused") private val keep = Bitmap.Config.ARGB_8888
