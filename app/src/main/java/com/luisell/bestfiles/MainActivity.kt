package com.luisell.bestfiles

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.io.File

abstract class Screen(val a: MainActivity) {
    abstract val view: View
    open fun back(): Boolean = false
    open fun resume() {}
}

class MainActivity : Activity() {
    lateinit var host: FrameLayout
    val stack = ArrayList<Screen>()
    var clip: List<File>? = null
    var clipCut = false
    private var waitingPerm = false
    private var firstResume = true

    companion object { var reopenSettings = false }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this); L.update(); Pal.update(this)
        paintBars()
        host = FrameLayout(this).apply { setBackgroundColor(Pal.bg) }
        setContentView(host)
        if (hasAccess()) start() else showWelcome()
    }

    @Suppress("DEPRECATION")
    fun paintBars() {
        window.statusBarColor = Pal.bg
        window.navigationBarColor = Pal.bg
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Pal.bg))
        var f = window.decorView.systemUiVisibility
        f = if (Pal.dark) f and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
        else f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.decorView.systemUiVisibility = f
    }

    fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun askAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            waitingPerm = true
            try { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (hasAccess()) start()
    }

    override fun onResume() {
        super.onResume()
        if (waitingPerm && hasAccess()) { waitingPerm = false; start(); return }
        if (firstResume) { firstResume = false; return }
        stack.lastOrNull()?.resume()
    }

    private fun start() {
        stack.clear(); host.removeAllViews()
        push(HomeScreen(this), false)
        if (reopenSettings) { reopenSettings = false; push(SettingsScreen(this), false) }
        Ops.io.execute { Trash.purgeOld() }
    }

    fun push(s: Screen, anim: Boolean = true) {
        val prev = stack.lastOrNull()
        stack.add(s)
        host.addView(s.view, FrameLayout.LayoutParams(MATCH, MATCH))
        if (!anim) { prev?.view?.visibility = View.GONE; return }
        val w = host.width.toFloat().coerceAtLeast(400f)
        s.view.translationX = w * 0.3f; s.view.alpha = 0f
        s.view.animate().translationX(0f).alpha(1f).setDuration(300).setInterpolator(DecelerateInterpolator(2.2f))
            .withEndAction { prev?.view?.visibility = View.GONE }.start()
        prev?.view?.animate()?.translationX(-w * 0.08f)?.setDuration(300)?.start()
    }

    fun pop() {
        if (stack.size < 2) return
        val s = stack.removeAt(stack.size - 1)
        val prev = stack.last()
        hideKeyboard()
        val w = host.width.toFloat()
        prev.view.visibility = View.VISIBLE
        prev.view.animate().translationX(0f).setDuration(280).setInterpolator(DecelerateInterpolator(2f)).start()
        s.view.animate().translationX(w * 0.3f).alpha(0f).setDuration(240).withEndAction { host.removeView(s.view) }.start()
        prev.resume()
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(host.windowToken, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val s = stack.lastOrNull()
        if (s != null && s.back()) return
        if (stack.size > 1) pop() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    fun restyle() { reopenSettings = true; Thumbs.clear(); recreate() }

    // ---------- Bienvenida: pedir permiso ----------
    private fun showWelcome() {
        host.removeAllViews()
        val col = vbox().apply { gravity = Gravity.CENTER; setPadding(32.dp, 0, 32.dp, 0) }
        val logo = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF4C8DFF.toInt(), 0xFF6A3DF5.toInt())).apply { cornerRadius = 32f.dp }
            elevation = 10f.dp
        }
        logo.addView(ImageView(this).apply { setImageDrawable(Ic("folderfill", Color.WHITE)) }, FrameLayout.LayoutParams(58.dp, 58.dp, Gravity.CENTER))
        col.addView(logo, lp(112.dp, 112.dp))
        col.addView(label("Best Files", 30f, Pal.text, true), lp(WRAP, WRAP).m(t = 26.dp))
        col.addView(label(L.t("Para ver, ordenar y limpiar tus archivos, Best Files necesita permiso para acceder a todos los archivos del teléfono.",
            "To show, organize and clean your files, Best Files needs permission to access all files on your phone."), 15.5f, Pal.sub).apply {
            gravity = Gravity.CENTER; setLineSpacing(0f, 1.25f)
        }, lp(MATCH, WRAP).m(t = 14.dp))
        col.addView(label(L.t("Permitir acceso", "Allow access"), 16f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(28.dp, 17.dp, 28.dp, 17.dp)
            background = ripple(round(Pal.accent, 20f), 20f); elevation = 6f.dp
            setOnClickListener { askAccess() }; press()
        }, lp(MATCH, WRAP).m(t = 34.dp))
        col.addView(label(L.t("En la pantalla que se abre, activa \"Permitir acceso para administrar todos los archivos\" y vuelve.",
            "On the next screen, turn on \"Allow access to manage all files\" and come back."), 13f, Pal.sub).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 14.dp))
        host.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        logo.scaleX = 0.5f; logo.scaleY = 0.5f; logo.alpha = 0f
        logo.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(600).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
        ObjectAnimator.ofFloat(logo, "translationY", 0f, (-8f).dp, 0f).apply { duration = 2600; repeatCount = ValueAnimator.INFINITE; startDelay = 700; start() }
        for (i in 1 until col.childCount) col.getChildAt(i).popIn(150L + i * 90)
    }
}

// =================== INICIO ===================
class HomeScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val col = a.vbox().apply { setPadding(16.dp, 8.dp, 16.dp, 30.dp) }
    private val catViews = HashMap<Cat, TextView>()
    private val storageBox = a.vbox()
    private val recentRow = a.hbox()
    private val recentTitle = a.label(L.t("Recientes", "Recent"), 17f, Pal.text, true)
    private val recentScroll = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(recentRow); clipToPadding = false }
    private val trashSub = a.label("", 13f, Pal.sub)

    init {
        view.setBackgroundColor(Pal.bg)
        val sv = ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(col) }
        view.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))

        // encabezado
        val head = a.hbox().apply { setPadding(4.dp, 10.dp, 0, 10.dp) }
        head.addView(a.label("Best Files", 28f, Pal.text, true), lp(0, WRAP, 1f))
        head.addView(a.iconBtn("settings") { a.push(SettingsScreen(a)) })
        col.addView(head, lp(MATCH, WRAP))

        // buscador
        val search = a.hbox().apply {
            background = ripple(round(Pal.card, 18f), 18f); setPadding(16.dp, 15.dp, 16.dp, 15.dp)
            setOnClickListener { a.push(FilesScreen(a, Mode.Search)) }
        }.press(0.97f)
        search.addView(ImageView(a).apply { setImageDrawable(Ic("search", Pal.sub)) }, lp(20.dp, 20.dp).m(r = 12.dp))
        search.addView(a.label(L.t("Buscar archivos", "Search files"), 15.5f, Pal.sub), lp(0, WRAP, 1f))
        col.addView(search, lp(MATCH, WRAP).m(t = 4.dp, b = 16.dp))

        col.addView(storageBox, lp(MATCH, WRAP))

        // categorías
        col.addView(section(L.t("Categorías", "Categories")))
        val cats = Cat.values().toList()
        var row: LinearLayout? = null
        cats.forEachIndexed { i, c ->
            if (i % 3 == 0) { row = a.hbox(); col.addView(row, lp(MATCH, WRAP)) }
            row!!.addView(catCard(c), lp(0, WRAP, 1f).m(if (i % 3 == 0) 0 else 5.dp, 0, if (i % 3 == 2) 0 else 5.dp, 10.dp))
        }
        val extra = 3 - cats.size % 3
        if (extra in 1..2) repeat(extra) { row!!.addView(View(a), lp(0, 1, 1f).m(l = 5.dp, r = 5.dp)) }

        // accesos rápidos
        col.addView(section(L.t("Carpetas", "Folders")))
        val quick = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        val q = listOf(
            Triple("Download", L.t("Descargas", "Downloads"), "download"),
            Triple("DCIM", L.t("Cámara", "Camera"), "camera"),
            Triple("Pictures", L.t("Imágenes", "Pictures"), "image"),
            Triple("Documents", L.t("Documentos", "Documents"), "doc"),
            Triple("Music", L.t("Música", "Music"), "audio"),
            Triple("Movies", L.t("Películas", "Movies"), "video"),
        )
        for ((dir, name, icon) in q) {
            val f = File(Storage.root, dir)
            if (!f.isDirectory) continue
            quick.addView(listRow(icon, Kind.FOLDER.color, name, null) { a.push(FilesScreen(a, Mode.Folder(f))) })
        }
        col.addView(quick, lp(MATCH, WRAP))

        // recientes
        val rh = a.hbox(); rh.addView(recentTitle, lp(0, WRAP, 1f))
        col.addView(rh, lp(MATCH, WRAP).m(t = 22.dp, b = 10.dp, l = 4.dp))
        col.addView(recentScroll, lp(MATCH, WRAP))

        // papelera
        col.addView(section(L.t("Más", "More")))
        val more = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        more.addView(listRow("trash", Pal.danger, L.t("Papelera", "Trash"), trashSub) { a.push(FilesScreen(a, Mode.TrashBin)) })
        col.addView(more, lp(MATCH, WRAP))

        for (i in 0 until col.childCount) col.getChildAt(i).popIn(40L * minOf(i, 10), 20f)
        load()
    }

    private fun section(t: String) = a.label(t, 17f, Pal.text, true).apply {
        layoutParams = lp(MATCH, WRAP).m(4.dp, 22.dp, 0, 10.dp)
    }

    private fun catCard(c: Cat): View {
        val v = a.vbox().apply {
            background = ripple(round(Pal.card, 20f), 20f); setPadding(14.dp, 14.dp, 10.dp, 14.dp)
            setOnClickListener {
                if (c == Cat.DOWNLOADS) a.push(FilesScreen(a, Mode.Folder(File(Storage.root, "Download"))))
                else a.push(FilesScreen(a, Mode.Category(c)))
            }
        }.press()
        val ic = FrameLayout(a).apply { background = round(c.color and 0x00FFFFFF or 0x24000000, 14f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic(c.icon, c.color)) }, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
        v.addView(ic, lp(42.dp, 42.dp))
        v.addView(a.label(c.title, 14.5f, Pal.text, true, 1), lp(MATCH, WRAP).m(t = 12.dp))
        val s = a.label("…", 11.5f, Pal.sub, lines = 2)
        v.addView(s, lp(MATCH, WRAP).m(t = 4.dp))
        catViews[c] = s
        return v
    }

    private fun listRow(icon: String, color: Int, title: String, subView: TextView?, onClick: () -> Unit): View {
        val r = a.hbox().apply { setPadding(12.dp, 12.dp, 12.dp, 12.dp); background = ripple(null, 16f); setOnClickListener { onClick() } }
        val ic = FrameLayout(a).apply { background = round(color and 0x00FFFFFF or 0x24000000, 12f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic(icon, color)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
        r.addView(ic, lp(38.dp, 38.dp).m(r = 14.dp))
        val t = a.vbox()
        t.addView(a.label(title, 15.5f, Pal.text), lp(MATCH, WRAP))
        if (subView != null) t.addView(subView, lp(MATCH, WRAP).m(t = 3.dp))
        r.addView(t, lp(0, WRAP, 1f))
        r.addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(18.dp, 18.dp))
        return r
    }

    private fun storageCard(root: File, main: Boolean): View {
        val st = try { StatFs(root.absolutePath) } catch (_: Exception) { null }
        val total = st?.totalBytes ?: 0L
        val used = total - (st?.availableBytes ?: 0L)
        val frac = if (total > 0) used.toFloat() / total else 0f
        val fg = if (main) Color.WHITE else Pal.text
        val subC = if (main) 0xD9FFFFFF.toInt() else Pal.sub
        val card = a.vbox().apply {
            background = ripple(if (main) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF4C8DFF.toInt(), 0xFF6A3DF5.toInt())).apply { cornerRadius = 24f.dp }
            else round(Pal.card, 24f), 24f)
            setPadding(20.dp, 18.dp, 20.dp, 20.dp)
            if (main) elevation = 6f.dp
            setOnClickListener { a.push(FilesScreen(a, Mode.Folder(root))) }
        }.press(0.97f)
        val top = a.hbox()
        top.addView(ImageView(a).apply { setImageDrawable(Ic(if (main) "phone" else "sd", fg)) }, lp(22.dp, 22.dp).m(r = 10.dp))
        top.addView(a.label(Storage.label(root, a), 16f, fg, true), lp(0, WRAP, 1f))
        val pct = a.label("0%", 22f, fg, true)
        top.addView(pct)
        card.addView(top, lp(MATCH, WRAP))
        val track = FrameLayout(a).apply { background = round(if (main) 0x40FFFFFF else Pal.card2, 8f) }
        val fill = View(a).apply { background = round(if (main) Color.WHITE else Pal.accent, 8f); pivotX = 0f }
        track.addView(fill, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(track, lp(MATCH, 10.dp).m(t = 16.dp))
        card.addView(a.label(L.t("${fmtSize(used)} usados de ${fmtSize(total)}  ·  ${fmtSize(total - used)} libres",
            "${fmtSize(used)} used of ${fmtSize(total)}  ·  ${fmtSize(total - used)} free"), 13f, subC), lp(MATCH, WRAP).m(t = 12.dp))
        fill.scaleX = 0f
        ValueAnimator.ofFloat(0f, frac).apply {
            duration = 1100; startDelay = 250; interpolator = DecelerateInterpolator(2f)
            addUpdateListener { v -> val f = v.animatedValue as Float; fill.scaleX = f; pct.text = "${(f * 100).toInt()}%" }
            start()
        }
        return card
    }

    private fun load() {
        storageBox.removeAllViews()
        storageBox.addView(storageCard(Storage.root, true), lp(MATCH, WRAP))
        for (sd in Storage.others(a)) storageBox.addView(storageCard(sd, false), lp(MATCH, WRAP).m(t = 10.dp))
        Ops.io.execute {
            for (c in Cat.values()) {
                val (n, s) = Cats.stats(a, c)
                Ops.main.post { catViews[c]?.let { tv -> countUp(tv, n) { "${fmtItems(it).lowercase()}\n${fmtSize(s)}" } } }
            }
        }
        Ops.io.execute {
            val r = Cats.recent(a, 20)
            val t = Trash.load()
            Ops.main.post { showRecent(r); trashSub.text = if (t.isEmpty()) L.t("Vacía", "Empty") else fmtItems(t.size) + "  ·  " + fmtSize(t.sumOf { it.size }) }
        }
    }

    private fun showRecent(list: List<FItem>) {
        recentRow.removeAllViews()
        recentTitle.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        list.forEachIndexed { i, it ->
            val box = a.vbox().apply { background = ripple(null, 16f); setPadding(3.dp, 3.dp, 3.dp, 3.dp) }
            val frame = FrameLayout(a).apply { background = round(it.kind.color and 0x00FFFFFF or 0x24000000, 16f) }
            val icon = ImageView(a).apply { setImageDrawable(Ic(it.kind.icon, it.kind.color)) }
            frame.addView(icon, FrameLayout.LayoutParams(30.dp, 30.dp, Gravity.CENTER))
            val th = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; outlineProvider = RoundOutline(16f.dp) }
            frame.addView(th, FrameLayout.LayoutParams(MATCH, MATCH))
            if (Thumbs.has(it.kind)) Thumbs.load(th, it.file, it.kind, 220) { fresh ->
                icon.visibility = View.INVISIBLE
                if (fresh) { th.alpha = 0f; th.animate().alpha(1f).setDuration(200).start() }
            }
            box.addView(frame, lp(96.dp, 96.dp))
            box.addView(a.label(it.name, 11.5f, Pal.sub, lines = 1), lp(96.dp, WRAP).m(t = 6.dp))
            box.setOnClickListener { _ ->
                when (it.kind) {
                    Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.TEXT -> ViewerActivity.open(a, it.file)
                    else -> Open.with(a, it.file)
                }
            }
            box.press()
            recentRow.addView(box, lp(WRAP, WRAP).m(r = 8.dp))
            box.popIn(50L * minOf(i, 8), 12f)
        }
    }

    override fun resume() { load() }
}

// =================== AJUSTES ===================
class SettingsScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)

    init {
        view.setBackgroundColor(Pal.bg)
        val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 30.dp) }
        val bar = a.hbox().apply { setPadding(0, 6.dp, 0, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Ajustes", "Settings"), 20f, Pal.text, true), lp(0, WRAP, 1f).m(l = 4.dp))
        val outer = a.vbox()
        outer.addView(bar, lp(MATCH, WRAP).m(l = 6.dp))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        col.addView(head("theme", L.t("Apariencia", "Appearance")))
        col.addView(chips(listOf(L.t("Como el teléfono", "System"), L.t("Claro", "Light"), L.t("Oscuro", "Dark")), Prefs.theme) { Prefs.theme = it; a.restyle() })

        col.addView(head("globe", L.t("Idioma", "Language")))
        col.addView(chips(listOf(L.t("Como el teléfono", "System"), "Español", "English"), Prefs.lang) { Prefs.lang = it; a.restyle() })

        col.addView(head("folder", L.t("Archivos", "Files")))
        val card = a.vbox().apply { background = round(Pal.card, 20f); setPadding(16.dp, 6.dp, 10.dp, 6.dp) }
        val r = a.hbox().apply { minimumHeight = 56.dp }
        val tc = a.vbox()
        tc.addView(a.label(L.t("Mostrar archivos ocultos", "Show hidden files"), 15.5f, Pal.text), lp(MATCH, WRAP))
        tc.addView(a.label(L.t("Los que empiezan con un punto", "Those starting with a dot"), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 3.dp))
        r.addView(tc, lp(0, WRAP, 1f))
        r.addView(Switch(a).apply {
            isChecked = Prefs.hidden
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, if (Pal.dark) 0xFFB0B6C2.toInt() else Color.WHITE))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accentSoft or 0x66000000, Pal.line))
            setOnCheckedChangeListener { _, c -> Prefs.hidden = c }
        })
        card.addView(r, lp(MATCH, WRAP))
        col.addView(card, lp(MATCH, WRAP))

        col.addView(head("trash", L.t("Papelera", "Trash")))
        col.addView(info(L.t("Lo que borras va a la papelera y se borra solo después de ${Trash.DAYS} días. Puedes recuperarlo antes.",
            "Deleted files go to the trash and are removed automatically after ${Trash.DAYS} days. You can restore them before that.")))

        col.addView(head("info", L.t("Acerca de", "About")))
        val ver = try { a.packageManager.getPackageInfo(a.packageName, 0).versionName } catch (_: Exception) { "" }
        val about = a.vbox().apply { background = round(Pal.card, 20f); setPadding(18.dp, 16.dp, 18.dp, 16.dp) }
        about.addView(a.label("Best Files", 17f, Pal.text, true), lp(MATCH, WRAP))
        about.addView(a.label(L.t("Versión ", "Version ") + ver, 13f, Pal.sub), lp(MATCH, WRAP).m(t = 4.dp))
        val dev = a.hbox()
        dev.addView(ImageView(a).apply { setImageDrawable(Ic("user", Pal.accent)) }, lp(18.dp, 18.dp).m(r = 8.dp))
        dev.addView(a.label(L.t("Desarrollador: ", "Developer: ") + "Luisell Peña Rodríguez", 14f, Pal.text), lp(0, WRAP, 1f))
        about.addView(dev, lp(MATCH, WRAP).m(t = 12.dp))
        col.addView(about, lp(MATCH, WRAP))

        for (i in 0 until col.childCount) col.getChildAt(i).popIn(35L * i, 16f)
    }

    private fun head(icon: String, t: String): View {
        val h = a.hbox()
        h.addView(ImageView(a).apply { setImageDrawable(Ic(icon, Pal.accent)) }, lp(18.dp, 18.dp).m(r = 8.dp))
        h.addView(a.label(t, 14f, Pal.accent, true))
        h.layoutParams = lp(MATCH, WRAP).m(6.dp, 22.dp, 0, 10.dp)
        return h
    }

    private fun info(t: String) = a.label(t, 14f, Pal.sub).apply {
        background = round(Pal.card, 20f); setPadding(18.dp, 16.dp, 18.dp, 16.dp); setLineSpacing(0f, 1.2f)
        layoutParams = lp(MATCH, WRAP)
    }

    private fun chips(opts: List<String>, sel: Int, on: (Int) -> Unit): View {
        val r = a.hbox().apply { background = round(Pal.card, 18f); setPadding(5.dp, 5.dp, 5.dp, 5.dp) }
        opts.forEachIndexed { i, s ->
            r.addView(a.label(s, 13.5f, if (i == sel) Color.WHITE else Pal.text, i == sel, 1).apply {
                gravity = Gravity.CENTER; setPadding(6.dp, 12.dp, 6.dp, 12.dp)
                background = ripple(if (i == sel) round(Pal.accent, 14f) else null, 14f)
                setOnClickListener { if (i != sel) on(i) }
                press()
            }, lp(0, WRAP, 1f))
        }
        r.layoutParams = lp(MATCH, WRAP)
        return r
    }
}
