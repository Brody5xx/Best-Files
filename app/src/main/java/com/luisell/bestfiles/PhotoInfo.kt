package com.luisell.bestfiles

import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/** Fecha en que se tomó una foto o video (lo que guarda la cámara adentro del archivo) */
object PhotoDate {
    fun taken(f: File): Long {
        val k = kindOf(f.name, false)
        try {
            if (k == Kind.IMAGE) {
                val e = ExifInterface(f.absolutePath)
                val s = e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: e.getAttribute(ExifInterface.TAG_DATETIME)
                if (s != null) SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(s)?.time?.let { if (it > 0) return it }
            }
            if (k == Kind.VIDEO) {
                MediaMetadataRetriever().use { r ->
                    r.setDataSource(f.absolutePath)
                    val s = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                    if (s != null && !s.startsWith("1904") && !s.startsWith("1970")) {
                        val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                        fmt.parse(s.take(15))?.time?.let { return it }
                    }
                }
            }
        } catch (_: Exception) {}
        // si el archivo no lo dice, se usa la fecha del archivo
        return f.lastModified()
    }
}

/** Todo lo que la cámara guardó dentro de la foto */
class PhotoInfo(
    val taken: Long?, val make: String?, val model: String?, val lens: String?,
    val iso: String?, val aperture: String?, val exposure: String?, val focal: String?, val flash: Boolean?,
    val width: Int, val height: Int, val lat: Double?, val lon: Double?, val alt: Double?, val software: String?,
) {
    val camera get() = listOfNotNull(make?.trim()?.takeIf { it.isNotEmpty() }, model?.trim()?.takeIf { it.isNotEmpty() })
        .let { l -> if (l.size == 2 && l[1].startsWith(l[0], true)) l[1] else l.joinToString(" ") }.ifEmpty { null }

    companion object {
        fun read(f: File): PhotoInfo? = try {
            val e = ExifInterface(f.absolutePath)
            val ll = FloatArray(2)
            val hasGps = e.getLatLong(ll)
            val s = e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: e.getAttribute(ExifInterface.TAG_DATETIME)
            val t = s?.let { try { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(it)?.time } catch (_: Exception) { null } }
            val fn = e.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
            val ex = e.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
            val fl = e.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0)
            val fl35 = e.getAttributeInt("FocalLengthIn35mmFilm", 0)
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
            PhotoInfo(
                t, e.getAttribute(ExifInterface.TAG_MAKE), e.getAttribute(ExifInterface.TAG_MODEL), e.getAttribute("LensModel"),
                e.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS) ?: e.getAttribute("PhotographicSensitivity"),
                if (fn > 0) "f/" + String.format(Locale.US, "%.1f", fn) else null,
                if (ex > 0) (if (ex < 1) "1/" + Math.round(1 / ex) else String.format(Locale.US, "%.1f", ex)) + " s" else null,
                if (fl > 0) String.format(Locale.US, "%.1f mm", fl) + (if (fl35 > 0) " ($fl35 mm)" else "") else null,
                e.getAttribute(ExifInterface.TAG_FLASH)?.toIntOrNull()?.let { it and 1 == 1 },
                o.outWidth, o.outHeight,
                if (hasGps) ll[0].toDouble() else null, if (hasGps) ll[1].toDouble() else null,
                e.getAltitude(Double.NaN).takeIf { !it.isNaN() && it != 0.0 }, e.getAttribute(ExifInterface.TAG_SOFTWARE),
            )
        } catch (_: Exception) { null }

        /** Quita la ubicación (para compartir sin decir dónde se tomó). Devuelve true si se pudo */
        fun removeLocation(f: File): Boolean = try {
            val e = ExifInterface(f.absolutePath)
            for (t in listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
                ExifInterface.TAG_GPS_PROCESSING_METHOD, "GPSImgDirection", "GPSImgDirectionRef", "GPSSpeed", "GPSSpeedRef", "GPSDestBearing", "GPSDestBearingRef", "GPSHPositioningError"))
                e.setAttribute(t, null)
            val m = f.lastModified()
            e.saveAttributes(); f.setLastModified(m); true
        } catch (_: Exception) { false }
    }
}

/** Ventana de "Detalles" de una foto: cuándo, con qué teléfono, dónde (con mapa) y botón para quitar la ubicación */
object PhotoDetails {
    private val dateFmt get() = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.FULL, java.text.DateFormat.SHORT, if (L.es) Locale("es") else Locale.US)

    fun show(a: android.app.Activity, f: File, changed: () -> Unit = {}) {
        // sin este permiso, Android esconde dónde se tomó la foto
        if (!MediaLocation.has(a)) MediaLocation.ask(a)
        val col = a.vbox()
        val pi = PhotoInfo.read(f)
        fun section(icon: String, t: String) {
            val r = a.hbox().apply { gravity = android.view.Gravity.CENTER_VERTICAL }
            r.addView(android.widget.ImageView(a).apply { setImageDrawable(Ic(icon, Pal.accent)) }, lp(18.dp, 18.dp).m(r = 8.dp))
            r.addView(a.label(t, 13f, Pal.accent, true))
            col.addView(r, lp(MATCH, WRAP).m(t = 16.dp, b = 2.dp))
        }
        fun row(k: String, v: String?) {
            if (v.isNullOrBlank()) return
            val r = a.hbox().apply { setPadding(0, 5.dp, 0, 5.dp) }
            r.addView(a.label(k, 13.5f, Pal.sub), lp(110.dp, WRAP))
            r.addView(a.label(v, 14.5f, Pal.text).apply { setTextIsSelectable(true) }, lp(0, WRAP, 1f))
            col.addView(r, lp(MATCH, WRAP))
        }
        section("calendar", L.t("Cuándo", "When"))
        row(L.t("Tomada", "Taken"), pi?.taken?.let { dateFmt.format(java.util.Date(it)).replaceFirstChar { c -> c.uppercase() } } ?: L.t("La foto no lo dice", "Not saved in the photo"))
        row(L.t("Archivo", "File date"), fmtDate(f.lastModified()))

        section("phone", L.t("Con qué", "Taken with"))
        row(L.t("Teléfono", "Device"), pi?.camera ?: L.t("La foto no lo dice", "Not saved in the photo"))
        row(L.t("Lente", "Lens"), pi?.lens)
        row(L.t("Ajustes", "Settings"), listOfNotNull(pi?.aperture, pi?.exposure, pi?.iso?.let { "ISO $it" }, pi?.focal).joinToString("  ·  "))
        row("Flash", pi?.flash?.let { if (it) L.t("Sí", "Yes") else L.t("No", "No") })
        row(L.t("Programa", "Software"), pi?.software)

        section("image", L.t("La foto", "The photo"))
        row(L.t("Nombre", "Name"), f.name)
        row(L.t("Tamaño", "Size"), fmtSize(f.length()) + if ((pi?.width ?: 0) > 0) "  ·  ${pi!!.width} × ${pi.height}  ·  " + String.format(Locale.US, "%.1f MP", pi.width * pi.height / 1_000_000.0) else "")
        row(L.t("Carpeta", "Folder"), f.parent?.removePrefix(Storage.root.absolutePath)?.ifEmpty { "/" })

        section("pin", L.t("Dónde", "Where"))
        val lat = pi?.lat; val lon = pi?.lon
        if (lat == null || lon == null) {
            row(L.t("Lugar", "Place"), if (!MediaLocation.has(a)) L.t("Dale permiso a Best Files para ver la ubicación de tus fotos y vuelve a abrir esto", "Allow Best Files to see your photos' location and open this again") else L.t("Esta foto no tiene ubicación guardada", "This photo has no location saved"))
        } else {
            val place = a.label(L.t("Buscando el lugar...", "Finding the place..."), 14.5f, Pal.text, true)
            col.addView(place, lp(MATCH, WRAP).m(t = 4.dp))
            col.addView(a.label(String.format(Locale.US, "%.5f, %.5f", lat, lon) + (pi.alt?.let { String.format(Locale.US, "  ·  %.0f m", it) } ?: ""), 12.5f, Pal.sub).apply { setTextIsSelectable(true) }, lp(MATCH, WRAP).m(t = 2.dp))
            val map = android.widget.FrameLayout(a).apply { background = round(Pal.bg, 16f); clipToOutline = true; outlineProvider = RoundOutline(16f.dp) }
            val img = android.widget.ImageView(a).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }
            map.addView(img, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
            map.addView(a.label("© OpenStreetMap", 10f, 0xFF333333.toInt()).apply { setPadding(6.dp, 2.dp, 6.dp, 2.dp); background = round(0xCCFFFFFF.toInt(), 6f) }, android.widget.FrameLayout.LayoutParams(WRAP, WRAP, android.view.Gravity.BOTTOM or android.view.Gravity.END).apply { setMargins(0, 0, 6.dp, 6.dp) })
            val wait = a.label(L.t("Cargando mapa...", "Loading map..."), 13f, Pal.sub).apply { gravity = android.view.Gravity.CENTER }
            map.addView(wait, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
            map.setOnClickListener { openMap(a, lat, lon) }
            col.addView(map, lp(MATCH, 170.dp).m(t = 10.dp))
            val btns = a.hbox()
            fun b(icon: String, t: String, color: Int, go: () -> Unit) = a.hbox().apply {
                gravity = android.view.Gravity.CENTER; setPadding(10.dp, 11.dp, 10.dp, 11.dp); background = ripple(round(Pal.bg, 14f), 14f)
                addView(android.widget.ImageView(a).apply { setImageDrawable(Ic(icon, color)) }, lp(18.dp, 18.dp).m(r = 6.dp))
                addView(FitTitle(a, t, 13.5f).apply { setTextColor(color); typeface = android.graphics.Typeface.DEFAULT_BOLD })
                setOnClickListener { go() }; press()
            }
            var dlg: Dlg? = null
            btns.addView(b("pin", L.t("Abrir en el mapa", "Open in maps"), Pal.text) { openMap(a, lat, lon) }, lp(0, WRAP, 1f).m(r = 4.dp))
            btns.addView(b("hidden", L.t("Quitar ubicación", "Remove location"), Pal.danger) {
                Dlg(a).title(L.t("¿Quitar la ubicación?", "Remove the location?"))
                    .message(L.t("Se borra de esta foto el lugar donde se tomó, para que nadie lo vea si la compartes. La foto no cambia.", "The place where it was taken is removed from this photo, so nobody sees it if you share it. The photo itself doesn't change."))
                    .btn(L.t("Cancelar", "Cancel"), Pal.sub)
                    .btn(L.t("Quitar", "Remove"), Pal.danger) {
                        if (PhotoInfo.removeLocation(f)) { Ops.scan(a, listOf(f)); a.toast(L.t("Ubicación quitada", "Location removed")); dlg?.dismiss(); changed() }
                        else a.toast(L.t("No se pudo cambiar esta foto", "Couldn't change this photo"))
                    }.show()
            }, lp(0, WRAP, 1f).m(l = 4.dp))
            col.addView(btns, lp(MATCH, WRAP).m(t = 8.dp))
            Ops.io.execute {
                val name = try {
                    @Suppress("DEPRECATION") android.location.Geocoder(a, if (L.es) Locale("es") else Locale.US).getFromLocation(lat, lon, 1)?.firstOrNull()?.let { ad ->
                        listOfNotNull(ad.thoroughfare?.let { t -> listOfNotNull(t, ad.subThoroughfare).joinToString(" ") }, ad.locality ?: ad.subAdminArea, ad.adminArea, ad.countryName).distinct().joinToString(", ")
                    }
                } catch (_: Exception) { null }
                val bm = try { tiles(lat, lon, 15) } catch (_: Exception) { null }
                Ops.main.post {
                    place.text = name ?: L.t("Lugar de la foto", "Photo location")
                    if (bm != null) { img.setImageBitmap(bm); wait.visibility = android.view.View.GONE; img.alpha = 0f; img.animate().alpha(1f).setDuration(250).start() }
                    else wait.text = L.t("Sin internet para el mapa. Toca para abrirlo en otra app.", "No internet for the map. Tap to open it in another app.")
                }
            }
            val d = Dlg(a).title(L.t("Detalles de la foto", "Photo details")).scrollable(col).btn(L.t("Cerrar", "Close"))
            dlg = d; d.show(); return
        }
        Dlg(a).title(L.t("Detalles de la foto", "Photo details")).scrollable(col).btn(L.t("Cerrar", "Close")).show()
    }

    fun openMap(a: android.app.Activity, lat: Double, lon: Double) {
        val u = android.net.Uri.parse(String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f", lat, lon, lat, lon))
        try { a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, u)) }
        catch (_: Exception) { try { a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(String.format(Locale.US, "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=16/%.6f/%.6f", lat, lon, lat, lon)))) } catch (_: Exception) {} }
    }

    /** Arma un mapa pequeño con los cuadritos de OpenStreetMap y un punto donde se tomó la foto */
    fun tiles(lat: Double, lon: Double, z: Int): android.graphics.Bitmap {
        val n = 1 shl z
        val xf = (lon + 180.0) / 360.0 * n
        val latR = Math.toRadians(lat)
        val yf = (1 - Math.log(Math.tan(latR) + 1 / Math.cos(latR)) / Math.PI) / 2 * n
        val W = 768; val H = 400
        val out = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out); c.drawColor(0xFFE8E6E1.toInt())
        val cx = xf * 256; val cy = yf * 256           // punto en píxeles del mundo
        val left = cx - W / 2; val top = cy - H / 2
        var got = 0
        for (tx in Math.floor(left / 256).toInt()..Math.floor((left + W) / 256).toInt())
            for (ty in Math.floor(top / 256).toInt()..Math.floor((top + H) / 256).toInt()) {
                if (ty < 0 || ty >= n) continue
                val x = ((tx % n) + n) % n
                val conn = java.net.URL("https://tile.openstreetmap.org/$z/$x/$ty.png").openConnection() as java.net.HttpURLConnection
                conn.setRequestProperty("User-Agent", "BestFiles/1.0 (Android file manager)")
                conn.connectTimeout = 6000; conn.readTimeout = 8000
                val bm = try { conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) } } finally { conn.disconnect() } ?: continue
                c.drawBitmap(bm, (tx * 256 - left).toFloat(), (ty * 256 - top).toFloat(), null); got++
            }
        if (got == 0) throw java.io.IOException("no tiles")
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.color = 0x553D7BFF; c.drawCircle(W / 2f, H / 2f, 34f, p)
        p.color = android.graphics.Color.WHITE; c.drawCircle(W / 2f, H / 2f, 15f, p)
        p.color = 0xFF3D7BFF.toInt(); c.drawCircle(W / 2f, H / 2f, 10f, p)
        return out
    }
}
