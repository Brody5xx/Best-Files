package com.luisell.bestfiles

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.AnimationSet
import android.view.animation.DecelerateInterpolator
import android.view.animation.LayoutAnimationController
import android.view.animation.TranslateAnimation
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

/** Apps instaladas: abrir, copia de seguridad del APK, compartir, desinstalar */
class AppsScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    class App(val info: ApplicationInfo, val name: String, val version: String, val size: Long, val system: Boolean, val installed: Long = 0, val updated: Long = 0) {
        var icon: Drawable? = null
    }

    private val pm = a.packageManager
    private val all = ArrayList<App>()
    private val shown = ArrayList<App>()
    private var showSystem = false
    private val sub = a.label("", 12.5f, Pal.sub, lines = 1)
    private val rv = RecyclerView(a)
    private val loading = ProgressBar(a).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
    private var filter = ""
    // selección de varias apps
    private val picked = LinkedHashSet<String>()
    private var selecting = false
    private val selTitle = a.label("", 20f, Pal.text, true, 1)
    private val selTop = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp; visibility = View.GONE }
    private val selBar = a.hbox().apply { background = round(Pal.card, 26f); elevation = 12f.dp; setPadding(6.dp, 4.dp, 6.dp, 4.dp); visibility = View.GONE }
    private lateinit var normalTop: View
    private val drag by lazy {
        DragSelect(rv, { selecting }, { i -> shown.getOrNull(i)?.info?.packageName in picked },
            { i, on -> shown.getOrNull(i)?.let { if (on) picked.add(it.info.packageName) else picked.remove(it.info.packageName) } },
            { if (picked.isEmpty()) endSel() else paintSel() }, { true })
    }

    private val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = shown.size
        override fun onCreateViewHolder(p: ViewGroup, t: Int): RecyclerView.ViewHolder {
            val r = a.hbox().apply { setPadding(14.dp, 10.dp, 14.dp, 10.dp); background = ripple(null, 16f); minimumHeight = 66.dp }
            r.addView(ImageView(a), lp(46.dp, 46.dp).m(r = 14.dp))
            val col = a.vbox()
            col.addView(a.label("", 15.5f, Pal.text, lines = 1), lp(MATCH, WRAP))
            col.addView(a.label("", 12.5f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 4.dp))
            r.addView(col, lp(0, WRAP, 1f))
            r.addView(ImageView(a).apply { setImageDrawable(Ic("more", Pal.sub)) }, lp(26.dp, 26.dp))
            r.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            return object : RecyclerView.ViewHolder(r) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
            val app = shown[i]
            val r = h.itemView as ViewGroup
            val iv = r.getChildAt(0) as ImageView
            val col = r.getChildAt(1) as ViewGroup
            (col.getChildAt(0) as TextView).text = app.name
            (col.getChildAt(1) as TextView).text = "${app.version}  ·  ${fmtSize(app.size)}"
            iv.tag = app.info.packageName
            if (app.icon != null) iv.setImageDrawable(app.icon) else {
                iv.setImageDrawable(Ic("apk", Kind.APK.color))
                Ops.io.execute {
                    val d = try { app.info.loadIcon(pm) } catch (_: Exception) { null }
                    app.icon = d
                    iv.post { if (iv.tag == app.info.packageName && d != null) { iv.setImageDrawable(d); iv.alpha = 0f; iv.animate().alpha(1f).setDuration(180).start() } }
                }
            }
            val mark = r.getChildAt(2) as ImageView
            val on = app.info.packageName in picked
            if (selecting) mark.setImageDrawable(if (on) android.graphics.drawable.LayerDrawable(arrayOf(android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Pal.accent) }, Ic("check", android.graphics.Color.WHITE, 2.4f))).apply { setLayerInset(1, 10, 10, 10, 10) }
                else android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setStroke(2.dp, Pal.sub) })
            else mark.setImageDrawable(Ic("more", Pal.sub))
            r.background = ripple(if (selecting && on) round(Pal.accentSoft, 16f) else null, 16f)
            r.setOnClickListener { val p = h.bindingAdapterPosition; if (p < 0) return@setOnClickListener; if (selecting) toggle(app, p) else menu(app) }
            r.setOnLongClickListener {
                val p = h.bindingAdapterPosition   // se toma ANTES de refrescar la lista
                if (p < 0) return@setOnLongClickListener true
                r.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                val was = selecting
                if (!selecting) startSel()
                toggle(app, p)
                if (!was) drag.armFrom(p)
                true
            }
        }
    }

    private fun toggle(app: App, p: Int) {
        if (!picked.remove(app.info.packageName)) picked.add(app.info.packageName)
        adapter.notifyItemChanged(p)
        if (picked.isEmpty()) endSel() else paintSel()
    }

    private fun startSel() {
        selecting = true; normalTop.visibility = View.GONE; selTop.visibility = View.VISIBLE
        selBar.visibility = View.VISIBLE; selBar.translationY = 120f.dp; selBar.animate().translationY(0f).setDuration(300).setInterpolator(android.view.animation.OvershootInterpolator(1.2f)).start()
        adapter.notifyDataSetChanged()
    }

    private fun endSel() {
        selecting = false; picked.clear(); selTop.visibility = View.GONE; normalTop.visibility = View.VISIBLE
        selBar.animate().translationY(140f.dp).setDuration(220).withEndAction { selBar.visibility = View.GONE }.start()
        adapter.notifyDataSetChanged()
    }

    private fun paintSel() {
        val n = picked.size
        selTitle.text = if (L.es) "$n " + (if (n == 1) "seleccionada" else "seleccionadas") else "$n selected"
    }

    private fun pickedApps() = all.filter { it.info.packageName in picked }

    private fun selAction(icon: String, text: String, color: Int = Pal.text, go: () -> Unit) {
        val v = a.vbox().apply { gravity = Gravity.CENTER; setPadding(2.dp, 8.dp, 2.dp, 8.dp); background = ripple(null, 18f); setOnClickListener { go() } }
        v.addView(ImageView(a).apply { setImageDrawable(Ic(icon, color)) }, lp(22.dp, 22.dp))
        v.addView(a.label(text, 11.5f, color, lines = 1).apply { gravity = Gravity.CENTER; if (android.os.Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }, lp(MATCH, 16.dp).m(t = 5.dp))
        v.press(0.9f)
        selBar.addView(v, lp(0, WRAP, 1f))
    }

    /** Compartir, guardar o desinstalar varias apps a la vez */
    private fun buildSelBar() {
        selAction("share", L.t("Compartir", "Share")) {
            val apps = pickedApps(); val dir = File(a.cacheDir, "apks").apply { deleteRecursively(); mkdirs() }; val outs = ArrayList<File>()
            Ops.run(a, L.t("Preparando las apps", "Preparing the apps"), { job -> for (app in apps) outs.add(pack(app, dir, job, true)) }) { err -> if (err == null) { endSel(); Open.share(a, outs) } }
        }
        selAction("download", L.t("Guardar APK", "Save APK")) {
            val apps = pickedApps(); val dir = backupDir().apply { mkdirs() }; val outs = ArrayList<File>()
            Ops.run(a, L.t("Guardando las apps", "Saving the apps"), { job -> for (app in apps) outs.add(pack(app, dir, job, true)) }) { err ->
                Ops.scan(a, outs); endSel()
                if (err == null) Snack.show(view, L.t("${outs.size} guardadas en Best Files/Apps", "${outs.size} saved to Best Files/Apps"), L.t("Ver", "View")) { a.push(FilesScreen(a, Mode.Folder(dir))) }
            }
        }
        selAction("tv", L.t("A la TV", "To TV")) {
            if (!Adb.connected) { a.toast(L.t("Primero conecta tu TV", "Connect your TV first")); a.push(TvScreen(a)); return@selAction }
            val apps = pickedApps(); val dir = File(a.cacheDir, "apks").apply { deleteRecursively(); mkdirs() }
            var errors: List<String> = emptyList()
            Ops.run(a, L.t("Instalando en la TV", "Installing on TV"), { job -> val fs = apps.map { pack(it, dir, job, true) }; job.total = fs.size.toLong(); job.done = 0; errors = Adb.install(a, fs, job) }) { err -> endSel(); TvScreen.installResult(a, view, err, errors, apps.size) }
        }
        selAction("trash", L.t("Desinstalar", "Uninstall"), Pal.danger) {
            val apps = pickedApps().filter { !it.system }
            if (apps.isEmpty()) { a.toast(L.t("Las apps del sistema no se pueden desinstalar", "System apps can't be uninstalled")); return@selAction }
            Dlg(a).title(L.t("¿Desinstalar ${apps.size} apps?", "Uninstall ${apps.size} apps?")).message(apps.joinToString("\n") { "• " + it.name } + "\n\n" + L.t("Android te va a preguntar por cada una.", "Android will ask you for each one."))
                .btn(L.t("Cancelar", "Cancel"), Pal.sub)
                .btn(L.t("Desinstalar", "Uninstall"), Pal.danger) {
                    endSel()
                    for (app in apps) try { a.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.info.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) } catch (_: Exception) {}
                }.show()
        }
    }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        normalTop = bar
        selTop.addView(a.iconBtn("close") { endSel() })
        selTop.addView(selTitle, lp(0, WRAP, 1f).m(l = 8.dp))
        selTop.addView(a.iconBtn("selall") {
            // si ya están todas marcadas, se desmarcan todas (y sigues en modo selección)
            val names = shown.map { it.info.packageName }
            if (names.isNotEmpty() && picked.containsAll(names)) picked.removeAll(names.toSet()) else picked.addAll(names)
            adapter.notifyDataSetChanged(); paintSel()
        })
        outer.addView(selTop, lp(MATCH, WRAP))
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        val tc = a.vbox()
        tc.addView(a.label(L.t("Apps instaladas", "Installed apps"), 20f, Pal.text, true), lp(MATCH, WRAP))
        tc.addView(sub, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(tc, lp(0, WRAP, 1f).m(l = 4.dp))
        bar.addView(a.iconBtn("sort") { sortDlg() })
        bar.addView(a.iconBtn("share") { shareMany() })
        bar.addView(a.iconBtn("more") { v ->
            PopMenu.show(v, listOf(
                PopMenu.Item("settings", if (showSystem) L.t("Ocultar apps del sistema", "Hide system apps") else L.t("Mostrar apps del sistema", "Show system apps")) { showSystem = !showSystem; apply() },
                PopMenu.Item("folder", L.t("Ver copias de seguridad", "View backups")) { backupDir().mkdirs(); a.push(FilesScreen(a, Mode.Folder(backupDir()))) },
            ))
        })
        outer.addView(bar, lp(MATCH, WRAP))
        val box = a.hbox().apply { background = round(Pal.card, 18f); setPadding(14.dp, 0, 8.dp, 0) }
        box.addView(ImageView(a).apply { setImageDrawable(Ic("search", Pal.sub)) }, lp(20.dp, 20.dp))
        val et = a.inputField("", L.t("Buscar app", "Search app")).apply { background = null; setPadding(12.dp, 14.dp, 8.dp, 14.dp) }
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { filter = s.toString().trim().lowercase(); apply() }
        })
        box.addView(et, lp(0, WRAP, 1f))
        outer.addView(box, lp(MATCH, WRAP).m(14.dp, 0, 14.dp, 8.dp))
        val content = FrameLayout(a)
        content.addView(rv, FrameLayout.LayoutParams(MATCH, MATCH))
        content.addView(loading, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        outer.addView(content, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        rv.layoutManager = LinearLayoutManager(a)
        rv.adapter = adapter
        rv.clipToPadding = false; rv.setPadding(8.dp, 0, 8.dp, 30.dp)
        val set = AnimationSet(true).apply { addAnimation(AlphaAnimation(0f, 1f)); addAnimation(TranslateAnimation(0f, 0f, 18f.dp, 0f)); duration = 300; interpolator = DecelerateInterpolator(2f) }
        rv.layoutAnimation = LayoutAnimationController(set, 0.05f)
        rv.post { rv.addOnItemTouchListener(drag) }
        rv.setPadding(8.dp, 0, 8.dp, 110.dp)
        buildSelBar()
        view.addView(selBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(12.dp, 0, 12.dp, 14.dp) })
        load()
    }

    private fun load() {
        Ops.io.execute {
            val list = pm.getInstalledApplications(0).mapNotNull { ai ->
                try {
                    val pi = pm.getPackageInfo(ai.packageName, 0)
                    val size = File(ai.sourceDir).length() + (ai.splitSourceDirs?.sumOf { File(it).length() } ?: 0L)
                    App(ai, ai.loadLabel(pm).toString(), pi.versionName ?: "", size, (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0, pi.firstInstallTime, pi.lastUpdateTime)
                } catch (_: Exception) { null }
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            Ops.main.post { all.clear(); all.addAll(list); loading.visibility = View.GONE; apply(); rv.scheduleLayoutAnimation() }
        }
    }

    private fun apply() {
        shown.clear()
        shown.addAll(SortPick.sort("apps", all.filter { (showSystem || !it.system) && (filter.isEmpty() || it.name.lowercase().contains(filter) || it.info.packageName.contains(filter)) }, appCmps))
        adapter.notifyDataSetChanged()
        sub.text = L.t("${shown.size} apps  ·  ${fmtSize(shown.sumOf { it.size })}", "${shown.size} apps  ·  ${fmtSize(shown.sumOf { it.size })}")
    }

    private val appCmps = listOf<Comparator<App>>(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }, compareBy { it.size }, compareBy { it.installed }, compareBy { it.updated })
    private fun sortDlg() = SortPick.show(a, "apps", listOf(SortPick.NAME, SortPick.SIZE, SortPick.Opt("clock", "Fecha de instalación", "Install date", true), SortPick.Opt("refresh", "Última actualización", "Last update", true))) { apply(); rv.scrollToPosition(0); rv.scheduleLayoutAnimation() }

    private fun backupDir() = File(Storage.root, "Best Files/Apps")

    private fun safeName(app: App) = (app.name + "_" + app.version).replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".apk"

    private fun menu(app: App) {
        val d = Dlg(a).title(app.name).message(app.info.packageName)
        if (pm.getLaunchIntentForPackage(app.info.packageName) != null)
            d.option("open", L.t("Abrir", "Open")) { try { a.startActivity(pm.getLaunchIntentForPackage(app.info.packageName)) } catch (_: Exception) {} }
        d.option("download", L.t("Copia de seguridad (APK)", "Back up (APK)")) { backup(app, false) }
        d.option("share", L.t("Compartir APK", "Share APK")) { backup(app, true) }
        d.option("info", L.t("Información de la app", "App info")) {
            try { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.info.packageName))) } catch (_: Exception) {}
        }
        if (!app.system) d.option("trash", L.t("Desinstalar", "Uninstall"), Pal.danger) {
            try { a.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.info.packageName))) } catch (_: Exception) {}
        }
        d.show()
    }

    /** Copia la app: si viene en varias partes (como muchas de Google Play) las junta en un .apks que se puede instalar */
    private fun pack(app: App, dir: File, job: Job, unique: Boolean): File {
        val splits = app.info.splitSourceDirs?.filter { File(it).exists() } ?: emptyList()
        if (splits.isEmpty()) {
            val tmp = Ops.copy(listOf(File(app.info.sourceDir)), dir, job).first()
            val dst = if (unique) Ops.unique(dir, safeName(app)) else File(dir, safeName(app))
            tmp.renameTo(dst); return dst
        }
        val name = safeName(app).removeSuffix(".apk") + ".apks"
        val dst = if (unique) Ops.unique(dir, name) else File(dir, name)
        val parts = (listOf(app.info.sourceDir) + splits).map { File(it) }
        job.total = parts.sumOf { it.length() }
        java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(dst))).use { zo ->
            for ((i, p) in parts.withIndex()) {
                zo.putNextEntry(java.util.zip.ZipEntry(if (i == 0) "base.apk" else p.name))
                p.inputStream().use { inp -> val buf = ByteArray(1 shl 16); while (true) { job.check(); val n = inp.read(buf); if (n < 0) break; zo.write(buf, 0, n); job.done += n } }
                zo.closeEntry()
            }
        }
        return dst
    }

    private fun shareMany() {
        val list = shown.filter { !it.system }.ifEmpty { shown }
        val chosen = HashSet<App>()
        val box = a.vbox()
        for (app in list) box.addView(a.checkRow(app.name + "  ·  " + fmtSize(app.size), false).apply { setOnCheckedChangeListener { _, c -> if (c) chosen.add(app) else chosen.remove(app) } }, lp(MATCH, WRAP))
        Dlg(a).title(L.t("Compartir apps", "Share apps")).scrollable(box)
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Compartir", "Share")) {
                if (chosen.isEmpty()) return@btn
                val dir = File(a.cacheDir, "apks").apply { deleteRecursively(); mkdirs() }
                val outs = ArrayList<File>()
                Ops.run(a, L.t("Preparando las apps", "Preparing the apps"), { job -> for (app in chosen) outs.add(pack(app, dir, job, true)) }) { err -> if (err == null) Open.share(a, outs) }
            }.show()
    }

    private fun backup(app: App, share: Boolean) {
        val dir = if (share) File(a.cacheDir, "apks").apply { deleteRecursively(); mkdirs() } else backupDir().apply { mkdirs() }
        var out: File? = null
        Ops.run(a, if (share) L.t("Preparando la app", "Preparing the app") else L.t("Copiando APK", "Copying APK"), { job ->
            out = pack(app, dir, job, !share)
        }) { err ->
            val f = out
            if (err != null || f == null) { Snack.show(view, L.t("No se pudo copiar el APK", "Couldn't copy the APK")); return@run }
            if (share) Open.share(a, listOf(f))
            else {
                Ops.scan(a, listOf(f))
                Snack.show(view, L.t("Guardado en Best Files/Apps", "Saved to Best Files/Apps"), L.t("Ver", "View")) { a.push(FilesScreen(a, Mode.Folder(dir))) }
            }
            if (app.info.splitSourceDirs?.isNotEmpty() == true) a.toast(L.t("Esta app viene en varias partes: se guardó completa como .apks (se instala con Best Files)", "This app is split: saved complete as .apks (install it with Best Files)"))
        }
    }

    override fun resume() { load() }
    override fun back(): Boolean { if (selecting) { endSel(); return true }; return false }
}

@Suppress("unused")
private val pmFlag = PackageManager.GET_META_DATA
