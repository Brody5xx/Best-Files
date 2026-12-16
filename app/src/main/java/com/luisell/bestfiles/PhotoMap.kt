package com.luisell.bestfiles

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.media.ExifInterface
import android.provider.MediaStore
import android.util.LruCache
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan

/** Permiso para leer dónde se tomó cada foto (Android 10 o más nuevo lo esconde sin él) */
object MediaLocation {
    fun has(c: Context) = android.os.Build.VERSION.SDK_INT < 29 || c.checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun ask(a: android.app.Activity) { if (!has(a)) a.requestPermissions(arrayOf(android.Manifest.permission.ACCESS_MEDIA_LOCATION), 91) }
}

/** Las fotos que tienen ubicación (se guarda para no leerlas otra vez) */
object GeoIndex {
    class P(val path: String, val lat: Double, val lon: Double, val date: Long)
    private class E(val mtime: Long, val lat: Double, val lon: Double, val date: Long)

    private fun file(c: Context) = File(c.filesDir, "geo-indice.txt")

    private fun load(c: Context): HashMap<String, E> {
        val m = HashMap<String, E>()
        try { file(c).forEachLine { l -> val p = l.split('\t'); if (p.size >= 5) m[p[0]] = E(p[1].toLong(), p[2].toDoubleOrNull() ?: Double.NaN, p[3].toDoubleOrNull() ?: Double.NaN, p[4].toLong()) } } catch (_: Exception) {}
        return m
    }

    /** Busca las fotos con ubicación. progress(n, total) se llama de vez en cuando */
    fun build(c: Context, job: Job, progress: (Int, Int) -> Unit): List<P> {
        val old = load(c)
        val rows = ArrayList<Triple<String, Long, Long>>()
        c.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media.DATA, MediaStore.Images.Media.DATE_MODIFIED, MediaStore.Images.Media.DATE_TAKEN), null, null, null)?.use { cur ->
            while (cur.moveToNext()) { val p = cur.getString(0) ?: continue; rows += Triple(p, cur.getLong(1) * 1000, cur.getLong(2)) }
        }
        val out = ArrayList<P>(); val fresh = HashMap<String, E>()
        var n = 0; var changed = false
        for ((p, mt, taken) in rows) {
            job.check()
            val f = File(p)
            if (!FolderLock.visible(f)) continue
            val real = f.lastModified().takeIf { it > 0 } ?: mt
            var e = old[p]?.takeIf { it.mtime == real }
            if (e == null) {
                changed = true
                val ll = FloatArray(2)
                val ok = try { ExifInterface(p).getLatLong(ll) && !(ll[0] == 0f && ll[1] == 0f) } catch (_: Exception) { false }
                e = E(real, if (ok) ll[0].toDouble() else Double.NaN, if (ok) ll[1].toDouble() else Double.NaN, if (taken > 0) taken else real)
            }
            fresh[p] = e
            if (!e.lat.isNaN()) out += P(p, e.lat, e.lon, e.date)
            if (++n % 50 == 0) progress(n, rows.size)
        }
        if (changed || fresh.size != old.size) try { file(c).bufferedWriter().use { w -> fresh.forEach { (k, v) -> w.write("$k\t${v.mtime}\t${if (v.lat.isNaN()) "x" else v.lat}\t${if (v.lon.isNaN()) "x" else v.lon}\t${v.date}\n") } } } catch (_: Exception) {}
        progress(rows.size, rows.size)
        return out.sortedByDescending { it.date }
    }

    fun clear(c: Context) { file(c).delete() }
}

/** Mapa (cuadritos de OpenStreetMap) que se mueve con el dedo, con las fotos encima agrupadas */
@SuppressLint("ViewConstructor")
class MapView(c: Context, private val onLong: (List<GeoIndex.P>) -> Unit = {}, private val onCluster: (List<GeoIndex.P>) -> Unit) : View(c) {
    var points: List<GeoIndex.P> = emptyList(); set(v) { field = v; clusters = null; invalidate() }
    private var zoom = 3.0              // zoom con decimales
    private var cx = 0.5; private var cy = 0.5   // centro (0..1 del mundo)
    private val tiles = LruCache<String, Bitmap>(120)
    private val loading = HashSet<String>()
    private val net = Executors.newFixedThreadPool(2)
    private val thumbs = LruCache<String, Bitmap>(80)
    private val thumbLoading = HashSet<String>()
    private val thumbExec = Executors.newSingleThreadExecutor()
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bg = Paint().apply { color = 0xFFE8E6E1.toInt() }
    private class Cl(val x: Float, val y: Float, val list: List<GeoIndex.P>)
    private var clusters: List<Cl>? = null
    private val disk = File(c.cacheDir, "mapa").apply { mkdirs() }

    companion object {
        fun x(lon: Double) = (lon + 180.0) / 360.0
        fun y(lat: Double): Double { val r = Math.toRadians(lat.coerceIn(-85.0, 85.0)); return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 }
        fun lat(y: Double) = Math.toDegrees(atan(kotlin.math.sinh(PI * (1 - 2 * y))))
    }

    private val worldPx get() = 256.0 * 2.0.pow(zoom) * resources.displayMetrics.density / 1.6

    /** Que se vean todas las fotos */
    fun fit() {
        if (points.isEmpty() || width == 0) return
        val xs = points.map { x(it.lon) }; val ys = points.map { y(it.lat) }
        cx = (xs.min() + xs.max()) / 2; cy = (ys.min() + ys.max()) / 2
        val spanX = (xs.max() - xs.min()).coerceAtLeast(1e-5); val spanY = (ys.max() - ys.min()).coerceAtLeast(1e-5)
        val need = minOf(width / spanX, height / spanY) * 0.75
        zoom = (ln(need * 1.6 / resources.displayMetrics.density / 256.0) / ln(2.0)).coerceIn(2.0, 16.0)
        clusters = null; invalidate()
    }

    private fun toScreen(px: Double, py: Double): Pair<Float, Float> = Pair(((px - cx) * worldPx + width / 2).toFloat(), ((py - cy) * worldPx + height / 2).toFloat())

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        val tz = zoom.toInt().coerceIn(1, 18)
        val n = 1 shl tz
        val tileSize = worldPx / n
        val left = cx * worldPx - width / 2; val top = cy * worldPx - height / 2
        val x0 = (left / tileSize).toInt() - 1; val x1 = ((left + width) / tileSize).toInt() + 1
        val y0 = (top / tileSize).toInt().coerceAtLeast(0); val y1 = ((top + height) / tileSize).toInt().coerceAtMost(n - 1)
        for (tx in x0..x1) for (ty in y0..y1) {
            val wx = ((tx % n) + n) % n
            val key = "$tz/$wx/$ty"
            val bm = tiles.get(key)
            val dl = (tx * tileSize - left).toFloat(); val dt = (ty * tileSize - top).toFloat()
            if (bm != null) c.drawBitmap(bm, null, android.graphics.RectF(dl, dt, dl + tileSize.toFloat() + 0.5f, dt + tileSize.toFloat() + 0.5f), tilePaint)
            else load(tz, wx, ty)
        }
        // fotos agrupadas
        val cl = clusters ?: group().also { clusters = it }
        val r = 26f * resources.displayMetrics.density
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x44000000 }
        val badge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.accent }
        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 11.5f * resources.displayMetrics.density; typeface = android.graphics.Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
        for (k in cl) {
            if (k.x < -r || k.y < -r || k.x > width + r || k.y > height + r) continue
            c.drawCircle(k.x, k.y + 2, r + 3, shadow)
            c.drawCircle(k.x, k.y, r + 3, ring)
            val th = thumb(k.list[0].path)
            if (th != null) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(th, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { val s = 2 * r / minOf(th.width, th.height); setScale(s, s); postTranslate(k.x - th.width * s / 2, k.y - th.height * s / 2) }) } }
                c.drawCircle(k.x, k.y, r, p)
            } else c.drawCircle(k.x, k.y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9CA3AF.toInt() })
            if (k.list.size > 1) {
                val t = if (k.list.size > 999) "999+" else k.list.size.toString()
                val bw = maxOf(22f * resources.displayMetrics.density, txt.measureText(t) + 12 * resources.displayMetrics.density)
                val bx = k.x + r * 0.75f; val by = k.y - r * 0.75f
                c.drawRoundRect(bx - bw / 2, by - 11 * resources.displayMetrics.density, bx + bw / 2, by + 11 * resources.displayMetrics.density, 11 * resources.displayMetrics.density, 11 * resources.displayMetrics.density, badge)
                c.drawText(t, bx, by + 4 * resources.displayMetrics.density, txt)
            }
        }
    }

    private fun group(): List<Cl> {
        val cell = 64f * resources.displayMetrics.density
        val m = LinkedHashMap<Long, MutableList<Pair<GeoIndex.P, Pair<Float, Float>>>>()
        for (p in points) {
            val s = toScreen(x(p.lon), y(p.lat))
            val key = (Math.floor(s.first / cell.toDouble()).toLong() shl 32) xor (Math.floor(s.second / cell.toDouble()).toLong() and 0xffffffffL)
            m.getOrPut(key) { ArrayList() }.add(p to s)
        }
        return m.values.map { l -> Cl(l.map { it.second.first }.average().toFloat(), l.map { it.second.second }.average().toFloat(), l.map { it.first }) }
    }

    private fun load(z: Int, x: Int, y: Int) {
        val key = "$z/$x/$y"
        if (!loading.add(key)) return
        net.execute {
            val f = File(disk, "$z-$x-$y.png")
            val bm = try {
                if (f.exists() && System.currentTimeMillis() - f.lastModified() < 30L * 86_400_000) BitmapFactory.decodeFile(f.absolutePath)
                else {
                    val conn = java.net.URL("https://tile.openstreetmap.org/$key.png").openConnection() as java.net.HttpURLConnection
                    conn.setRequestProperty("User-Agent", "BestFiles/1.0 (Android file manager)"); conn.connectTimeout = 7000; conn.readTimeout = 9000
                    val bytes = try { conn.inputStream.use { it.readBytes() } } finally { conn.disconnect() }
                    f.writeBytes(bytes); BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            } catch (_: Exception) { null }
            post { loading.remove(key); if (bm != null) { tiles.put(key, bm); invalidate() } }
        }
    }

    private fun thumb(path: String): Bitmap? {
        thumbs.get(path)?.let { return it }
        if (thumbLoading.add(path)) thumbExec.execute {
            val b = try { Thumbs.decodeSampled(File(path), 160, 160) } catch (_: Exception) { null }
            post { thumbLoading.remove(path); if (b != null) { thumbs.put(path, b); invalidate() } }
        }
        return null
    }

    private val scaleGd = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomAt(ln(d.scaleFactor.toDouble()) / ln(2.0), d.focusX, d.focusY); return true }
    })
    private val gd = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean { cx += dx / worldPx; cy = (cy + dy / worldPx).coerceIn(0.0, 1.0); clusters = null; invalidate(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { zoomAt(1.0, e.x, e.y); return true }
        private fun at(e: MotionEvent) = (clusters ?: emptyList()).minByOrNull { Math.hypot((it.x - e.x).toDouble(), (it.y - e.y).toDouble()) }?.takeIf { Math.hypot((it.x - e.x).toDouble(), (it.y - e.y).toDouble()) < 30f * resources.displayMetrics.density }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean { at(e)?.let { onCluster(it.list) }; return true }
        override fun onLongPress(e: MotionEvent) { at(e)?.let { performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong(it.list) } }
    })

    /** Acercar o alejar manteniendo quieto el punto donde están los dedos */
    fun zoomAt(dz: Double, fx: Float, fy: Float) {
        val before = zoom
        zoom = (zoom + dz).coerceIn(2.0, 18.0)
        val k = 2.0.pow(zoom - before)
        val wx = cx + (fx - width / 2) / (worldPx / k); val wy = cy + (fy - height / 2) / (worldPx / k)
        cx = wx - (fx - width / 2) / worldPx; cy = (wy - (fy - height / 2) / worldPx).coerceIn(0.0, 1.0)
        clusters = null; invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean { scaleGd.onTouchEvent(e); if (!scaleGd.isInProgress) gd.onTouchEvent(e); parent?.requestDisallowInterceptTouchEvent(true); return true }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); clusters = null; if (ow == 0) fit() }
    fun release() { net.shutdownNow(); thumbExec.shutdownNow() }
}

/** Pantalla: tus fotos en el mapa, o en lista por lugar */
class PhotoMapScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val map = MapView(a, { list -> fullScreen(list) }) { list -> gallery(placeOf(list), list) }
    private val placesList = RecyclerView(a)
    private val status = a.label("", 13.5f, Color.WHITE, true)
    private var pts: List<GeoIndex.P> = emptyList()
    private var tab = 0
    private val tabs = a.hbox()
    private val placeNames = HashMap<String, String>()

    init {
        view.setBackgroundColor(Pal.bg)
        val col = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 10.dp, 6.dp); minimumHeight = 60.dp; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Fotos en el mapa", "Photos on the map"), 19f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("refresh") { load() })
        col.addView(bar, lp(MATCH, WRAP))
        tabs.setPadding(14.dp, 0, 14.dp, 8.dp)
        col.addView(tabs, lp(MATCH, WRAP))
        val stage = FrameLayout(a)
        stage.addView(map, FrameLayout.LayoutParams(MATCH, MATCH))
        placesList.layoutManager = LinearLayoutManager(a); placesList.visibility = View.GONE; placesList.setPadding(12.dp, 4.dp, 12.dp, 30.dp); placesList.clipToPadding = false
        placesList.setBackgroundColor(Pal.bg)
        stage.addView(placesList, FrameLayout.LayoutParams(MATCH, MATCH))
        stage.addView(a.label("© OpenStreetMap", 10f, 0xFF333333.toInt()).apply { setPadding(6.dp, 2.dp, 6.dp, 2.dp); background = round(0xCCFFFFFF.toInt(), 6f); tag = "attr" }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, 8.dp, 8.dp) })
        status.apply { setPadding(16.dp, 10.dp, 16.dp, 10.dp); background = round(0xE6202229.toInt(), 18f); gravity = Gravity.CENTER }
        stage.addView(status, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = 12.dp })
        col.addView(stage, lp(MATCH, 0, 1f))
        view.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        paintTabs()
        MediaLocation.ask(a)
        load()
    }

    private fun paintTabs() {
        tabs.removeAllViews()
        listOf(L.t("Mapa", "Map"), L.t("Por lugar", "By place")).forEachIndexed { i, t ->
            val on = i == tab
            tabs.addView(a.label(t, 14.5f, if (on) Color.WHITE else Pal.text, true).apply {
                gravity = Gravity.CENTER; setPadding(18.dp, 10.dp, 18.dp, 10.dp); background = ripple(round(if (on) Pal.accent else Pal.card, 18f), 18f)
                setOnClickListener { tab = i; paintTabs(); placesList.visibility = if (i == 1) View.VISIBLE else View.GONE; if (i == 1) places() }
            }, lp(WRAP, WRAP).m(r = 8.dp))
        }
    }

    private fun load() {
        status.visibility = View.VISIBLE
        status.text = L.t("Buscando fotos con ubicación...", "Looking for photos with a location...")
        Ops.io.execute {
            val l = try { GeoIndex.build(a, Job()) { n, t -> Ops.main.post { status.text = L.t("Revisando fotos: $n de $t", "Checking photos: $n of $t") } } } catch (_: Exception) { emptyList() }
            Ops.main.post {
                pts = l; map.points = l; map.post { map.fit() }
                if (l.isEmpty()) status.text = if (!MediaLocation.has(a)) L.t("Dale permiso para ver dónde se tomaron tus fotos (Ajustes > Apps > Best Files > Permisos > Fotos y videos).", "Allow access to where your photos were taken (Settings > Apps > Best Files > Permissions).")
                    else L.t("Ninguna foto tiene ubicación guardada. Para que la tengan, enciende la ubicación en la cámara.", "No photos have a location. Turn on location in your camera settings.")
                else { status.text = L.t("${l.size} fotos con ubicación", "${l.size} photos with a location"); status.postDelayed({ status.animate().alpha(0f).setDuration(400).withEndAction { status.visibility = View.GONE; status.alpha = 1f }.start() }, 2500) }
                if (tab == 1) places()
            }
        }
    }

    /** Nombre del lugar (ciudad) de un grupo de fotos, recordado para no preguntar otra vez */
    private fun key(p: GeoIndex.P) = String.format(java.util.Locale.US, "%.1f,%.1f", p.lat, p.lon)
    private fun fotos(n: Int) = if (n == 1) L.t("1 foto", "1 photo") else L.t("$n fotos", "$n photos")
    private fun placeOf(l: List<GeoIndex.P>): String = placeNames[key(l[0])] ?: L.t("${l.size} fotos aquí", "${l.size} photos here")

    private fun places() {
        val groups = pts.groupBy { key(it) }.values.sortedByDescending { it.size }
        placesList.adapter = PlaceAd(groups)
        Ops.io.execute {
            val saved = try { org.json.JSONObject(Prefs.sp.getString("geo_places", "{}") ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
            for (g in groups) {
                val k = key(g[0])
                val name = saved.optString(k).ifEmpty {
                    try {
                        @Suppress("DEPRECATION") android.location.Geocoder(a, if (L.es) java.util.Locale("es") else java.util.Locale.US).getFromLocation(g[0].lat, g[0].lon, 1)?.firstOrNull()?.let { ad ->
                            listOfNotNull(ad.locality ?: ad.subAdminArea, ad.adminArea, ad.countryName).distinct().joinToString(", ")
                        } ?: ""
                    } catch (_: Exception) { "" }.also { if (it.isNotEmpty()) saved.put(k, it) }
                }
                if (name.isNotEmpty()) Ops.main.post { placeNames[k] = name; placesList.adapter?.notifyDataSetChanged() }
            }
            Prefs.sp.edit().putString("geo_places", saved.toString()).apply()
        }
    }

    /** Fila de un lugar (las partes se guardan aquí; no se buscan por etiqueta, porque la miniatura usa su propia etiqueta) */
    private class PlaceVH(v: View, val th: ImageView, val n: TextView, val s: TextView) : RecyclerView.ViewHolder(v)

    private inner class PlaceAd(val groups: List<List<GeoIndex.P>>) : RecyclerView.Adapter<PlaceVH>() {
        override fun getItemCount() = groups.size
        override fun onCreateViewHolder(p: ViewGroup, t: Int): PlaceVH {
            val r = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(10.dp, 10.dp, 10.dp, 10.dp); background = ripple(round(Pal.card, 18f), 18f); layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { bottomMargin = 8.dp } }
            val th = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = RoundOutline(14f.dp); background = round(Pal.bg, 14f) }
            r.addView(th, lp(60.dp, 60.dp).m(r = 12.dp))
            val n = a.label("", 15.5f, Pal.text, true, 2); val s = a.label("", 12.5f, Pal.sub)
            val c = a.vbox(); c.addView(n); c.addView(s)
            r.addView(c, lp(0, WRAP, 1f))
            r.addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(18.dp, 18.dp))
            return PlaceVH(r, th, n, s)
        }
        override fun onBindViewHolder(h: PlaceVH, i: Int) {
            val g = groups[i]
            h.th.setImageDrawable(null)
            Thumbs.load(h.th, File(g[0].path), Kind.IMAGE, 160) {}
            h.n.text = placeNames[key(g[0])] ?: String.format(java.util.Locale.US, "%.3f, %.3f", g[0].lat, g[0].lon)
            val d1 = g.minOf { it.date }; val d2 = g.maxOf { it.date }
            h.s.text = fotos(g.size) + "  ·  " + fmtDateShort(d1) + if (fmtDateShort(d1) != fmtDateShort(d2)) " – " + fmtDateShort(d2) else ""
            h.itemView.setOnClickListener { gallery(h.n.text.toString(), g) }
            h.itemView.setOnLongClickListener { fullScreen(g); true }
        }
    }

    private fun fmtDateShort(t: Long) = java.text.SimpleDateFormat("d MMM yyyy", if (L.es) java.util.Locale("es") else java.util.Locale.US).format(java.util.Date(t))

    /** Las fotos de un lugar en pantalla completa; deslizando pasas a la siguiente */
    private fun fullScreen(list: List<GeoIndex.P>) {
        val files = list.sortedByDescending { it.date }.map { File(it.path) }.filter { it.exists() }
        if (files.isEmpty()) return
        ViewerActivity.open(a, files[0], list = files)
    }

    /** Las fotos de un lugar en una galería (cuadrícula) */
    private fun gallery(title: String, list: List<GeoIndex.P>) {
        val l = list.filter { File(it.path).exists() }
        if (l.isEmpty()) return
        a.push(PlaceGallery(a, title, l))
    }

    override fun resume() { if (pts.isEmpty()) load() }
    override fun closed() { map.release() }
}

/** Galería de las fotos de un lugar: todas a la vez, agrupadas por día. Tocas una y se abre grande (y puedes deslizar). */
class PlaceGallery(a: MainActivity, private val title: String, pts: List<GeoIndex.P>) : Screen(a) {
    override val view = FrameLayout(a)
    private val sorted = pts.sortedByDescending { it.date }
    private val files = ArrayList(sorted.map { File(it.path) })
    private val dates = HashMap<String, Long>().apply { sorted.forEach { put(it.path, it.date) } }
    // filas: encabezado de día (String) o foto (índice en files)
    private val rows = ArrayList<Any>()
    private val grid = RecyclerView(a)
    private val cols = 3
    private var count: TextView? = null

    private class PicVH(v: View, val iv: ImageView) : RecyclerView.ViewHolder(v)
    private class DayVH(val t: TextView) : RecyclerView.ViewHolder(t)

    init {
        view.setBackgroundColor(Pal.bg)
        rebuild()
        val col = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 10.dp, 6.dp); minimumHeight = 60.dp; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tt = a.vbox()
        tt.addView(FitTitle(a, title, 19f).apply { setTextColor(Pal.text); typeface = android.graphics.Typeface.DEFAULT_BOLD })
        count = a.label(if (files.size == 1) L.t("1 foto", "1 photo") else L.t("${files.size} fotos", "${files.size} photos"), 13f, Pal.sub)
        tt.addView(count)
        bar.addView(tt, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("play") { open(0) })
        col.addView(bar, lp(MATCH, WRAP))
        val gap = 3.dp
        val glm = androidx.recyclerview.widget.GridLayoutManager(a, cols)
        glm.spanSizeLookup = object : androidx.recyclerview.widget.GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(p: Int) = if (rows[p] is String) cols else 1 }
        grid.layoutManager = glm
        grid.setPadding(10.dp, 0, 10.dp, 30.dp); grid.clipToPadding = false
        grid.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = rows.size
            override fun getItemViewType(p: Int) = if (rows[p] is String) 0 else 1
            override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
                if (type == 0) return DayVH(a.label("", 15f, Pal.text, true).apply { setPadding(6.dp, 16.dp, 6.dp, 8.dp); layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) })
                val box = object : FrameLayout(a) { override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w) }
                box.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { setMargins(gap / 2, gap / 2, gap / 2, gap / 2) }
                box.background = round(Pal.card, 12f); box.clipToOutline = true
                box.outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 12f.dp) } }
                val iv = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
                box.foreground = ripple(null, 12f)
                return PicVH(box, iv)
            }
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, p: Int) {
                val r = rows[p]
                if (h is DayVH) { h.t.text = r as String; return }
                h as PicVH; val i = r as Int
                h.iv.setImageDrawable(null); h.iv.alpha = 0f
                Thumbs.load(h.iv, files[i], Kind.IMAGE, 360) { h.iv.animate().alpha(1f).setDuration(220).start() }
                h.itemView.setOnClickListener { quick(i) }
                h.itemView.scaleX = 0.92f; h.itemView.scaleY = 0.92f
                h.itemView.animate().scaleX(1f).scaleY(1f).setDuration(260).setStartDelay((minOf(p, 15) * 18).toLong()).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
        }
        col.addView(grid, lp(MATCH, 0, 1f))
        view.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun rebuild() {
        rows.clear()
        val fmtDay = java.text.SimpleDateFormat("EEEE d 'de' MMMM 'de' yyyy".takeIf { L.es } ?: "EEEE, MMMM d, yyyy", if (L.es) java.util.Locale("es") else java.util.Locale.US)
        var last = ""
        files.forEachIndexed { i, f ->
            val d = fmtDay.format(java.util.Date(dates[f.path] ?: f.lastModified())).replaceFirstChar { it.uppercase() }
            if (d != last) { rows += d; last = d }
            rows += i
        }
        count?.text = if (files.size == 1) L.t("1 foto", "1 photo") else L.t("${files.size} fotos", "${files.size} photos")
    }

    /** Tocar una foto: el panel con sus opciones (Abrir, Compartir, Marcar, Más), como en las carpetas */
    private fun quick(i: Int) {
        val items = files.filter { it.exists() }.map { FItem(it) }
        val p = items.indexOfFirst { it.path == files[i].absolutePath }
        if (p < 0) return
        view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        QuickLook(a, items, p, { f -> asFiles(items, f, false) }) { f -> asFiles(items, f, true) }
    }

    /** Marcar o "Más": se abren las fotos del lugar como archivos, con esa foto marcada y todas las opciones */
    private fun asFiles(items: List<FItem>, f: FItem, more: Boolean) {
        val fs = FilesScreen(a, Mode.Items(title, items))
        a.push(fs)
        fs.view.post { fs.selectFile(f.file, more) }
    }

    /** Si al volver alguna foto se borró o se movió, se quita de la galería */
    override fun resume() {
        if (files.all { it.exists() }) return
        val keep = files.filter { it.exists() }
        if (keep.isEmpty()) { a.onBackPressed(); return }
        files.clear(); files.addAll(keep)
        rebuild(); grid.adapter?.notifyDataSetChanged()
    }

    private fun open(i: Int) {
        val ex = files.filter { it.exists() }
        val f = files[i].takeIf { it.exists() } ?: ex.firstOrNull() ?: return
        ViewerActivity.open(a, f, list = ex)
    }
}
