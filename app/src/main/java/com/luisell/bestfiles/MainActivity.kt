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
    /** Se llama siempre que la pantalla se cierra (con atrás o porque la app la cerró) */
    open fun closed() {}
}

class MainActivity : Activity() {
    lateinit var host: FrameLayout
    val stack = ArrayList<Screen>()
    var clip: List<File>? = null
    var clipCut = false
    private var waitingPerm = false
    private var firstResume = true

    companion object { var reopenSettings = false }
    private var pickCb: ((List<Uri>) -> Unit)? = null

    /** Abre el selector de archivos del teléfono (para subir a la red) */
    fun pickFiles(cb: (List<Uri>) -> Unit) {
        pickCb = cb
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try { @Suppress("DEPRECATION") startActivityForResult(i, 77) } catch (_: Exception) { toast(L.t("No se pudo abrir el selector", "Couldn't open the picker")) }
    }

    /** Escanear documentos con la cámara (detecta los bordes solo) y guardar en PDF */
    fun scanDoc() {
        val opts = com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true).setPageLimit(60)
            .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(opts).getStartScanIntent(this)
            .addOnSuccessListener { s -> try { startIntentSenderForResult(s, 78, null, 0, 0, 0) } catch (_: Exception) {} }
            .addOnFailureListener { toast(L.t("El escáner necesita los Servicios de Google Play actualizados", "The scanner needs up-to-date Google Play services")) }
    }

    private fun saveScan(data: Intent?) {
        val r = com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(data) ?: return
        val uri = r.pdf?.uri ?: return
        val pages = r.pages?.size ?: 0
        val def = L.t("Escaneo ", "Scan ") + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm", java.util.Locale.US).format(java.util.Date())
        fun ask(toVault: Boolean) = askName(L.t("Guardar escaneo", "Save scan"), def, L.t("Guardar", "Save"), false) { n ->
            val dir = if (toVault) Vault.dir else File(Storage.root, "Documents/Escaneos").apply { mkdirs() }
            val f = Ops.unique(dir, if (n.lowercase().endsWith(".pdf")) n else "$n.pdf")
            try { contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } } } catch (e: Exception) { toast(e.message ?: "Error"); return@askName }
            Ops.scan(this, listOf(f))
            (stack.lastOrNull()?.view as? android.view.ViewGroup)?.let { root ->
                Snack.show(root, if (toVault) L.t("PDF guardado ($pages pág.) en la bóveda", "PDF saved ($pages pages) in the vault") else L.t("PDF guardado ($pages pág.) en Documents/Escaneos", "PDF saved ($pages pages) in Documents/Escaneos"), L.t("Abrir", "Open")) { ViewerActivity.open(this, f) }
            }
        }
        // ¿dónde guardarlo?
        Dlg(this).title(L.t("¿Dónde lo guardo?", "Where should I save it?"))
            .option("doc", L.t("En Documentos (normal)", "In Documents (normal)")) { ask(false) }
            .option("finger", L.t("En la bóveda (con PIN o huella)", "In the vault (with PIN or fingerprint)")) { Vault.unlock(this) { ask(true) } }
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 78 && resultCode == RESULT_OK) { saveScan(data); return }
        if (requestCode == 79) { val cb = voiceCb; voiceCb = null; cb?.invoke(if (resultCode == RESULT_OK) data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS) else null); return }
        if (requestCode != 77 || resultCode != RESULT_OK || data == null) return
        val out = ArrayList<Uri>()
        data.clipData?.let { c -> for (i in 0 until c.itemCount) out.add(c.getItemAt(i).uri) } ?: data.data?.let { out.add(it) }
        pickCb?.invoke(out); pickCb = null
    }

    // ----- control por voz -----
    private var voiceCb: ((List<String>?) -> Unit)? = null
    fun listen(cb: (List<String>?) -> Unit) {
        val i = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault().toLanguageTag())
            .putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, L.t("Di qué quieres hacer. Ej: sube el volumen, abre YouTube, apaga todo", "Say what to do. E.g.: volume up, open YouTube, turn off everything"))
        voiceCb = cb
        try { @Suppress("DEPRECATION") startActivityForResult(i, 79) }
        catch (_: Exception) { voiceCb = null; toast(L.t("Este teléfono no tiene reconocimiento de voz (instala la app de Google)", "This phone has no speech recognition (install the Google app)")) }
    }

    // ----- botones de volumen del teléfono para la TV -----
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val k = event.keyCode
        val top = stack.lastOrNull()
        if ((k == android.view.KeyEvent.KEYCODE_VOLUME_UP || k == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) && top is VolumeKeys && Prefs.sp.getBoolean("volKeys", true)) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                val up = k == android.view.KeyEvent.KEYCODE_VOLUME_UP
                if (top is SoundbarScreen) top.volKey(up)
                else if (top is SamsungScreen) { if (Soundbar.linked) { if (up) Soundbar.volUp() else Soundbar.volDown() } else Samsung.key(if (up) "KEY_VOLUP" else "KEY_VOLDOWN") }
                else { if (up) Vol.up() else Vol.down(); (top as? RemoteCtlScreen)?.status?.soon() }
                host.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this); Vault.init(this); History.init(this); L.update(); Pal.update(this)
        TempMedia.start(this)
        if (hasAccess()) Backup.auto(this)
        StorageAlert.schedule(this)
        ContentIndex.init(this)
        paintBars()
        host = FrameLayout(this).apply { setBackgroundColor(Pal.bg) }
        setContentView(host)
        if (hasAccess()) start() else showWelcome()
        // abierto desde un acceso directo de la pantalla de inicio
        if (hasAccess() && (intent?.getStringExtra("openPath") != null || intent?.getStringExtra("openDir") != null || intent?.getBooleanExtra("cleaner", false) == true || intent?.getBooleanExtra("trash", false) == true || intent?.getBooleanExtra("analyzer", false) == true || intent?.getBooleanExtra("findremote", false) == true || intent?.getBooleanExtra("tvremote", false) == true || intent?.getBooleanExtra("fastdl", false) == true)) host.post { onNewIntent(intent) }
        // la bóveda se cierra sola al apagar la pantalla
        registerReceiver(screenOff, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    private val screenOff = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { Vault.unlocked = false; AppLock.screenOff(); FolderLock.relock() }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra("music", false) == true && hasAccess() && stack.lastOrNull() !is NowPlayingScreen) push(NowPlayingScreen(this))
        if (intent?.getBooleanExtra("tv", false) == true && hasAccess() && stack.lastOrNull() !is TvScreen) push(TvScreen(this))
        if (intent?.getBooleanExtra("tvremote", false) == true && hasAccess() && stack.lastOrNull() !is RemoteCtlScreen) {
            if (Adb.connected) push(RemoteCtlScreen(this)) else push(TvScreen(this))
        }
        intent?.getStringExtra("signPdf")?.let { p -> intent.removeExtra("signPdf"); val f = File(p); if (hasAccess() && f.exists()) push(PdfSignScreen(this, f)) }
        if (intent?.getBooleanExtra("findremote", false) == true && hasAccess()) {
            intent.removeExtra("findremote")
            if (stack.lastOrNull() !is RemoteCtlScreen) push(if (Adb.connected) RemoteCtlScreen(this) else TvScreen(this))
            // se conecta a la caja si hace falta y hace sonar el control
            Ops.io.execute { Scenes.ensureAdb(this, 2); Ops.main.post { (stack.lastOrNull()?.view as? android.view.ViewGroup)?.let { FindRemote.start(this, it) } } }
        }
        if (intent?.getBooleanExtra("trash", false) == true && hasAccess()) { intent.removeExtra("trash"); if (!GuestMode.on) push(FilesScreen(this, Mode.TrashBin)) }
        if (intent?.getBooleanExtra("cleaner", false) == true && hasAccess()) { intent.removeExtra("cleaner"); if (stack.lastOrNull() !is CleanerScreen) push(CleanerScreen(this)) }
        if (intent?.getBooleanExtra("analyzer", false) == true && hasAccess()) { intent.removeExtra("analyzer"); push(AnalyzerScreen(this, Storage.root)) }
        intent?.getStringExtra("openDir")?.let { p -> intent.removeExtra("openDir"); val f = File(p); if (hasAccess() && f.isDirectory) push(FilesScreen(this, Mode.Folder(f))) }
        intent?.getStringExtra("openPath")?.let { p -> intent.removeExtra("openPath"); val f = File(p); if (hasAccess()) {
            if (!f.exists()) toast(L.t("Ese archivo ya no existe", "That file no longer exists"))
            else {
                // desde otra app o un aviso: primero la carpeta, así al volver estás donde está el archivo
                val reveal = intent.getBooleanExtra("reveal", false)
                if (reveal && !f.isDirectory) f.parentFile?.let { d -> if (d.isDirectory) push(FilesScreen(this, Mode.Folder(d)), false) }
                // comprimidos (zip, rar, 7z...): el mismo menú que dentro de la app, en vez de mandarlo a otra app
                if (!f.isDirectory && kindOf(f.name, false) == Kind.ZIP) {
                    val fs = (stack.lastOrNull() as? FilesScreen)?.takeIf { reveal } ?: FilesScreen(this, Mode.Folder(Sorter.downloads)).also { push(it, false) }
                    // si es una copia (p. ej. desde Drive), se extrae en Descargas
                    fs.view.post { fs.openOutside(f, if (reveal) null else Sorter.downloads) }
                } else Open.smart(this, f)
            }
        } }
        if (intent?.getBooleanExtra("fastdl", false) == true) { intent.removeExtra("fastdl"); if (hasAccess() && stack.lastOrNull() !is FastDlScreen) push(FastDlScreen(this)) }
        if (intent?.getBooleanExtra("temp", false) == true && hasAccess() && stack.lastOrNull() !is TempScreen) push(TempScreen(this))
        if (intent?.getBooleanExtra("timers", false) == true && hasAccess() && stack.lastOrNull() !is TimersScreen) push(TimersScreen(this))
    }

    override fun onUserLeaveHint() { super.onUserLeaveHint(); Vault.unlocked = false; AppLock.left(); FolderLock.relock() }

    override fun onDestroy() { super.onDestroy(); try { unregisterReceiver(screenOff) } catch (_: Exception) {} }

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
        // permiso de ubicación de las fotos: lo leído antes venía escondido, se vuelve a leer
        if (requestCode == 91) { if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) { GeoIndex.clear(this); stack.lastOrNull()?.resume() }; return }
        if (requestCode == 82) return
        if (hasAccess()) start()
    }

    override fun onResume() {
        super.onResume()
        AppLock.check(this)
        if (waitingPerm && hasAccess()) { waitingPerm = false; start(); return }
        if (firstResume) { firstResume = false; return }
        stack.lastOrNull()?.resume()
    }

    private fun start() {
        stack.forEach { try { it.closed() } catch (_: Exception) {} }
        stack.clear(); host.removeAllViews()
        push(HomeScreen(this), false)
        if (reopenSettings) { reopenSettings = false; push(SettingsScreen(this), false) }
        else if (!Prefs.sp.getBoolean("guideOffered", false)) {
            Prefs.sp.edit().putBoolean("guideOffered", true).apply()
            host.postDelayed({
                Dlg(this).title(L.t("Bienvenido a Best Files", "Welcome to Best Files"))
                    .message(L.t("¿Quieres ver la guía? Te explica paso a paso para qué sirve cada cosa. También la encuentras siempre en el botón ? del inicio.",
                        "Want to see the guide? It explains step by step what everything does. It's always on the ? button on the home screen."))
                    .btn(L.t("Ahora no", "Not now"), Pal.sub)
                    .btn(L.t("Ver la guía", "See the guide")) { push(GuideScreen(this)) }.show()
            }, 900)
        }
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
        try { s.closed() } catch (_: Exception) {}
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
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Pal.accent, Pal.accent2)).apply { cornerRadius = 32f.dp }
            elevation = 10f.dp
        }
        logo.addView(ImageView(this).apply { setImageDrawable(Ic("folderfill", Color.WHITE)) }, FrameLayout.LayoutParams(58.dp, 58.dp, Gravity.CENTER))
        col.addView(logo, lp(112.dp, 112.dp))
        col.addView(label("Best Files", 30f, Pal.text, true), lp(WRAP, WRAP).m(t = 26.dp))
        col.addView(label(L.t("Para ver, ordenar y limpiar tus archivos, Best Files necesita permiso para acceder a todos los archivos del teléfono.",
            "To show, organize and clean your files, Best Files needs permission to access all files on your phone."), 15.5f, Pal.sub).apply {
            gravity = Gravity.CENTER; setLineSpacing(0f, 1.25f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp)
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
    private val trashSub = a.label("", 11.5f, Pal.sub, lines = 2)
    private val lockedSub = a.label(L.t("Con contraseña", "Password protected"), 11.5f, Pal.sub, lines = 2)
    private val favBox = a.vbox()

    init {
        view.setBackgroundColor(Pal.bg)
        val sv = ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(col) }
        view.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))

        // encabezado
        val head = a.hbox().apply { setPadding(4.dp, 10.dp, 0, 10.dp) }
        head.addView(a.label("Best Files", 28f, Pal.text, true), lp(0, WRAP, 1f))
        // control remoto: abre directo el control de la TV que esté lista
        head.addView(a.iconBtn("remote") {
            when {
                Adb.connected -> a.push(RemoteCtlScreen(a))
                Samsung.linked && Adb.lastDevice == null && Adb.saved().isEmpty() -> a.push(SamsungScreen(a))
                else -> a.push(TvScreen(a))
            }
        })
        head.addView(a.iconBtn("user") { GuestMode.setup(a) { a.stack.clear(); a.recreate() } })
        head.addView(a.iconBtn("help") { a.push(GuideScreen(a)) })
        head.addView(a.iconBtn("settings") { if (!GuestMode.block(a)) a.push(SettingsScreen(a)) })
        col.addView(head, lp(MATCH, WRAP))
        if (GuestMode.on) col.addView(GuestMode.banner(a) { a.stack.clear(); a.recreate() }, lp(MATCH, WRAP).m(b = 12.dp))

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
        grid3(Cat.values().map { catCard(it) })

        // favoritos
        col.addView(favBox, lp(MATCH, WRAP))

        // herramientas
        col.addView(section(L.t("Herramientas", "Tools")))
        val sTools = HashMap<Find, TextView>()
        val tools = Find.values().map { f ->
            val s = if (f == Find.LOCKED) lockedSub else a.label(when (f) {
                Find.RECENT -> L.t("Lo último", "Latest"); Find.LARGE -> L.t("Libera espacio", "Free up space")
                Find.DUPES -> L.t("Archivos repetidos", "Repeated files"); Find.SIMILAR -> L.t("Ráfagas y copias", "Bursts and copies"); Find.EMPTY -> L.t("Para limpiar", "To clean up")
                else -> L.t("Fotos y videos ocultos", "Hidden photos and videos") }, 11.5f, Pal.sub, lines = 2)
            sTools[f] = s
            tile(f.icon, f.color, f.title, s) { a.push(FilesScreen(a, Mode.Finder(f))) }
        } + listOf(
            tile("clouddl", 0xFF3D7BFF.toInt(), L.t("Descargar", "Download"), a.label(L.t("Desde un enlace", "From a link"), 11.5f, Pal.sub, lines = 2)) { downloadLink() },
            tile("trash", Pal.danger, L.t("Papelera", "Trash"), trashSub) { if (!GuestMode.block(a)) a.push(FilesScreen(a, Mode.TrashBin)) },
            tile("broom", 0xFF22B07D.toInt(), L.t("Limpiador", "Cleaner"), a.label(L.t("Libera espacio con un toque", "Free space in one tap"), 11.5f, Pal.sub, lines = 2)) { a.push(CleanerScreen(a)) },
            tile("search", 0xFF0EA5E9.toInt(), L.t("Buscar en fotos", "Search photos"), a.label(L.t("Por lo que tienen o su texto", "By what's in them or their text"), 11.5f, Pal.sub, lines = 2)) { a.push(PhotoSearchScreen(a)) },
            tile("history", 0xFF64748B.toInt(), L.t("Historial", "History"), a.label(L.t("Deshacer lo que hiciste", "Undo what you did"), 11.5f, Pal.sub, lines = 2)) { if (!GuestMode.block(a)) a.push(HistoryScreen(a)) },
            tile("download", 0xFF0891B2.toInt(), L.t("Ordenar descargas", "Sort downloads"), a.label(L.t("Cada archivo a su carpeta", "Every file to its folder"), 11.5f, Pal.sub, lines = 2)) { a.push(SorterScreen(a)) },
            tile("clock", 0xFF6366F1.toInt(), L.t("Temporales", "Temporary"), a.label(L.t("Capturas que se borran solas", "Screenshots that delete themselves"), 11.5f, Pal.sub, lines = 2)) { a.push(TempScreen(a)) },
            tile("video", 0xFFE5484D.toInt(), L.t("Videos grandes", "Big videos"), a.label(L.t("Reducirlos sin que se vean mal", "Shrink them, still look good"), 11.5f, Pal.sub, lines = 2)) { a.push(BigVideosScreen(a)) },
            tile("scan", 0xFFEF4444.toInt(), L.t("Escanear", "Scan"), a.label(L.t("Papel a PDF con la cámara", "Paper to PDF with the camera"), 11.5f, Pal.sub, lines = 2)) { a.scanDoc() },
            tile("tag", 0xFFF5B400.toInt(), L.t("Etiquetas", "Tags"), a.label(L.t("Con color y nota", "With color and note"), 11.5f, Pal.sub, lines = 2)) {
                val l = Tags.items()
                if (l.isEmpty()) Dlg(a).title(L.t("Etiquetas", "Tags")).message(L.t("Todavía no tienes nada etiquetado. Mantén presionada una carpeta o archivo y toca Más > Etiqueta y nota.", "Nothing tagged yet. Long-press a folder or file and tap More > Tag and note.")).btn(L.t("Entendido", "Got it")).show()
                else a.push(FilesScreen(a, Mode.Items(L.t("Etiquetas", "Tags"), l)))
            },
            tile("chart", 0xFF0EA5E9.toInt(), L.t("Espacio", "Space"), a.label(L.t("Qué ocupa más", "What uses most"), 11.5f, Pal.sub, lines = 2)) { a.push(AnalyzerScreen(a, Storage.root)) },
            tile("finger", 0xFF8B5CF6.toInt(), L.t("Bóveda", "Vault"), a.label(L.t("Carpeta secreta", "Secret folder"), 11.5f, Pal.sub, lines = 2)) { Vault.open(a) },
            tile("pin", 0xFF0EA5E9.toInt(), L.t("Fotos en el mapa", "Photos on the map"), a.label(L.t("Dónde tomaste cada foto", "Where you took each photo"), 11.5f, Pal.sub, lines = 2)) { a.push(PhotoMapScreen(a)) },
            tile("starfill", 0xFFF5A524.toInt(), L.t("Favoritos", "Favorites"), a.label(L.t("Todo lo que tiene estrella", "Everything with a star"), 11.5f, Pal.sub, lines = 2)) { a.push(FavsScreen.make(a)) },
            tile("palette", 0xFFEC4899.toInt(), L.t("Por color", "By color"), a.label(L.t("Carpetas y archivos con color", "Folders and files with a color"), 11.5f, Pal.sub, lines = 2)) { Tags.browse(a) },
            tile("chat", 0xFF25D366.toInt(), L.t("Limpiar WhatsApp", "Clean WhatsApp"), a.label(L.t("Fotos, videos y audios viejos", "Old photos, videos and audio"), 11.5f, Pal.sub, lines = 2)) { a.push(WhatsAppScreen(a)) },
            tile("copies", 0xFF0D9488.toInt(), L.t("Comparar carpetas", "Compare folders"), a.label(L.t("Qué le falta a cada una", "What each one is missing"), 11.5f, Pal.sub, lines = 2)) { Compare.start(a) },
            tile("download", 0xFF3D7BFF.toInt(), L.t("Descarga rápida", "Fast download"), a.label(L.t("Baja en muchos pedazos a la vez", "Downloads in many pieces at once"), 11.5f, Pal.sub, lines = 2)) { a.push(FastDlScreen(a)) },
            tile("dual", 0xFF14B8A6.toInt(), L.t("Doble panel", "Dual pane"), a.label(L.t("Dos carpetas a la vez", "Two folders at once"), 11.5f, Pal.sub, lines = 2)) { a.push(DualScreen(a, Storage.root, File(Storage.root, "Download").let { if (it.isDirectory) it else Storage.root })) },
        )
        grid3(tools)

        // conectar
        col.addView(section(L.t("Conectar", "Connect")))
        val net = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        net.addView(listRow("pc", 0xFF3D7BFF.toInt(), L.t("Acceso desde PC", "PC access"), a.label(L.t("Ver y pasar archivos por Wi-Fi desde el navegador", "Browse and transfer files over Wi-Fi from a browser"), 12.5f, Pal.sub)) { a.push(RemoteScreen(a)) })
        net.addView(listRow("lan", 0xFF10B981.toInt(), L.t("Red: LAN, FTP y WebDAV", "Network: LAN, FTP and WebDAV"), a.label(L.t("Abrir archivos de una PC, servidor o nube", "Open files from a PC, server or cloud"), 12.5f, Pal.sub)) { a.push(NetScreen(a)) })
        net.addView(listRow("phone", 0xFF22B07D.toInt(), L.t("Pasar a otro teléfono", "Send to another phone"), a.label(L.t("Enviar o recibir por Wi-Fi con un código QR", "Send or receive over Wi-Fi with a QR code"), 12.5f, Pal.sub)) {
            Dlg(a).title(L.t("Pasar a otro teléfono", "Send to another phone"))
                .message(L.t("El otro teléfono no necesita Best Files. Solo tiene que escanear un código QR con la cámara.", "The other phone doesn't need Best Files. It just scans a QR code with its camera."))
                .option("upload", L.t("Enviar archivos", "Send files")) {
                    Dlg(a).title(L.t("Enviar archivos", "Send files")).message(L.t("Abre una carpeta, selecciona los archivos y toca Más > Enviar a otro teléfono.", "Open a folder, select the files and tap More > Send to another phone."))
                        .btn(L.t("Elegir del teléfono", "Pick from phone"), Pal.sub) { a.pickFiles { uris -> sendUris(uris) } }
                        .btn(L.t("Abrir almacenamiento", "Open storage")) { a.push(TabsScreen(a, Storage.root)) }.show()
                }
                .option("download", L.t("Recibir archivos", "Receive files")) { a.push(ShareScreen(a, null)) }
                .btn(L.t("Cerrar", "Close"), Pal.sub).show()
        })
        net.addView(listRow("remote", 0xFFF97316.toInt(), L.t("Control de TV", "TV control"), a.label(L.t("Android TV, Google TV, Fire TV: control, instalar APK, archivos", "Android TV, Google TV, Fire TV: remote, install APKs, files"), 12.5f, Pal.sub)) { a.push(TvScreen(a)) })
        net.addView(listRow("tv", 0xFF8B5CF6.toInt(), L.t("Conectar a la TV", "Connect to TV"), a.label(L.t("Ver fotos, videos y música en la televisión", "Show photos, videos and music on the TV"), 12.5f, Pal.sub)) {
            Dlg(a).title(L.t("Conectar a la TV", "Connect to TV")).message(L.t("Abre una foto, un video o una canción y toca el botón de la TV arriba. También puedes seleccionar el archivo y tocar Más > Ver en la TV.\n\nLa TV debe estar encendida y en el mismo Wi-Fi.",
                "Open a photo, video or song and tap the TV button at the top. You can also select the file and tap More > Show on TV.\n\nThe TV must be on and on the same Wi-Fi."))
                .btn(L.t("Ver la guía", "See the guide"), Pal.sub) { a.push(GuideScreen(a, "tv")) }
                .btn(L.t("Elegir un video", "Pick a video")) { a.push(FilesScreen(a, Mode.Category(Cat.VIDEOS))) }.show()
        })
        net.addView(listRow("bluetooth", 0xFF0EA5E9.toInt(), "Bluetooth", a.label(L.t("Enviar archivos a otro teléfono", "Send files to another phone"), 12.5f, Pal.sub)) {
            Dlg(a).title("Bluetooth").message(L.t("Abre una carpeta, mantén presionado los archivos que quieres enviar y toca Más > Enviar por Bluetooth.",
                "Open a folder, long-press the files you want to send and tap More > Send via Bluetooth."))
                .btn(L.t("Abrir almacenamiento", "Open storage")) { a.push(FilesScreen(a, Mode.Folder(Storage.root))) }.show()
        })
        col.addView(net, lp(MATCH, WRAP))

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

        for (i in 0 until col.childCount) col.getChildAt(i).popIn(40L * minOf(i, 10), 20f)
        load()
    }

    private fun section(t: String) = a.label(t, 17f, Pal.text, true).apply {
        layoutParams = lp(MATCH, WRAP).m(4.dp, 22.dp, 0, 10.dp)
    }

    private fun grid3(views: List<View>) {
        var row: LinearLayout? = null
        views.forEachIndexed { i, v ->
            if (i % 3 == 0) { row = a.hbox(); col.addView(row, lp(MATCH, WRAP)) }
            row!!.addView(v, lp(0, MATCH, 1f).m(if (i % 3 == 0) 0 else 5.dp, 0, if (i % 3 == 2) 0 else 5.dp, 10.dp))
        }
        val extra = (3 - views.size % 3) % 3
        repeat(extra) { row!!.addView(View(a), lp(0, 1, 1f).m(l = 5.dp, r = 5.dp)) }
    }

    private fun tile(icon: String, color: Int, title: String, s: TextView, onClick: () -> Unit): View {
        val v = a.vbox().apply {
            background = ripple(round(Pal.card, 20f), 20f); setPadding(14.dp, 14.dp, 10.dp, 14.dp)
            setOnClickListener { onClick() }
        }.press()
        val ic = FrameLayout(a).apply { background = round(color and 0x00FFFFFF or 0x24000000, 14f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic(icon, color)) }, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
        v.addView(ic, lp(42.dp, 42.dp))
        v.addView(fullTitle(title), lp(MATCH, WRAP).m(t = 12.dp))
        s.maxLines = 3; s.ellipsize = null
        v.addView(s, lp(MATCH, WRAP).m(t = 4.dp))
        return v
    }

    /** Nombre completo: hasta 2 líneas, y si una palabra no cabe, la letra se achica un poco (nunca se corta con "...") */
    private fun fullTitle(t: String): TextView = FitTitle(a, t, 14.5f).apply {
        setTextColor(Pal.text); typeface = android.graphics.Typeface.DEFAULT_BOLD; includeFontPadding = true
    }

    private fun catCard(c: Cat): View {
        val s = a.label("…", 11.5f, Pal.sub, lines = 2)
        catViews[c] = s
        return tile(c.icon, c.color, c.title, s) {
            when (c) {
                Cat.DOWNLOADS -> a.push(FilesScreen(a, Mode.Folder(File(Storage.root, "Download"))))
                Cat.APPS -> a.push(AppsScreen(a))
                Cat.IMAGES -> a.push(GalleryScreen(a))
                Cat.AUDIO -> a.push(MusicScreen(a))
                else -> a.push(FilesScreen(a, Mode.Category(c)))
            }
        }
    }

    private fun downloadLink() {
        val et = a.inputField("", "https://...")
        val clip = (a.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString()?.trim()
        if (clip != null && (clip.startsWith("http://") || clip.startsWith("https://"))) et.setText(clip)
        val d = Dlg(a).title(L.t("Descargar desde un enlace", "Download from a link"))
            .message(L.t("Pega el enlace del archivo. Se guarda en Descargas.", "Paste the file link. It's saved to Downloads."))
            .add(et, lp(MATCH, WRAP).m(t = 8.dp))
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Descargar", "Download"), close = false) {
            val url = et.text.toString().trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) { et.error = L.t("Enlace no válido", "Invalid link"); return@btn }
            d.dismiss()
            try {
                val name = android.webkit.URLUtil.guessFileName(url, null, null)
                val req = android.app.DownloadManager.Request(Uri.parse(url))
                    .setTitle(name)
                    .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                (a.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager).enqueue(req)
                Snack.show(view, L.t("Descargando $name (mira la notificación)", "Downloading $name (see the notification)"))
            } catch (e: Exception) { Snack.show(view, L.t("No se pudo descargar", "Couldn't download")) }
        }
        d.show(); et.requestFocus()
    }

    private fun sendUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val dir = File(a.cacheDir, "enviar").apply { deleteRecursively(); mkdirs() }
        val out = ArrayList<File>()
        Ops.run(a, L.t("Preparando", "Preparing"), {
            for (u in uris) {
                var name = "archivo"
                a.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
                val f = Ops.unique(dir, name); a.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }; out.add(f)
            }
        }) { err -> if (err == null) a.push(ShareScreen(a, out)) }
    }

    private fun loadFavs() {
        favBox.removeAllViews()
        val favs = Favs.list()
        if (favs.isEmpty()) return
        favBox.addView(section(L.t("Favoritos", "Favorites")))
        val card = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        if (favs.size > 4) card.addView(a.label(L.t("Ver los ${favs.size} favoritos", "See all ${favs.size} favorites"), 14.5f, Pal.accent, true).apply { setPadding(16.dp, 12.dp, 16.dp, 12.dp); background = ripple(null, 16f); setOnClickListener { a.push(FavsScreen.make(a)) } })
        for (f in favs.take(4)) {
            val r = listRow("starfill", 0xFFF5A524.toInt(), f.name.ifEmpty { f.absolutePath }, a.label(f.absolutePath.removePrefix(Storage.root.absolutePath).ifEmpty { "/" }, 12f, Pal.sub, lines = 1)) {
                Open.smart(a, f)
            }
            r.setOnLongClickListener {
                Dlg(a).title(f.name).btn(L.t("Cancelar", "Cancel"), Pal.sub).btn(L.t("Quitar de favoritos", "Remove from favorites"), Pal.danger) { Favs.remove(f); loadFavs() }.show(); true
            }
            card.addView(r)
        }
        favBox.addView(card, lp(MATCH, WRAP))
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
            background = ripple(if (main) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Pal.accent, Pal.accent2)).apply { cornerRadius = 24f.dp }
            else round(Pal.card, 24f), 24f)
            setPadding(20.dp, 18.dp, 20.dp, 20.dp)
            if (main) elevation = 6f.dp
            setOnClickListener { a.push(TabsScreen(a, root)) }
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
        lastLoad = System.currentTimeMillis()
        loadFavs()
        storageBox.removeAllViews()
        storageBox.addView(storageCard(Storage.root, true), lp(MATCH, WRAP))
        for (sd in Storage.others(a)) storageBox.addView(storageCard(sd, false), lp(MATCH, WRAP).m(t = 10.dp))
        Ops.io.execute {
            for (c in Cat.values()) {
                val (n, s) = Cats.stats(a, c)
                Ops.main.post { catViews[c]?.let { tv -> countUp(tv, n) { (if (c == Cat.APPS) (if (it == 1) "1 app" else "$it apps") else fmtItems(it).lowercase()) + "\n${fmtSize(s)}" } } }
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
        recentTitle.visibility = if (list.isEmpty() || GuestMode.on) View.GONE else View.VISIBLE
        if (GuestMode.on) return   // en modo invitado no se muestra lo último que abriste
        list.filter { FolderLock.visible(it.file) }.forEachIndexed { i, it ->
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
                    else -> if (DocView.canOpen(it.file.name)) ViewerActivity.open(a, it.file) else Open.with(a, it.file)
                }
            }
            box.press()
            recentRow.addView(box, lp(WRAP, WRAP).m(r = 8.dp))
            box.popIn(50L * minOf(i, 8), 12f)
        }
    }

    private var lastLoad = 0L
    override fun resume() {
        // Regresar al inicio no vuelve a contar todo si se contó hace poco (más rápido)
        if (System.currentTimeMillis() - lastLoad < 20_000 && Ops.changed < lastLoad) { loadFavs(); return }
        load()
    }
}

// =================== AJUSTES ===================
class SettingsScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)

    /** Elegir una copia guardada y recuperarla */
    private fun restorePick() {
        val l = Backup.files()
        if (l.isEmpty()) { Dlg(a).title(L.t("No encontré copias", "No backups found")).message(L.t("Pon el archivo BestFiles-ajustes....json en Documents/Best Files o en Download y vuelve a intentar.", "Put the BestFiles-ajustes....json file in Documents/Best Files or Download and try again.")).btn("OK").show(); return }
        val d = Dlg(a).title(L.t("Elige una copia", "Pick a backup"))
        for (f in l.take(8)) d.option("upload", f.name.removePrefix("BestFiles-ajustes-").removeSuffix(".json").replace("auto-", L.t("auto ", "auto "))) {
            val sum = try { Backup.summary(f) } catch (e: Exception) { a.toast(e.message ?: ""); return@option }
            Dlg(a).title(L.t("¿Recuperar esta copia?", "Restore this backup?"))
                .message(sum + "\n\n" + L.t("Tus ajustes actuales se reemplazan por los de la copia.", "Your current settings will be replaced by the backup's."))
                .btn(L.t("Cancelar", "Cancel"), Pal.sub)
                .btn(L.t("Recuperar", "Restore")) {
                    try { Backup.restore(a, f); Adb.disconnect(); a.toast(L.t("Listo. Ajustes recuperados.", "Done. Settings restored.")); a.restyle() }
                    catch (e: Exception) { a.toast(L.t("No se pudo: ", "Couldn't: ") + (e.message ?: "")) }
                }.show()
        }
        d.btn(L.t("Cerrar", "Close"), Pal.sub)
        d.show()
    }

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

        col.addView(head("star", L.t("Color", "Color")))
        val colors = a.hbox().apply { background = round(Pal.card, 18f); setPadding(8.dp, 10.dp, 8.dp, 10.dp); gravity = Gravity.CENTER }
        Pal.ACCENTS.forEachIndexed { i, c ->
            val dot = FrameLayout(a).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); if (i == Prefs.accent) setStroke(3.dp, Pal.text) }
                setOnClickListener { if (i != Prefs.accent) { Prefs.accent = i; a.restyle() } }
            }.press(0.85f)
            if (i == Prefs.accent) dot.addView(ImageView(a).apply { setImageDrawable(Ic("check", Color.WHITE, 2.6f)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
            colors.addView(dot, lp(40.dp, 40.dp).m(l = 6.dp, r = 6.dp))
        }
        col.addView(colors, lp(MATCH, WRAP))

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

        col.addView(head("lock", L.t("Seguridad", "Security")))
        val lc = a.hbox().apply { background = round(Pal.card, 20f); setPadding(16.dp, 8.dp, 8.dp, 8.dp); minimumHeight = 60.dp }
        val ltc = a.vbox()
        ltc.addView(a.label(L.t("Proteger Best Files", "Protect Best Files"), 15.5f, Pal.text), lp(MATCH, WRAP))
        ltc.addView(a.label(L.t("Pide el PIN o la huella al abrir la app (el mismo PIN de la Bóveda)", "Asks for the PIN or fingerprint when opening the app (same PIN as the Vault)"), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 3.dp))
        lc.addView(ltc, lp(0, WRAP, 1f))
        lc.addView(Switch(a).apply {
            isChecked = AppLock.on
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, if (Pal.dark) 0xFFB0B6C2.toInt() else Color.WHITE))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accentSoft or 0x66000000, Pal.line))
            setOnCheckedChangeListener { sw, c -> if (c != AppLock.on) AppLock.toggle(a, c) { ok -> if (sw.isChecked != ok) sw.isChecked = ok; if (ok) Snack.show(view, L.t("Best Files ahora pide el PIN al abrir", "Best Files now asks for the PIN when opened")) } }
        })
        col.addView(lc, lp(MATCH, WRAP))
        val dRow = a.label(L.t("Volver a pedirlo: ", "Ask again: ") + AppLock.delayName(AppLock.delay), 15f, Pal.accent, true).apply { setPadding(16.dp, 14.dp, 16.dp, 14.dp); background = ripple(round(Pal.card, 18f), 18f) }
        dRow.setOnClickListener {
            val d = Dlg(a).title(L.t("¿Cuándo vuelve a pedir el PIN?", "When should it ask again?"))
                .message(L.t("Después de salir de la app. Si apagas la pantalla, lo pide siempre.", "After you leave the app. If you turn off the screen, it always asks."))
            for (s2 in AppLock.delays) d.option("clock", AppLock.delayName(s2), selected = AppLock.delay == s2) { AppLock.delay = s2; dRow.text = L.t("Volver a pedirlo: ", "Ask again: ") + AppLock.delayName(s2) }
            d.btn(L.t("Cerrar", "Close"), Pal.sub).show()
        }
        col.addView(dRow, lp(MATCH, WRAP).m(t = 6.dp))

        col.addView(head("finger", L.t("Bóveda", "Vault")))
        val vc = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        vc.addView(a.label(L.t("Cambiar el PIN", "Change PIN"), 15.5f, Pal.text).apply {
            setPadding(14.dp, 16.dp, 14.dp, 16.dp); background = ripple(null, 16f)
            setOnClickListener { if (Vault.hasPin()) Vault.changePin(a) else Vault.open(a) }
        }, lp(MATCH, WRAP))
        if (Vault.canFinger(a)) {
            val fr = a.hbox().apply { setPadding(14.dp, 8.dp, 8.dp, 8.dp) }
            fr.addView(a.label(L.t("Abrir con huella", "Open with fingerprint"), 15.5f, Pal.text), lp(0, WRAP, 1f))
            fr.addView(Switch(a).apply {
                isChecked = Vault.useFinger
                thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, if (Pal.dark) 0xFFB0B6C2.toInt() else Color.WHITE))
                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accentSoft or 0x66000000, Pal.line))
                setOnCheckedChangeListener { _, c -> Vault.useFinger = c }
            })
            vc.addView(fr, lp(MATCH, WRAP))
        }
        // protección fuerte
        val sr = a.hbox().apply { setPadding(14.dp, 10.dp, 8.dp, 10.dp) }
        val st = a.vbox()
        st.addView(a.label(L.t("Protección fuerte", "Strong protection"), 15.5f, Pal.text), lp(MATCH, WRAP))
        st.addView(a.label(L.t("Ninguna otra app ni la computadora por cable pueden ver la bóveda. Ojo: si desinstalas Best Files, se borra (actualizar no la borra).",
            "No other app or computer over USB can see the vault. Note: uninstalling Best Files deletes it (updating doesn't)."), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 3.dp))
        sr.addView(st, lp(0, WRAP, 1f))
        sr.addView(Switch(a).apply {
            isChecked = Vault.strong
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, if (Pal.dark) 0xFFB0B6C2.toInt() else Color.WHITE))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accentSoft or 0x66000000, Pal.line))
            setOnCheckedChangeListener { sw, c ->
                if (c == Vault.strong) return@setOnCheckedChangeListener
                val go = { Vault.setStrong(a, c) { sw.isChecked = Vault.strong; Snack.show(view, if (Vault.strong) L.t("Bóveda con protección fuerte", "Vault with strong protection") else L.t("Bóveda normal", "Normal vault")) } }
                if (c) Dlg(a).title(L.t("¿Activar protección fuerte?", "Turn on strong protection?"))
                    .message(L.t("Tus archivos de la bóveda se mueven al espacio privado de Best Files. Otras apps y la computadora no los podrán ver.\n\nImportante: si algún día desinstalas Best Files, saca antes tus archivos de la bóveda.",
                        "Your vault files move into Best Files' private space. Other apps and computers won't see them.\n\nImportant: if you ever uninstall Best Files, move your files out of the vault first."))
                    .btn(L.t("Cancelar", "Cancel"), Pal.sub) { sw.isChecked = false }
                    .btn(L.t("Activar", "Turn on")) { go() }.show()
                else go()
            }
        })
        vc.addView(sr, lp(MATCH, WRAP))
        col.addView(vc, lp(MATCH, WRAP))

        // explorador predeterminado y aviso de descargas
        col.addView(head("download", L.t("Explorador predeterminado", "Default file manager")))
        val dc = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        dc.addView(a.hbox().apply {
            setPadding(12.dp, 12.dp, 12.dp, 12.dp); background = ripple(null, 16f)
            addView(ImageView(a).apply { setImageDrawable(Ic("folder", Pal.accent)) }, lp(22.dp, 22.dp).m(r = 14.dp))
            val c = a.vbox(); c.addView(a.label(L.t("Abrir mis descargas con Best Files", "Open my downloads with Best Files"), 15.5f, Pal.text), lp(MATCH, WRAP))
            c.addView(a.label(if (DefaultApp.isDefault(a)) L.t("Activado: las descargas se abren aquí", "On: downloads open here") else L.t("Toca para dejarlo como predeterminado", "Tap to make it the default"), 12.5f, if (DefaultApp.isDefault(a)) Pal.accent else Pal.sub), lp(MATCH, WRAP).m(t = 2.dp))
            addView(c, lp(0, WRAP, 1f))
            addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(18.dp, 18.dp))
            setOnClickListener { DefaultApp.show(a) }
        }, lp(MATCH, WRAP))
        val nr = a.hbox().apply { setPadding(12.dp, 8.dp, 8.dp, 8.dp) }
        val nt = a.vbox()
        nt.addView(a.label(L.t("Avisarme cuando termine una descarga", "Notify me when a download finishes"), 15.5f, Pal.text), lp(MATCH, WRAP))
        nt.addView(a.label(L.t("Tocas el aviso y se abre en Best Files", "Tap the notification to open it in Best Files"), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 2.dp))
        nr.addView(nt, lp(0, WRAP, 1f))
        nr.addView(Switch(a).apply {
            isChecked = DlNotify.on
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, if (Pal.dark) 0xFFB0B6C2.toInt() else Color.WHITE))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accentSoft or 0x66000000, Pal.line))
            setOnCheckedChangeListener { _, c ->
                DlNotify.on = c
                if (c) Prefs.sp.edit().putLong("dln_since", System.currentTimeMillis()).apply()
                TempMedia.stop(a); TempMedia.start(a)
                if (c && android.os.Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 82)
            }
        })
        dc.addView(nr, lp(MATCH, WRAP))
        col.addView(dc, lp(MATCH, WRAP))

        // aviso de memoria llena
        col.addView(head("chart", L.t("Memoria del teléfono", "Phone storage")))
        val mc = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        val mr = a.hbox().apply { setPadding(12.dp, 8.dp, 8.dp, 8.dp) }
        val mt = a.vbox()
        val (free, total) = StorageAlert.space()
        mt.addView(a.label(L.t("Avisarme si se está llenando", "Warn me when it's filling up"), 15.5f, Pal.text), lp(MATCH, WRAP))
        mt.addView(a.label(L.t("Cuando quede menos del 10 % o menos de 3 GB. Ahora: ", "When less than 10% or 3 GB is left. Now: ") + fmtSize(free) + L.t(" libres de ", " free of ") + fmtSize(total), 12.5f, if (StorageAlert.low(free, total)) Pal.danger else Pal.sub), lp(MATCH, WRAP).m(t = 2.dp))
        mr.addView(mt, lp(0, WRAP, 1f))
        mr.addView(Switch(a).apply {
            isChecked = StorageAlert.on
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, if (Pal.dark) 0xFFB0B6C2.toInt() else Color.WHITE))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accentSoft or 0x66000000, Pal.line))
            setOnCheckedChangeListener { _, c -> StorageAlert.on = c; StorageAlert.schedule(a); if (c) Ops.io.execute { StorageAlert.check(a) } }
        })
        mc.addView(mr, lp(MATCH, WRAP))
        col.addView(mc, lp(MATCH, WRAP))

        // copia de los ajustes
        col.addView(head("upload", L.t("Copia de tus ajustes", "Backup of your settings")))
        val bc = a.vbox().apply { background = round(Pal.card, 20f); setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        fun brow(icon: String, t: String, sub: String, on: () -> Unit) = a.hbox().apply {
            setPadding(12.dp, 12.dp, 12.dp, 12.dp); background = ripple(null, 16f)
            addView(ImageView(a).apply { setImageDrawable(Ic(icon, Pal.accent)) }, lp(22.dp, 22.dp).m(r = 14.dp))
            val c = a.vbox(); c.addView(a.label(t, 15.5f, Pal.text), lp(MATCH, WRAP)); c.addView(a.label(sub, 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 2.dp)); addView(c, lp(0, WRAP, 1f))
            setOnClickListener { on() }
        }
        bc.addView(brow("upload", L.t("Guardar copia ahora", "Back up now"), L.t("Escenas, horarios, TVs, barra, favoritos, etiquetas y la conexión con la TV. Va a Documents/Best Files", "Scenes, schedules, TVs, soundbar, favorites, tags and the TV connection. Goes to Documents/Best Files")) {
            Ops.io.execute { val r = try { Backup.export(a) } catch (e: Exception) { null }; Ops.main.post {
                if (r == null) a.toast(L.t("No se pudo guardar", "Couldn't save")) else Snack.show(view, L.t("Copia guardada: ", "Backup saved: ") + r.name, L.t("Compartir", "Share")) { Open.share(a, listOf(r)) } } }
        }, lp(MATCH, WRAP))
        bc.addView(brow("clouddl", L.t("Recuperar desde una copia", "Restore from a backup"), L.t("Para un teléfono nuevo o si reinstalaste la app", "For a new phone or after reinstalling")) { restorePick() }, lp(MATCH, WRAP))
        val ar = a.hbox().apply { setPadding(12.dp, 8.dp, 8.dp, 8.dp) }
        val at = a.vbox()
        at.addView(a.label(L.t("Copia automática cada semana", "Automatic weekly backup"), 15.5f, Pal.text), lp(MATCH, WRAP))
        val last = Prefs.sp.getLong("lastBackup", 0L)
        at.addView(a.label(if (last == 0L) L.t("Todavía no hay copias", "No backups yet") else L.t("Última: ", "Last: ") + fmtDate(last), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 2.dp))
        ar.addView(at, lp(0, WRAP, 1f))
        ar.addView(Switch(a).apply {
            isChecked = Prefs.sp.getBoolean("autoBackup", true)
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accent, if (Pal.dark) 0xFFB0B6C2.toInt() else Color.WHITE))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Pal.accentSoft or 0x66000000, Pal.line))
            setOnCheckedChangeListener { _, c -> Prefs.sp.edit().putBoolean("autoBackup", c).apply() }
        })
        bc.addView(ar, lp(MATCH, WRAP))
        col.addView(bc, lp(MATCH, WRAP))
        col.addView(info(L.t("Para cambiar de teléfono: guarda una copia, pásala al teléfono nuevo (por ejemplo con \"Pasar a otro teléfono\") y tócala en Recuperar. Los archivos de la bóveda no van en la copia.",
            "To switch phones: save a backup, move it to the new phone (e.g. with \"Send to another phone\") and pick it in Restore. Vault files aren't included.")))

        col.addView(head("trash", L.t("Papelera", "Trash")))
        col.addView(info(L.t("Lo que borras va a la papelera. Se vacía sola después del tiempo que escojas, y un día antes te aviso. Puedes recuperarlo antes.",
            "Deleted files go to the trash. It empties itself after the time you choose, and I'll warn you a day before. You can restore them before that.")))
        val tdRow = a.label(L.t("Vaciar sola después de: ", "Empty automatically after: ") + Trash.daysName(Trash.DAYS), 15f, Pal.accent, true).apply { setPadding(16.dp, 14.dp, 16.dp, 14.dp); background = ripple(round(Pal.card, 18f), 18f) }
        tdRow.setOnClickListener {
            val d = Dlg(a).title(L.t("Vaciar la papelera sola", "Empty the trash automatically"))
            for (n in Trash.choices) d.option("clock", Trash.daysName(n), selected = Trash.DAYS == n) { Prefs.sp.edit().putInt("trash_days", n).apply(); StorageAlert.schedule(a); tdRow.text = L.t("Vaciar sola después de: ", "Empty automatically after: ") + Trash.daysName(n) }
            d.btn(L.t("Cerrar", "Close"), Pal.sub).show()
        }
        col.addView(tdRow, lp(MATCH, WRAP).m(t = 6.dp))

        col.addView(head("help", L.t("Ayuda", "Help")))
        col.addView(a.hbox().apply {
            background = ripple(round(Pal.card, 20f), 20f); setPadding(18.dp, 16.dp, 14.dp, 16.dp)
            addView(a.label(L.t("Guía paso a paso de todas las funciones", "Step-by-step guide to every feature"), 15f, Pal.text), lp(0, WRAP, 1f))
            addView(ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(18.dp, 18.dp))
            setOnClickListener { a.push(GuideScreen(a)) }
        }, lp(MATCH, WRAP))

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
        background = round(Pal.card, 20f); setPadding(18.dp, 16.dp, 18.dp, 16.dp); setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp)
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


/** Texto que se achica solo (antes de dibujarse) para caber en 2 líneas sin partir palabras */
class FitTitle(c: Context, t: String, private val maxSp: Float) : TextView(c) {
    init {
        text = t; maxLines = 2; ellipsize = null; breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
        if (android.os.Build.VERSION.SDK_INT >= 29) hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        textSize = maxSp
    }
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        if (w > 0 && MeasureSpec.getMode(wSpec) != MeasureSpec.UNSPECIFIED) {
            val sp = resources.displayMetrics.scaledDensity
            val s = text.toString(); val longest = s.split(' ').maxByOrNull { it.length } ?: s
            val pt = android.text.TextPaint(paint)
            var size = maxSp; pt.textSize = size * sp
            while (size > 10.5f && (pt.measureText(longest) > w || android.text.StaticLayout.Builder.obtain(s, 0, s.length, pt, w).build().lineCount > 2)) { size -= 0.5f; pt.textSize = size * sp }
            if (kotlin.math.abs(textSize - size * sp) > 0.1f) super.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * sp)
        }
        super.onMeasure(wSpec, hSpec)
    }
}
