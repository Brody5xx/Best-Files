package com.luisell.bestfiles

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Environment
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.webkit.MimeTypeMap
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

// ---------- Ajustes guardados ----------
object Prefs {
    lateinit var sp: SharedPreferences
    fun init(c: Context) { sp = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE) }
    var theme: Int  // 0 = como el teléfono, 1 = claro, 2 = oscuro
        get() = sp.getInt("theme", 0); set(v) = sp.edit().putInt("theme", v).apply()
    var lang: Int   // 0 = como el teléfono, 1 = español, 2 = inglés
        get() = sp.getInt("lang", 0); set(v) = sp.edit().putInt("lang", v).apply()
    var hidden: Boolean
        get() = sp.getBoolean("hidden", false); set(v) = sp.edit().putBoolean("hidden", v).apply()
    var sortBy: Int // 0 nombre, 1 fecha, 2 tamaño, 3 tipo
        get() = sp.getInt("sortBy", 0); set(v) = sp.edit().putInt("sortBy", v).apply()
    var sortDesc: Boolean
        get() = sp.getBoolean("sortDesc", false); set(v) = sp.edit().putBoolean("sortDesc", v).apply()
    var accent: Int // color principal elegido
        get() = sp.getInt("accent", 0); set(v) = sp.edit().putInt("accent", v).apply()
    var grid: Boolean
        get() = sp.getBoolean("grid", false); set(v) = sp.edit().putBoolean("grid", v).apply()
}

// ---------- Idioma (español / inglés) ----------
object L {
    var es = true
    fun update() {
        es = when (Prefs.lang) { 1 -> true; 2 -> false; else -> Locale.getDefault().language == "es" }
    }
    fun t(es: String, en: String) = if (this.es) es else en
}

// ---------- Colores claro / oscuro ----------
object Pal {
    var dark = false
    fun update(c: Context) {
        dark = when (Prefs.theme) {
            1 -> false; 2 -> true
            else -> (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
    }
    val bg get() = if (dark) 0xFF0F1115.toInt() else 0xFFF4F6FA.toInt()
    val card get() = if (dark) 0xFF1A1D24.toInt() else 0xFFFFFFFF.toInt()
    val card2 get() = if (dark) 0xFF252935.toInt() else 0xFFECEFF5.toInt()
    val text get() = if (dark) 0xFFF2F4F8.toInt() else 0xFF15181E.toInt()
    val sub get() = if (dark) 0xFF9AA3B2.toInt() else 0xFF6B7280.toInt()
    val line get() = if (dark) 0xFF2A2F3A.toInt() else 0xFFE3E7EE.toInt()
    val ACCENTS = intArrayOf(0xFF3D7BFF.toInt(), 0xFF8B5CF6.toInt(), 0xFF10B981.toInt(), 0xFFF97316.toInt(), 0xFFEC4899.toInt(), 0xFF0EA5E9.toInt())
    private val SECOND = intArrayOf(0xFF6A3DF5.toInt(), 0xFFD946EF.toInt(), 0xFF0EA5E9.toInt(), 0xFFEF4444.toInt(), 0xFF8B5CF6.toInt(), 0xFF3D7BFF.toInt())
    val accent get() = ACCENTS[Prefs.accent.coerceIn(0, ACCENTS.size - 1)]
    val accent2 get() = SECOND[Prefs.accent.coerceIn(0, SECOND.size - 1)]
    val accentSoft get() = (accent and 0x00FFFFFF) or (if (dark) 0x33000000 else 0x1F000000)
    val ripple get() = if (dark) 0x33FFFFFF else 0x1F000000
    const val danger = 0xFFE5484D.toInt()
    const val ok = 0xFF22B07D.toInt()
}

// ---------- Tipos de archivo ----------
enum class Kind(val icon: String, val color: Int) {
    FOLDER("folder", 0xFFF5A524.toInt()),
    IMAGE("image", 0xFF22B07D.toInt()),
    VIDEO("video", 0xFFE5484D.toInt()),
    AUDIO("audio", 0xFF9B5CF6.toInt()),
    PDF("pdf", 0xFFE5484D.toInt()),
    DOC("doc", 0xFF3D7BFF.toInt()),
    TEXT("text", 0xFF64748B.toInt()),
    APK("apk", 0xFF16A34A.toInt()),
    ZIP("zip", 0xFFF97316.toInt()),
    BOOK("book", 0xFFD97706.toInt()),
    LOCKED("lock", 0xFF10B981.toInt()),
    OTHER("file", 0xFF8B95A5.toInt());
}

val TEXT_EXT = setOf("txt", "md", "json", "xml", "html", "htm", "css", "js", "kt", "java", "py", "csv", "log", "ini",
    "cfg", "conf", "yml", "yaml", "sh", "c", "cpp", "h", "ts", "sql", "gradle", "properties", "srt", "kts")
val DOC_EXT = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf")
val BOOK_EXT = setOf("epub", "mobi", "azw", "azw3", "fb2", "djvu", "cbz", "cbr")
val IMG_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
val VID_EXT = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v", "ts")
val AUD_EXT = setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "amr", "mid", "wma")
val ZIP_EXT = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")

fun extOf(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

fun kindOf(name: String, isDir: Boolean): Kind {
    if (isDir) return Kind.FOLDER
    val e = extOf(name)
    if (e == "bfenc") return Kind.LOCKED
    if (e in BOOK_EXT) return Kind.BOOK
    if (e == "pdf") return Kind.PDF
    if (e == "apk" || e == "apks" || e == "xapk") return Kind.APK
    if (e in ZIP_EXT) return Kind.ZIP
    if (e in DOC_EXT) return Kind.DOC
    if (e in TEXT_EXT) return Kind.TEXT
    if (e in IMG_EXT) return Kind.IMAGE
    if (e in VID_EXT) return Kind.VIDEO
    if (e in AUD_EXT) return Kind.AUDIO
    val m = mimeOf(name)
    return when {
        m.startsWith("image/") -> Kind.IMAGE
        m.startsWith("video/") -> Kind.VIDEO
        m.startsWith("audio/") -> Kind.AUDIO
        m.startsWith("text/") -> Kind.TEXT
        else -> Kind.OTHER
    }
}

fun mimeOf(name: String): String {
    val e = extOf(name)
    if (e == "apk") return "application/vnd.android.package-archive"
    if (e == "mkv") return "video/x-matroska"
    if (e == "opus") return "audio/ogg"
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(e) ?: when (e) {
        in TEXT_EXT -> "text/plain"
        in IMG_EXT -> "image/" + (if (e == "jpg") "jpeg" else e)
        in VID_EXT -> "video/" + (if (e == "mkv") "x-matroska" else e)
        in AUD_EXT -> "audio/" + (if (e == "mp3") "mpeg" else e)
        else -> "*/*"
    }
}

// Un archivo o carpeta en las listas
class FItem(
    val file: File,
    val name: String = file.name,
    val isDir: Boolean = file.isDirectory,
    val size: Long = if (isDir) 0 else file.length(),
    val modified: Long = file.lastModified(),
    var count: Int = -1,
    val extra: Any? = null,
) {
    val kind = kindOf(name, isDir)
    val path: String get() = file.absolutePath
}

// ---------- Almacenamiento ----------
object Storage {
    val root: File get() = Environment.getExternalStorageDirectory()
    /** Tarjetas SD u otras memorias (si hay) */
    fun others(c: Context): List<File> {
        val out = ArrayList<File>()
        for (d in c.getExternalFilesDirs(null)) {
            if (d == null) continue
            val p = d.absolutePath
            val i = p.indexOf("/Android/data")
            if (i <= 0) continue
            val r = File(p.substring(0, i))
            if (r.absolutePath != root.absolutePath && r.canRead()) out.add(r)
        }
        return out
    }
    fun label(f: File, c: Context): String {
        if (f.absolutePath == root.absolutePath) return L.t("Almacenamiento interno", "Internal storage")
        if (others(c).any { it.absolutePath == f.absolutePath }) return L.t("Tarjeta SD", "SD card")
        return f.name
    }
    fun rootOf(f: File, c: Context): File {
        val p = f.absolutePath
        for (r in listOf(root) + others(c)) if (p == r.absolutePath || p.startsWith(r.absolutePath + "/")) return r
        return File("/")
    }
}

// ---------- Ayudas de diseño ----------
val Int.dp: Int get() = (this * Resources.getSystem().displayMetrics.density + 0.5f).toInt()
val Float.dp: Float get() = this * Resources.getSystem().displayMetrics.density
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun round(color: Int, r: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
    setColor(color); cornerRadius = r.dp
    if (stroke > 0) setStroke(stroke, strokeColor)
}

fun ripple(bg: Drawable?, r: Float): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(Pal.ripple), bg, round(Color.WHITE, r))

fun Context.label(s: CharSequence, size: Float, color: Int = Pal.text, bold: Boolean = false, lines: Int = 0) =
    TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
        includeFontPadding = false
    }

fun Context.vbox() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.hbox() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
fun LinearLayout.LayoutParams.m(l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = apply { setMargins(l, t, r, b) }

/** Animación de "apretar" al tocar */
fun <T : View> T.press(scale: Float = 0.95f): T {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(3f)).start()
        }
        false
    }
    return this
}

fun Context.iconBtn(name: String, color: Int = Pal.text, size: Int = 44, pad: Int = 10, onClick: (View) -> Unit) =
    ImageView(this).apply {
        setImageDrawable(Ic(name, color))
        setPadding(pad.dp, pad.dp, pad.dp, pad.dp)
        background = RippleDrawable(ColorStateList.valueOf(Pal.ripple), null, null)
        layoutParams = lp(size.dp, size.dp)
        setOnClickListener { onClick(it) }
        press(0.85f)
    }

fun View.popIn(delay: Long = 0, dy: Float = 24f) {
    alpha = 0f; translationY = dy.dp
    animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(380)
        .setInterpolator(DecelerateInterpolator(2f)).start()
}

fun countUp(tv: TextView, to: Int, fmt: (Int) -> String) {
    ValueAnimator.ofInt(0, to).apply {
        duration = 700; interpolator = DecelerateInterpolator()
        addUpdateListener { tv.text = fmt(it.animatedValue as Int) }
        start()
    }
}

fun fmtSize(b: Long): String {
    if (b < 1024) return "$b B"
    val u = arrayOf("KB", "MB", "GB", "TB")
    var v = b / 1024.0; var i = 0
    while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
    return if (v >= 100) String.format(Locale.getDefault(), "%.0f %s", v, u[i])
    else String.format(Locale.getDefault(), "%.1f %s", v, u[i])
}

fun fmtDate(ms: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, if (L.es) Locale("es") else Locale.ENGLISH).format(Date(ms))

fun fmtItems(n: Int) = if (L.es) (if (n == 1) "1 elemento" else "$n elementos") else (if (n == 1) "1 item" else "$n items")

fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
