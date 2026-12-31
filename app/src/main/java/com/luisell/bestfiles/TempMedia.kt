package com.luisell.bestfiles

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Archivos temporales: al tomar una captura, grabar la pantalla, o tomar una foto o video con la cámara,
 * sale un panel que pregunta cuánto tiempo guardarlo. Cuando se cumple, se borra solo.
 */
object TempMedia {
    enum class Type(val key: String, val icon: String, val color: Int) {
        SHOT("shot", "image", 0xFF3D7BFF.toInt()), REC("rec", "record", 0xFFE5484D.toInt()),
        PHOTO("photo", "image", 0xFF22B07D.toInt()), VIDEO("video", "video", 0xFFF97316.toInt()), WA("wa", "download", 0xFF25D366.toInt());
        val title get() = when (this) { SHOT -> L.t("Captura de pantalla", "Screenshot"); REC -> L.t("Grabación de pantalla", "Screen recording"); PHOTO -> L.t("Foto de la cámara", "Camera photo"); VIDEO -> L.t("Video de la cámara", "Camera video"); WA -> L.t("Guardado de WhatsApp", "Saved from WhatsApp") }
        var on: Boolean get() = Prefs.sp.getBoolean("tmp_$key", true); set(v) { Prefs.sp.edit().putBoolean("tmp_$key", v).apply() }
    }

    class Item(val path: String, val until: Long, val type: String, val orig: String = "") {
        fun json(): JSONObject = JSONObject().put("p", path).put("u", until).put("t", type).put("o", orig)
        companion object { fun of(j: JSONObject) = Item(j.optString("p"), j.optLong("u"), j.optString("t"), j.optString("o")) }
    }

    /** Opciones de tiempo (minutos). 0 = guardar para siempre */
    val times = listOf(1 to "1 min", 5 to "5 min", 10 to "10 min", 30 to "30 min", 60 to L.t("1 hora", "1 hour"), 60 * 24 to L.t("1 día", "1 day"), 60 * 24 * 7 to L.t("1 semana", "1 week"))

    var enabled: Boolean get() = Prefs.sp.getBoolean("tmp_on", false); set(v) { Prefs.sp.edit().putBoolean("tmp_on", v).apply() }
    var toTrash: Boolean get() = Prefs.sp.getBoolean("tmp_trash", true); set(v) { Prefs.sp.edit().putBoolean("tmp_trash", v).apply() }
    /** Mover los temporales a una carpeta que Google Fotos no respalda, para que no se suban a la nube */
    var noCloud: Boolean get() = Prefs.sp.getBoolean("tmp_nocloud", true); set(v) { Prefs.sp.edit().putBoolean("tmp_nocloud", v).apply() }
    fun tempDir(video: Boolean) = File(Storage.root, if (video) "Movies/Temporales" else "Pictures/Temporales")
    private fun isTemp(f: File) = f.parentFile?.name == "Temporales"

    /** De qué app es la captura, si el teléfono lo pone en el nombre (p. ej. Screenshot_20261217_205400_Instagram.jpg) */
    fun appOf(path: String): String? {
        val n = path.substringAfterLast('/').substringBeforeLast('.')
        val last = n.substringAfterLast('_', "").substringAfterLast('-')
        if (last.isEmpty() || last.all { it.isDigit() } || last.length < 3) return null
        // "com.instagram.android" -> "instagram"
        return last.lowercase().split('.').firstOrNull { it.isNotEmpty() && it !in setOf("com", "org", "net", "android", "app", "apps", "mobile", "lite") } ?: last.lowercase()
    }
    /** Apps que tapan los paneles flotantes de otras apps: ahí se pregunta con una notificación (que sí sale encima) */
    private val hiders: MutableSet<String> get() = HashSet(Prefs.sp.getStringSet("tmp_hiders", setOf("instagram")) ?: setOf("instagram"))
    fun hides(app: String?) = app != null && app in hiders
    fun learnHides(app: String?) { if (app != null) Prefs.sp.edit().putStringSet("tmp_hiders", hiders.apply { add(app) }).apply() }
    fun notiId(path: String) = 7900 + (path.hashCode() and 0xFF)

    fun classify(path: String, video: Boolean): Type? {
        val p = path.lowercase(); val n = p.substringAfterLast('/')
        val screen = p.contains("/screenshots/") || n.startsWith("screenshot") || n.startsWith("captura")
        val record = p.contains("screenrecord") || p.contains("screen_record") || p.contains("screen record") || p.contains("/screen recordings/") || n.startsWith("screen_recording") || n.startsWith("screenrecord") || n.startsWith("record_") && p.contains("screen") || (video && screen)
        val camera = p.contains("/dcim/camera/") || p.contains("/dcim/100andro/") || p.contains("/dcim/opencamera/")
        // lo que guardas desde WhatsApp (botón de bajar en un estado o en una foto/video). No cuenta lo que tú envías, stickers, fotos de perfil ni notas de voz.
        val wa = p.contains("/whatsapp") && listOf("/sent/", "/.statuses", "stickers", "profile photos", "wallpaper", "voice notes", "/whatsapp audio/", "/whatsapp documents/", "/databases/", "/backups/").none { p.contains(it) }
        return when {
            video && record -> Type.REC
            !video && screen -> Type.SHOT
            camera && video -> Type.VIDEO
            camera -> Type.PHOTO
            wa -> Type.WA
            else -> null
        }
    }

    // ---------- lista de temporales ----------
    fun all(): List<Item> = try { val a = JSONArray(Prefs.sp.getString("tmp_list", "[]")); (0 until a.length()).map { Item.of(a.getJSONObject(it)) } } catch (_: Exception) { emptyList() }
    @Synchronized private fun save(l: List<Item>) = Prefs.sp.edit().putString("tmp_list", JSONArray().apply { l.forEach { put(it.json()) } }.toString()).apply()

    @Synchronized fun keepFor(c: Context, path: String, minutes: Int, type: Type) {
        val old = all().firstOrNull { it.path == path }
        val rest = all().filter { it.path != path }
        if (minutes <= 0) { save(rest); schedule(c); return }
        var now = path; var orig = old?.orig ?: ""
        val f = File(path)
        // para que Google Fotos no lo suba: a la carpeta Temporales (se respalda solo la Cámara y las carpetas que tú activas)
        if (noCloud && type != Type.WA && f.exists() && !isTemp(f)) {
            val dir = tempDir(type == Type.REC || type == Type.VIDEO).apply { mkdirs() }
            val d = Ops.unique(dir, f.name)
            if (f.renameTo(d)) { d.setLastModified(f.lastModified()); orig = path; now = d.absolutePath; Ops.scan(c, listOf(f, d)) }
        }
        save(rest + Item(now, System.currentTimeMillis() + minutes * 60_000L, type.key, orig))
        schedule(c)
    }

    /** Guardar para siempre (si se había movido a Temporales, vuelve a su carpeta) */
    @Synchronized fun keepForever(c: Context, path: String) {
        val it = all().firstOrNull { it.path == path }
        save(all().filter { it.path != path })
        val f = File(path)
        if (it != null && it.orig.isNotEmpty() && f.exists() && isTemp(f)) {
            val back = File(it.orig).parentFile?.apply { mkdirs() }
            if (back != null) { val d = Ops.unique(back, File(it.orig).name); if (f.renameTo(d)) { d.setLastModified(f.lastModified()); Ops.scan(c, listOf(f, d)) } }
        }
        schedule(c)
    }

    /** Borra lo que ya se venció y programa la próxima alarma */
    @Synchronized fun expire(c: Context) {
        val now = System.currentTimeMillis()
        val (due, rest) = all().partition { it.until <= now + 1500 }
        save(rest.filter { File(it.path).exists() })
        val files = due.map { File(it.path) }.filter { it.exists() }
        if (files.isNotEmpty()) {
            try { if (toTrash) History.addTrash(Trash.put(files, Job()), L.t("Temporales vencidos", "Expired temporary files")) else files.forEach { it.delete() } } catch (_: Exception) {}
            Ops.scan(c, files)
        }
        schedule(c)
    }

    fun deleteNow(c: Context, path: String) {
        val f = File(path)
        synchronized(this) { save(all().filter { it.path != path }) }
        if (f.exists()) { try { if (toTrash) Trash.put(listOf(f), Job()) else f.delete() } catch (_: Exception) {}; Ops.scan(c, listOf(f)) }
        schedule(c)
    }

    fun schedule(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(c, 41, Intent(c, TempReceiver::class.java).setAction("expire"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val next = all().minOfOrNull { it.until }
        if (next == null) { am.cancel(pi); return }
        try { if (Timers.canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi) } catch (_: Exception) { am.set(AlarmManager.RTC_WAKEUP, next, pi) }
    }

    fun canOverlay(c: Context) = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c)

    fun start(c: Context) {
        if (!enabled && !Sorter.on && !DlNotify.on && !FastDl.catchOn) return
        val i = Intent(c, MediaWatchService::class.java)
        try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (_: Exception) {}
    }
    fun stop(c: Context) { try { c.stopService(Intent(c, MediaWatchService::class.java)) } catch (_: Exception) {} }

    fun left(until: Long): String {
        val s = ((until - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
        return when { s >= 86400 -> "${s / 86400} " + L.t(if (s >= 172800) "días" else "día", if (s >= 172800) "days" else "day") + (if (s % 86400 >= 3600) " ${(s % 86400) / 3600} h" else "")
            s >= 3600 -> "${s / 3600} h ${(s % 3600) / 60} min"; s >= 60 -> "${s / 60} min ${s % 60} s"; else -> "$s s" }
    }
}

/** Alarmas (vencimientos) y encender la vigilancia al prender el teléfono */
class TempReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Prefs.init(c.applicationContext); L.update(); History.init(c.applicationContext)
        when (i.action) {
            "storage" -> { val p = goAsync(); Thread { try { Prefs.init(c.applicationContext); StorageAlert.check(c); Trash.remind(c); Trash.purgeOld() } finally { p.finish() } }.start() }
            "expire" -> { val p = goAsync(); Thread { try { TempMedia.expire(c) } finally { p.finish() } }.start() }
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.MY_PACKAGE_REPLACED" -> { TempMedia.schedule(c); TempMedia.start(c); StorageAlert.schedule(c) }
            "keep" -> { val path = i.getStringExtra("path") ?: return
                TempMedia.keepFor(c, path, i.getIntExtra("min", 0), TempMedia.Type.values().firstOrNull { it.key == i.getStringExtra("type") } ?: TempMedia.Type.SHOT)
                (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(i.getIntExtra("noti", 0))
                // si contestaste aquí, el panel no se vio en esa app: la próxima vez se pregunta directo con la notificación
                if (i.getBooleanExtra("late", false)) TempMedia.learnHides(TempMedia.appOf(path))
                MediaWatchService.inst?.answered(path) }
        }
    }
}

/** Vigila las fotos y videos nuevos (con un aviso fijo pequeño, como pide Android) */
class MediaWatchService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var since = 0L
    private val seen = LinkedHashSet<Long>()
    private var panel: View? = null
    private val queue = ArrayDeque<Pair<File, TempMedia.Type>>()
    private var panelPath = ""
    companion object { @Volatile var inst: MediaWatchService? = null }
    /** Se contestó desde la notificación: se quita el panel si sigue puesto */
    fun answered(path: String) = h.post { if (panelPath == path) { val p = panel; panel = null; panelPath = ""; try { if (p != null) (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(p) } catch (_: Exception) {}; showNext() } }
    private val observer = object : ContentObserver(h) { override fun onChange(selfChange: Boolean) { h.removeCallbacks(check); h.postDelayed(check, 900) } }
    private val check = Runnable { Thread { if (TempMedia.enabled) scan() }.start() }
    // descargas: se espera un poco a que el archivo termine de bajar
    private val sortCheck = Runnable { Thread { try { val moved = Sorter.auto(this); if (DlNotify.on) DlNotify.check(this, moved) } catch (_: Exception) {} }.start() }
    // Descarga rápida: ver lo que empieza a bajar Chrome
    private val chromeSeen = HashSet<Long>()
    private val chromeCheck = Runnable { Thread { try { FastDlCatch.check(this, chromeSeen) } catch (_: Exception) {} }.start() }
    private val chromeObs = object : ContentObserver(h) { override fun onChange(selfChange: Boolean) { h.removeCallbacks(chromeCheck); h.postDelayed(chromeCheck, 700) } }
    private val filesObserver = object : ContentObserver(h) { override fun onChange(selfChange: Boolean) { h.removeCallbacks(sortCheck); h.postDelayed(sortCheck, 5000) } }
    @Suppress("DEPRECATION")
    private val dlWatcher by lazy { object : android.os.FileObserver(Sorter.downloads.absolutePath, CLOSE_WRITE or MOVED_TO) { override fun onEvent(event: Int, path: String?) { h.removeCallbacks(sortCheck); h.postDelayed(sortCheck, 5000) } } }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        inst = this
        Prefs.init(applicationContext); L.update(); Pal.update(this); History.init(applicationContext)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("watch", L.t("Archivos temporales", "Temporary files"), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("temp", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "watch") else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(R.drawable.ic_note).setContentTitle(when {
                TempMedia.enabled && Sorter.on -> L.t("Atento a capturas, fotos y descargas", "Watching screenshots, photos and downloads")
                Sorter.on -> L.t("Ordenando tus descargas", "Sorting your downloads")
                !TempMedia.enabled && !DlNotify.on && FastDl.catchOn -> L.t("Atento a lo que baja Chrome", "Watching Chrome downloads")
                !TempMedia.enabled -> L.t("Atento a tus descargas", "Watching your downloads")
                else -> L.t("Atento a capturas, fotos y videos", "Watching screenshots, photos and videos") })
            .setContentText(if (TempMedia.enabled) L.t("Te pregunta cuánto tiempo guardarlos", "Asks how long to keep them") else if (Sorter.on) L.t("Cada descarga va a su carpeta", "Each download goes to its folder") else L.t("Te avisa cuando termina cada descarga", "Tells you when each download finishes")).setContentIntent(open).setOngoing(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(7801, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(7801, n)
        } catch (_: Exception) { stopSelf(); return }
        since = System.currentTimeMillis() / 1000 - 5
        contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        if (FastDl.catchOn && Build.VERSION.SDK_INT >= 29) {
            try { contentResolver.registerContentObserver(MediaStore.Downloads.EXTERNAL_CONTENT_URI, true, chromeObs); h.postDelayed(chromeCheck, 2000) } catch (_: Exception) {}
            // por si el teléfono no avisa con las descargas que todavía no terminan: se mira cada 4 segundos
            h.postDelayed(object : Runnable { override fun run() { if (!FastDl.catchOn || inst !== this@MediaWatchService) return; h.post(chromeCheck); h.postDelayed(this, 4000) } }, 4000)
        }
        if (Sorter.on || DlNotify.on) {
            contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, filesObserver)
            try { dlWatcher.startWatching() } catch (_: Exception) {}
            h.postDelayed(sortCheck, 3000)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        try { contentResolver.unregisterContentObserver(observer); contentResolver.unregisterContentObserver(filesObserver); contentResolver.unregisterContentObserver(chromeObs) } catch (_: Exception) {}
        try { dlWatcher.stopWatching() } catch (_: Exception) {}
        hidePanel()
        if (inst === this) inst = null
        super.onDestroy()
    }

    /** Busca lo nuevo desde la última vez */
    @Synchronized private fun scan() {
        val found = ArrayList<Pair<File, TempMedia.Type>>()
        var retry = false
        for ((uri, video) in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI to false, MediaStore.Video.Media.EXTERNAL_CONTENT_URI to true)) {
            val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE)
            var sel = "${MediaStore.MediaColumns.DATE_ADDED} >= ?"
            if (Build.VERSION.SDK_INT >= 29) sel += " AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
            try {
                contentResolver.query(uri, proj, sel, arrayOf(since.toString()), "${MediaStore.MediaColumns.DATE_ADDED} ASC")?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0) * (if (video) -1 else 1)
                        if (!seen.add(id)) continue
                        val p = c.getString(1) ?: continue
                        if (c.getLong(3) <= 0 && File(p).length() <= 0) { seen.remove(id); retry = true; continue }    // todavía se está guardando: se mira otra vez en un momento
                        if (p.contains("/.") || p.contains(" (720p)") || p.contains("(reducida)") || p.contains("/Temporales/")) continue
                        val t = TempMedia.classify(p, video) ?: continue
                        // para poder revisar en Ajustes si de verdad se vio
                        Prefs.sp.edit().putString("tmp_last", p).putLong("tmp_last_t", System.currentTimeMillis()).apply()
                        if (t.on) found.add(File(p) to t)
                    }
                }
            } catch (_: Exception) {}
        }
        while (seen.size > 500) seen.remove(seen.first())
        if (retry) { h.removeCallbacks(check); h.postDelayed(check, 2500) }
        // si llegan muchas de WhatsApp de golpe es la descarga automática de un chat, no algo que tú guardaste: no se pregunta
        if (found.count { it.second == TempMedia.Type.WA } >= 3) found.removeAll { it.second == TempMedia.Type.WA }
        if (found.isNotEmpty()) h.post { found.forEach { queue.add(it) }; if (panel == null) showNext() }
    }

    private fun showNext() {
        val (f, t) = queue.removeFirstOrNull() ?: return
        if (!f.exists()) { showNext(); return }
        if (!TempMedia.canOverlay(this)) { notifyAsk(f, t); showNext(); return }
        // apps que tapan el panel (p. ej. Instagram): notificación ahora, y el panel espera a que salgas de esa app
        if (TempMedia.hides(TempMedia.appOf(f.absolutePath))) { notifyAsk(f, t); showPanel(f, t, wait = true); return }
        showPanel(f, t)
    }

    /** Si no hay permiso para el panel, pregunta con una notificación */
    private fun notifyAsk(f: File, t: TempMedia.Type, late: Boolean = false) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("tempask", L.t("¿Cuánto tiempo guardarlo?", "How long to keep it?"), NotificationManager.IMPORTANCE_HIGH))
        val id = TempMedia.notiId(f.absolutePath)
        fun act(min: Int, label: String) = Notification.Action.Builder(null, label, PendingIntent.getBroadcast(this, id * 10 + min.coerceAtMost(9), Intent(this, TempReceiver::class.java).setAction("keep")
            .putExtra("path", f.absolutePath).putExtra("min", min).putExtra("type", t.key).putExtra("noti", id).putExtra("late", late), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "tempask") else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(R.drawable.ic_note).setContentTitle(t.title + ": " + (if (t == TempMedia.Type.VIDEO) L.t("¿cuánto tiempo lo guardo?", "how long should I keep it?") else L.t("¿cuánto tiempo la guardo?", "how long should I keep it?"))).setContentText(f.name).setAutoCancel(true)
            .addAction(act(10, "10 min")).addAction(act(60, L.t("1 hora", "1 hour"))).addAction(act(60 * 24, L.t("1 día", "1 day"))).build()
        try { nm.notify(id, n) } catch (_: Exception) {}
    }

    private fun hidePanel() { panel?.let { try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Exception) {} }; panel = null }

    /** El panel que sale encima de todo */
    private fun showPanel(f: File, t: TempMedia.Type, wait: Boolean = false) {
        Pal.update(this)
        var touched = false
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val c = this
        val card = vbox().apply { background = round(Pal.card, 26f); setPadding(18.dp, 16.dp, 18.dp, 14.dp); elevation = 16f.dp }
        val top = hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        val th = FrameLayout(c).apply { background = round(0xFF111318.toInt(), 14f); clipToOutline = true; outlineProvider = RoundOutline(14f.dp) }
        val iv = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        th.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
        val kind = if (t == TempMedia.Type.REC || t == TempMedia.Type.VIDEO || (t == TempMedia.Type.WA && kindOf(f.name, false) == Kind.VIDEO)) Kind.VIDEO else Kind.IMAGE
        Thumbs.load(iv, f, kind, 200) {}
        if (kind == Kind.VIDEO) th.addView(ImageView(c).apply { setImageDrawable(Ic("play", Color.WHITE, 2.4f)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
        top.addView(th, lp(58.dp, 58.dp).m(r = 14.dp))
        val tc = vbox()
        tc.addView(label(t.title, 16f, Pal.text, true, 1))
        tc.addView(label(if (kind == Kind.VIDEO) L.t("¿Cuánto tiempo lo guardo?", "How long should I keep it?") else L.t("¿Cuánto tiempo la guardo?", "How long should I keep it?"), 13.5f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 2.dp))
        top.addView(tc, lp(0, WRAP, 1f))
        val close = ImageView(c).apply { setImageDrawable(Ic("close", Pal.sub, 2f)); setPadding(8.dp, 8.dp, 8.dp, 8.dp); background = ripple(null, 18f) }
        top.addView(close, lp(38.dp, 38.dp))
        card.addView(top, lp(MATCH, WRAP))
        // barrita que muestra cuánto falta para que el panel se cierre solo
        val bar = View(c).apply { background = round(Pal.accent, 2f); pivotX = 0f }
        card.addView(bar, lp(MATCH, 3.dp).m(t = 12.dp))
        val chips = FlowBox(c)
        val result = label("", 14f, Pal.accent, true).apply { visibility = View.GONE; gravity = Gravity.CENTER }
        fun done(msg: String) {
            touched = true
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(TempMedia.notiId(f.absolutePath))
            chips.visibility = View.GONE; bar.animate().cancel(); bar.visibility = View.GONE
            result.text = msg; result.visibility = View.VISIBLE; result.alpha = 0f; result.animate().alpha(1f).setDuration(200).start()
            card.postDelayed({ dismiss(card) }, 1300)
        }
        for ((m, name) in TempMedia.times) chips.addView(label(name, 14f, Pal.text, true).apply {
            setPadding(15.dp, 9.dp, 15.dp, 9.dp); background = ripple(round(Pal.bg, 16f), 16f)
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); TempMedia.keepFor(c, f.absolutePath, m, t); done(L.t("Se borra en ", "Deleted in ") + name) }
        })
        chips.addView(label(L.t("Siempre", "Forever"), 14f, Color.WHITE, true).apply {
            setPadding(15.dp, 9.dp, 15.dp, 9.dp); background = ripple(round(0xFF22B07D.toInt(), 16f), 16f)
            setOnClickListener { TempMedia.keepForever(c, f.absolutePath); done(L.t("Se guarda para siempre", "Kept forever")) }
        })
        chips.addView(label(L.t("Borrar ya", "Delete now"), 14f, Color.WHITE, true).apply {
            setPadding(15.dp, 9.dp, 15.dp, 9.dp); background = ripple(round(Pal.danger, 16f), 16f)
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); Thread { TempMedia.deleteNow(c, f.absolutePath) }.start(); done(L.t("Borrado", "Deleted") + if (TempMedia.toTrash) L.t(" (está en la papelera)", " (it's in the trash)") else "") }
        })
        card.addView(chips, lp(MATCH, WRAP).m(t = 12.dp))
        if (t == TempMedia.Type.WA) card.addView(label(L.t("No preguntar por WhatsApp", "Don't ask for WhatsApp"), 13f, Pal.sub).apply {
            setPadding(6.dp, 8.dp, 6.dp, 2.dp); paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            setOnClickListener { TempMedia.Type.WA.on = false; queue.removeAll { it.second == TempMedia.Type.WA }; done(L.t("Ya no preguntaré por WhatsApp", "I won't ask for WhatsApp anymore")) }
        }, lp(WRAP, WRAP).m(t = 4.dp))
        card.addView(result, lp(MATCH, WRAP).m(t = 12.dp, b = 4.dp))
        close.setOnClickListener { touched = true; dismiss(card) }

        val root = FrameLayout(c).apply { setPadding(12.dp, 0, 12.dp, 18.dp) }
        root.addView(card, FrameLayout.LayoutParams(MATCH, WRAP))
        // deslizar hacia abajo para cerrar
        var y0 = 0f
        card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; touched = true }
                MotionEvent.ACTION_MOVE -> v.translationY = (e.rawY - y0).coerceAtLeast(0f)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (v.translationY > 70.dp) dismiss(card) else v.animate().translationY(0f).setDuration(150).start()
            }
            true
        }
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val p = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM }
        try { wm.addView(root, p); panel = root; panelPath = f.absolutePath } catch (_: Exception) { notifyAsk(f, t); showNext(); return }
        card.translationY = 300f.dp; card.alpha = 0f
        card.animate().translationY(0f).alpha(1f).setDuration(320).setInterpolator(DecelerateInterpolator(2f)).start()
        // si no eliges nada en 15 segundos, se guarda normal (no se borra)
        // si no lo tocas, puede ser que la app de enfrente (p. ej. Instagram) haya tapado el panel: queda la pregunta en una notificación
        // la barrita solo muestra el tiempo; el cierre lo decide un temporizador (así funciona aunque el teléfono tenga las animaciones apagadas)
        val wait0 = if (wait) 10 * 60_000L else 15_000L
        bar.animate().scaleX(0f).setDuration(wait0).setInterpolator(null).start()
        h.postDelayed({
            if (panel === root && chips.visibility == View.VISIBLE) {
                if (!wait && !touched && f.exists() && TempMedia.all().none { it.path == f.absolutePath }) notifyAsk(f, t, late = true)
                dismiss(card)
            }
        }, wait0)
    }

    private fun dismiss(card: View) {
        val root = panel ?: return
        card.animate().translationY(card.height + 40f.dp).alpha(0f).setDuration(220).withEndAction {
            try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(root) } catch (_: Exception) {}
            if (panel === root) { panel = null; panelPath = "" }
            showNext()
        }.start()
    }
}

// =================== PANTALLA: ARCHIVOS TEMPORALES ===================
class TempScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 40.dp) }
    private val perms = a.vbox()
    private val listBox = a.vbox()
    private val ticks = ArrayList<Pair<TextView, Long>>()
    private val tick = object : Runnable { override fun run() { ticks.forEach { (t, u) -> t.text = L.t("Se borra en ", "Deleted in ") + TempMedia.left(u) }; if (ticks.any { it.second <= System.currentTimeMillis() }) view.postDelayed({ paintList() }, 2500); view.postDelayed(this, 1000) } }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Archivos temporales", "Temporary files"), 20f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        // encender
        val main = a.hbox().apply { background = round(Pal.card, 20f); setPadding(18.dp, 16.dp, 12.dp, 16.dp) }
        val mt = a.vbox()
        mt.addView(a.label(L.t("Preguntar cuánto tiempo guardar", "Ask how long to keep"), 16f, Pal.text, true), lp(MATCH, WRAP))
        mt.addView(a.label(L.t("Al tomar una captura, grabar la pantalla o usar la cámara, sale un panel para elegir: 5 min, 1 hora, 1 día... y luego se borra solo.", "When you take a screenshot, record the screen or use the camera, a panel lets you choose: 5 min, 1 hour, 1 day... then it deletes itself."), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 3.dp))
        main.addView(mt, lp(0, WRAP, 1f))
        main.addView(sw(TempMedia.enabled) { on ->
            TempMedia.enabled = on
            if (on) { askPerms(); TempMedia.stop(a); TempMedia.start(a) } else { TempMedia.stop(a); TempMedia.start(a) }
            paintPerms()
        })
        col.addView(main, lp(MATCH, WRAP).m(t = 4.dp))
        col.addView(perms, lp(MATCH, WRAP))
        // la última captura o foto que la app vio (para saber si la detecta en cada app)
        val lastP = Prefs.sp.getString("tmp_last", "") ?: ""
        if (lastP.isNotEmpty()) {
            val ago = (System.currentTimeMillis() - Prefs.sp.getLong("tmp_last_t", 0)) / 60_000
            col.addView(a.label(L.t("Lo último que vi: ", "Last one I saw: ") + lastP.substringAfterLast('/') + "  ·  " +
                (if (ago < 1) L.t("hace un momento", "just now") else if (ago < 60) L.t("hace $ago min", "$ago min ago") else L.t("hace ${ago / 60} h", "${ago / 60} h ago")), 12.5f, Pal.sub).apply { setPadding(6.dp, 10.dp, 6.dp, 0) }, lp(MATCH, WRAP))
        }

        // qué tipos
        col.addView(sec(L.t("Preguntar por", "Ask for")))
        val types = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        for (t in TempMedia.Type.values()) {
            val r = a.hbox().apply { setPadding(12.dp, 8.dp, 10.dp, 8.dp) }
            val ic = FrameLayout(a).apply { background = round(t.color and 0x00FFFFFF or 0x24000000, 12f) }
            ic.addView(ImageView(a).apply { setImageDrawable(Ic(t.icon, t.color)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
            r.addView(ic, lp(38.dp, 38.dp).m(r = 12.dp))
            val tcol = a.vbox(); tcol.addView(a.label(t.title, 15f, Pal.text))
            if (t == TempMedia.Type.WA) tcol.addView(a.label(L.t("Cuando tocas el botón de bajar en un estado, foto o video. Si tienes la descarga automática de WhatsApp encendida, también puede preguntar por fotos que te llegan.", "When you tap the download button on a status, photo or video. If WhatsApp auto-download is on, it may also ask about photos you receive."), 12f, Pal.sub), lp(MATCH, WRAP).m(t = 2.dp))
            r.addView(tcol, lp(0, WRAP, 1f))
            r.addView(sw(t.on) { t.on = it })
            types.addView(r, lp(MATCH, WRAP))
        }
        val nr = a.hbox().apply { setPadding(12.dp, 10.dp, 10.dp, 10.dp) }
        val nt = a.vbox()
        nt.addView(a.label(L.t("Que no se suban a Google Fotos", "Keep them out of Google Photos"), 15f, Pal.text))
        nt.addView(a.label(L.t("Al elegir un tiempo, el archivo pasa a la carpeta Temporales, que Google Fotos no respalda. Si tocas Guardar, vuelve a su carpeta.", "When you pick a time, the file moves to the Temporales folder, which Google Photos doesn't back up. If you tap Keep, it goes back to its folder."), 12f, Pal.sub), lp(MATCH, WRAP).m(t = 2.dp))
        nr.addView(nt, lp(0, WRAP, 1f)); nr.addView(sw(TempMedia.noCloud) { TempMedia.noCloud = it })
        types.addView(nr, lp(MATCH, WRAP))
        val tr = a.hbox().apply { setPadding(12.dp, 10.dp, 10.dp, 10.dp) }
        val tt = a.vbox()
        tt.addView(a.label(L.t("Mandar a la papelera", "Send to trash"), 15f, Pal.text))
        tt.addView(a.label(L.t("Al vencerse, van a la papelera por 30 días, por si te arrepientes", "When time is up, they go to the trash for 30 days, in case you change your mind"), 12f, Pal.sub), lp(MATCH, WRAP).m(t = 2.dp))
        tr.addView(tt, lp(0, WRAP, 1f)); tr.addView(sw(TempMedia.toTrash) { TempMedia.toTrash = it })
        types.addView(tr, lp(MATCH, WRAP))
        col.addView(types, lp(MATCH, WRAP))

        col.addView(sec(L.t("Se van a borrar", "Will be deleted")))
        col.addView(listBox, lp(MATCH, WRAP))
        paintPerms(); paintList()
        for (i in 0 until col.childCount) col.getChildAt(i).popIn(40L * i, 16f)
        view.post(tick)
    }

    private fun sec(t: String) = a.label(t, 14.5f, Pal.text, true).apply { layoutParams = lp(MATCH, WRAP).m(t = 22.dp, b = 10.dp) }

    private fun sw(on: Boolean, cb: (Boolean) -> Unit) = android.widget.Switch(a).apply {
        isChecked = on
        thumbTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, if (Pal.dark) 0xFFB0B6C2.toInt() else Color.WHITE))
        trackTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accentSoft or 0x66000000, Pal.line))
        setOnCheckedChangeListener { _, c -> cb(c) }
    }

    private fun askPerms() {
        if (!TempMedia.canOverlay(a)) Dlg(a).title(L.t("Permitir el panel", "Allow the panel"))
            .message(L.t("Para que el panel salga encima de la cámara o de cualquier app, activa \"Mostrar sobre otras apps\" para Best Files.", "For the panel to show over the camera or any app, turn on \"Display over other apps\" for Best Files."))
            .btn(L.t("Ahora no", "Not now"), Pal.sub)
            .btn(L.t("Permitir", "Allow")) { try { a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName))) } catch (_: Exception) {} }.show()
        if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 81)
    }

    private fun paintPerms() {
        perms.removeAllViews()
        if (!TempMedia.enabled) return
        fun row(ok: Boolean, t: String, fix: () -> Unit) {
            if (ok) return
            perms.addView(a.hbox().apply {
                background = ripple(round(0x1AF59E0B, 16f), 16f); setPadding(14.dp, 12.dp, 14.dp, 12.dp)
                addView(ImageView(a).apply { setImageDrawable(Ic("info", 0xFFF59E0B.toInt())) }, lp(20.dp, 20.dp).m(r = 10.dp))
                addView(a.label(t, 13f, Pal.text), lp(0, WRAP, 1f))
                addView(a.label(L.t("Arreglar", "Fix"), 13.5f, Pal.accent, true))
                setOnClickListener { fix() }
            }, lp(MATCH, WRAP).m(t = 8.dp))
        }
        row(TempMedia.canOverlay(a), L.t("Falta permiso para mostrar el panel encima de otras apps", "Missing permission to show the panel over other apps")) { try { a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + a.packageName))) } catch (_: Exception) {} }
        row(Timers.canExact(a), L.t("Para que se borre a la hora exacta, permite \"Alarmas y recordatorios\"", "To delete at the exact time, allow \"Alarms & reminders\"")) { Timers.askExact(a) {} }
        val nm = a.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        row(nm.areNotificationsEnabled(), L.t("Las notificaciones de Best Files están apagadas. En apps como Instagram se pregunta con una notificación.", "Best Files notifications are off. In apps like Instagram it asks with a notification.")) {
            try { a.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.packageName)) } catch (_: Exception) {}
        }
    }

    private fun paintList() {
        listBox.removeAllViews(); ticks.clear()
        val l = TempMedia.all().filter { File(it.path).exists() }.sortedBy { it.until }
        if (l.isEmpty()) { listBox.addView(a.label(L.t("Nada por ahora. Lo que elijas guardar por un tiempo aparece aquí.", "Nothing for now. What you choose to keep for a while shows up here."), 13.5f, Pal.sub).apply { background = round(Pal.card, 18f); setPadding(16.dp, 16.dp, 16.dp, 16.dp) }, lp(MATCH, WRAP)); return }
        for (it in l) {
            val f = File(it.path)
            val r = a.hbox().apply { background = ripple(round(Pal.card, 18f), 18f); setPadding(10.dp, 10.dp, 8.dp, 10.dp); gravity = Gravity.CENTER_VERTICAL }
            val th = FrameLayout(a).apply { background = round(0xFF111318.toInt(), 12f); clipToOutline = true; outlineProvider = RoundOutline(12f.dp) }
            val iv = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            th.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            Thumbs.load(iv, f, kindOf(f.name, false), 160) {}
            r.addView(th, lp(52.dp, 52.dp).m(r = 12.dp))
            val c = a.vbox()
            c.addView(a.label(f.name, 14f, Pal.text, true, 1), lp(MATCH, WRAP))
            val lt = a.label("", 12.5f, Pal.danger, lines = 1); ticks.add(lt to it.until)
            c.addView(lt, lp(MATCH, WRAP).m(t = 2.dp))
            r.addView(c, lp(0, WRAP, 1f))
            r.addView(a.label(L.t("Guardar", "Keep"), 13f, 0xFF22B07D.toInt(), true).apply { setPadding(10.dp, 8.dp, 10.dp, 8.dp); background = ripple(null, 12f); setOnClickListener { _ -> TempMedia.keepForever(a, it.path); paintList(); Snack.show(view, L.t("Se guarda para siempre", "Kept forever")) } })
            r.setOnClickListener { _ -> ViewerActivity.open(a, f) }
            r.setOnLongClickListener { v -> PopMenu.show(v, listOf(PopMenu.Item("trash", L.t("Borrar ya", "Delete now")) { Thread { TempMedia.deleteNow(a, it.path); Ops.main.post { paintList() } }.start() })); true }
            listBox.addView(r, lp(MATCH, WRAP).m(b = 8.dp))
        }
        ticks.forEach { (t, u) -> t.text = L.t("Se borra en ", "Deleted in ") + TempMedia.left(u) }
    }

    override fun resume() { paintPerms(); paintList() }
    override fun back(): Boolean { view.removeCallbacks(tick); return false }
}
