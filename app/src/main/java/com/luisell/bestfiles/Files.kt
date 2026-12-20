package com.luisell.bestfiles

import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.AlphaAnimation
import android.view.animation.AnimationSet
import android.view.animation.DecelerateInterpolator
import android.view.animation.LayoutAnimationController
import android.view.animation.OvershootInterpolator
import android.view.animation.TranslateAnimation
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

sealed class Mode {
    class Folder(val start: File, val rootLabel: String? = null) : Mode()
    class Category(val cat: Cat) : Mode()
    object Search : Mode()
    object TrashBin : Mode()
    class Finder(val find: Find) : Mode()
    /** days != null: galería de fotos (cuadrícula sin nombres, agrupada por día; la fecha de cada foto por su ruta) */
    class Items(val title: String, val items: List<FItem>, val days: Map<String, Long>? = null) : Mode()
}

/** Pantalla de archivos: carpetas, categorías, búsqueda y papelera */
class FilesScreen(a: MainActivity, val mode: Mode, val dual: Boolean = false) : Screen(a) {
    var other: FilesScreen? = null
    var tabs: TabsScreen? = null
    var onDir: ((File) -> Unit)? = null
    private val isVault get() = mode is Mode.Folder && mode.start.absolutePath == Vault.path
    override val view = FrameLayout(a)
    private val ctx = a
    private val main = ctx.vbox()
    private val bar = ctx.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
    private val selBarTop = ctx.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp; visibility = View.GONE }
    private val title = ctx.label("", 20f, Pal.text, true, 1)
    /** Galería de fotos por día (fotos de un lugar) */
    private val gallery: Map<String, Long>? = (mode as? Mode.Items)?.days
    fun setTitle(t: String) { title.text = t }
    private val sub = ctx.label("", 12.5f, Pal.sub, lines = 1)
    private val selCount = ctx.label("", 19f, Pal.text, true, 1)
    private val crumbs = ctx.hbox().apply { setPadding(14.dp, 0, 14.dp, 0) }
    private val crumbScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(crumbs) }
    private val rv = RecyclerView(ctx)
    private val empty = ctx.vbox().apply { gravity = Gravity.CENTER; visibility = View.GONE }
    private val emptyIcon = ImageView(ctx)
    private val emptyText = ctx.label("", 15f, Pal.sub).apply { gravity = Gravity.CENTER }
    private val loading = ProgressBar(ctx).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent); visibility = View.GONE }
    private val selBar = ctx.hbox().apply { background = round(Pal.card, 24f); elevation = 12f.dp; setPadding(6.dp, 6.dp, 6.dp, 6.dp); visibility = View.GONE }
    private val pasteBar = ctx.hbox().apply { background = round(Pal.card, 24f); elevation = 12f.dp; setPadding(16.dp, 8.dp, 8.dp, 8.dp); visibility = View.GONE }
    private val pasteText = ctx.label("", 14.5f, Pal.text, true, 2)
    private val fab = ImageView(ctx)
    private var searchField: android.widget.EditText? = null
    private var searchSpin: ProgressBar? = null

    var dir: File? = null
    private var renameBtn: View? = null
    private var gen = 0
    private val scrollMemory = HashMap<String, Pair<Int, Int>>()
    private val adapter: FileAdapter = FileAdapter({ it, p -> click(it, p) }, { it, p -> longClick(it, p) }, if (mode is Mode.TrashBin) ::trashSub else if (mode is Mode.Search) ::searchSub
        else if (mode is Mode.Finder && mode.find != Find.RECENT) ::findSub else null)

    private val isFolder get() = mode is Mode.Folder
    private val isTrash get() = mode is Mode.TrashBin
    private val isCat get() = mode is Mode.Category
    private val sortKey get() = if (isCat) "c_" else ""
    private var sortBy: Int
        get() = Prefs.sp.getInt(sortKey + "sortBy", if (isCat) 1 else 0); set(v) = Prefs.sp.edit().putInt(sortKey + "sortBy", v).apply()
    private var sortDesc: Boolean
        get() = Prefs.sp.getBoolean(sortKey + "sortDesc", isCat); set(v) = Prefs.sp.edit().putBoolean(sortKey + "sortDesc", v).apply()
    private var grid: Boolean
        get() = when (mode) {
            is Mode.Items -> mode.days != null || Prefs.grid
            is Mode.Category -> Prefs.sp.getBoolean("grid_" + mode.cat.name, mode.cat == Cat.IMAGES || mode.cat == Cat.VIDEOS)
            is Mode.Finder -> Prefs.sp.getBoolean("grid_f_" + mode.find.name, mode.find == Find.HIDDEN)
            else -> Prefs.grid
        }
        set(v) {
            when (mode) {
                is Mode.Items -> if (mode.days == null) Prefs.grid = v
                is Mode.Category -> Prefs.sp.edit().putBoolean("grid_" + mode.cat.name, v).apply()
                is Mode.Finder -> Prefs.sp.edit().putBoolean("grid_f_" + mode.find.name, v).apply()
                else -> Prefs.grid = v
            }
        }

    init {
        view.setBackgroundColor(Pal.bg)
        view.addView(main, FrameLayout.LayoutParams(MATCH, MATCH))
        buildBar()
        main.addView(bar, lp(MATCH, WRAP))
        main.addView(selBarTop, lp(MATCH, WRAP))
        if (mode !is Mode.Search && gallery == null) main.addView(buildFilter(), lp(MATCH, WRAP).m(l = 14.dp, r = 14.dp, b = 6.dp))
        if (isFolder) main.addView(crumbScroll, lp(MATCH, 36.dp).m(b = 4.dp))
        if (mode is Mode.Search) buildSearch()
        val content = FrameLayout(ctx)
        content.addView(rv, FrameLayout.LayoutParams(MATCH, MATCH))
        empty.addView(emptyIcon, lp(64.dp, 64.dp))
        empty.addView(emptyText, lp(WRAP, WRAP).m(t = 14.dp))
        content.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH).apply { bottomMargin = 80.dp })
        content.addView(loading, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        main.addView(content, lp(MATCH, 0, 1f))

        rv.clipToPadding = false
        rv.setPadding(8.dp, 0, 8.dp, 110.dp)
        rv.adapter = adapter
        adapter.onThumb = { it, _ -> rv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); peek(it) }
        if (!isTrash && Prefs.sp.getBoolean("quicklook", true)) adapter.onQuick = { _, p ->
            rv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            QuickLook(a, adapter.items.toList(), p, { f -> val i = adapter.items.indexOfFirst { it.path == f.path }; if (i >= 0) toggle(f, i) }) { f -> selectFile(f.file, true) }
        }
        // marcar deslizando el dedo
        rv.post { rv.addOnItemTouchListener(drag) }
        rv.itemAnimator?.changeDuration = 120
        val set = AnimationSet(true).apply {
            addAnimation(AlphaAnimation(0f, 1f)); addAnimation(TranslateAnimation(0f, 0f, 18f.dp, 0f))
            duration = 300; interpolator = DecelerateInterpolator(2f)
        }
        rv.layoutAnimation = LayoutAnimationController(set, 0.06f)
        applyLayout()

        // barra de selección (abajo)
        view.addView(selBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(12.dp, 0, 12.dp, 14.dp) })
        buildSelBar()
        // barra de pegar
        pasteBar.addView(ImageView(ctx).apply { setImageDrawable(Ic("paste", Pal.accent)) }, lp(22.dp, 22.dp).m(r = 12.dp))
        pasteBar.addView(pasteText, lp(0, WRAP, 1f))
        pasteBar.addView(ctx.label(L.t("Cancelar", "Cancel"), 14.5f, Pal.sub, true).apply {
            setPadding(12.dp, 12.dp, 12.dp, 12.dp); background = ripple(null, 14f)
            setOnClickListener { a.clip = null; updatePasteBar() }
        })
        pasteBar.addView(ctx.label(L.t("Pegar aquí", "Paste here"), 14.5f, Color.WHITE, true).apply {
            setPadding(16.dp, 12.dp, 16.dp, 12.dp); background = ripple(round(Pal.accent, 16f), 16f)
            setOnClickListener { paste() }; press()
        }, lp(WRAP, WRAP).m(l = 4.dp))
        view.addView(pasteBar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(12.dp, 0, 12.dp, 14.dp) })
        // botón flotante: carpeta nueva
        if (isFolder && !dual) {
            fab.setImageDrawable(Ic("newfolder", Color.WHITE, 2f))
            fab.setPadding(16.dp, 16.dp, 16.dp, 16.dp)
            fab.background = ripple(round(Pal.accent, 20f), 20f)
            fab.elevation = 8f.dp
            fab.setOnClickListener { newFolder() }
            fab.press(0.88f)
            view.addView(fab, FrameLayout.LayoutParams(58.dp, 58.dp, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, 20.dp, 22.dp) })
            fab.scaleX = 0f; fab.scaleY = 0f
            fab.animate().scaleX(1f).scaleY(1f).setStartDelay(250).setDuration(400).setInterpolator(OvershootInterpolator(2f)).start()
        }

        when (mode) {
            is Mode.Folder -> loadFolder(mode.start, 1)
            is Mode.Category -> loadCategory(true)
            is Mode.TrashBin -> loadTrash(true)
            is Mode.Search -> showEmpty("search", L.t("Escribe para buscar en todo el teléfono", "Type to search your whole phone"))
            is Mode.Finder -> loadFind(true)
            is Mode.Items -> { adapter.setItems(mode.items); itemsSub(); rv.scheduleLayoutAnimation() }
        }
        updatePasteBar()
    }

    // ---------- Barra de arriba ----------
    private fun buildBar() {
        bar.addView(ctx.iconBtn("back") { a.onBackPressed() })
        val col = ctx.vbox()
        col.addView(title, lp(MATCH, WRAP)); col.addView(sub, lp(MATCH, WRAP).m(t = 3.dp))
        bar.addView(col, lp(0, WRAP, 1f).m(l = 4.dp))
        when (mode) {
            is Mode.Folder -> {
                bar.addView(ctx.iconBtn("search") { a.push(FilesScreen(a, Mode.Search)) })
                bar.addView(ctx.iconBtn(if (grid) "list" else "grid") { toggleGrid(it as ImageView) })
                bar.addView(ctx.iconBtn("more") { v ->
                    PopMenu.show(v, listOf(
                        PopMenu.Item("newfolder", L.t("Carpeta nueva", "New folder")) { newFolder() },
                        PopMenu.Item("sort", L.t("Ordenar", "Sort")) { sortDialog() },
                        PopMenu.Item("eye", if (Prefs.hidden) L.t("Ocultar archivos ocultos", "Hide hidden files") else L.t("Ver archivos ocultos", "Show hidden files")) {
                            Prefs.hidden = !Prefs.hidden; dir?.let { loadFolder(it, 0) }
                        },
                        PopMenu.Item("selall", L.t("Seleccionar todo", "Select all")) { selectAll() },
                        PopMenu.Item("text", L.t("Archivo de texto nuevo", "New text file")) { newText() },
                        PopMenu.Item("chart", L.t("Analizar espacio aquí", "Analyze space here")) { dir?.let { a.push(AnalyzerScreen(a, it)) } },
                    ) + (if (dual) listOf(PopMenu.Item("copies", L.t("Comparar con el otro panel", "Compare with the other pane")) { val x = dir; val y = other?.dir; if (x != null && y != null && x.absolutePath != y.absolutePath) a.push(CompareScreen(a, x, y)) else a.toast(L.t("Los dos paneles están en la misma carpeta", "Both panes are in the same folder")) })
                        else listOf(PopMenu.Item("dual", L.t("Doble panel", "Dual pane")) { dir?.let { a.push(DualScreen(a, it, Storage.root)) } })) + listOf(
                        PopMenu.Item(if (dir?.let { Favs.has(it) } == true) "starfill" else "star",
                            if (dir?.let { Favs.has(it) } == true) L.t("Quitar de favoritos", "Remove from favorites") else L.t("Agregar a favoritos", "Add to favorites")) {
                            dir?.let { d -> if (Favs.has(d)) { Favs.remove(d); Snack.show(view, L.t("Quitada de favoritos", "Removed from favorites")) } else { Favs.add(d); Snack.show(view, L.t("Agregada a favoritos", "Added to favorites")) } }
                        },
                    ))
                })
            }
            is Mode.Finder -> {
                bar.addView(ctx.iconBtn(if (grid) "list" else "grid") { toggleGrid(it as ImageView) })
                if (mode.find == Find.DUPES || mode.find == Find.SIMILAR || mode.find == Find.EMPTY) bar.addView(ctx.iconBtn("more") { v ->
                    PopMenu.show(v, listOf(
                        if (mode.find == Find.DUPES) PopMenu.Item("selall", L.t("Seleccionar las copias (deja la original)", "Select copies (keep the original)")) { selectCopies() }
                        else if (mode.find == Find.SIMILAR) PopMenu.Item("selall", L.t("Seleccionar las parecidas (deja la mejor de cada grupo)", "Select similar ones (keep the best of each group)")) { selectCopies() }
                        else PopMenu.Item("selall", L.t("Seleccionar todas", "Select all")) { selectAll() },
                        PopMenu.Item("help", L.t("¿Cómo funciona?", "How does it work?")) { a.push(GuideScreen(a, "clean")) },
                    ))
                })
            }
            is Mode.Category -> {
                bar.addView(ctx.iconBtn("sort") { sortDialog() })
                bar.addView(ctx.iconBtn(if (grid) "list" else "grid") { toggleGrid(it as ImageView) })
            }
            is Mode.TrashBin -> bar.addView(ctx.iconBtn("more") { v ->
                PopMenu.show(v, listOf(
                    PopMenu.Item("selall", L.t("Seleccionar todo", "Select all")) { selectAll() },
                    PopMenu.Item("clock", L.t("Vaciar sola después de...", "Empty automatically after...")) { trashDays() },
                    PopMenu.Item("trash", L.t("Vaciar papelera", "Empty trash"), Pal.danger) { emptyTrash() },
                ))
            })
            is Mode.Items -> if (mode.days != null) bar.addView(ctx.iconBtn("play") { val fs = adapter.items.filter { it.file.exists() }.map { it.file }; if (fs.isNotEmpty()) ViewerActivity.open(a, fs[0], list = fs) })
            is Mode.Search -> {}
        }
        title.text = when (mode) {
            is Mode.Category -> mode.cat.title
            is Mode.Search -> L.t("Buscar", "Search")
            is Mode.TrashBin -> L.t("Papelera", "Trash")
            is Mode.Finder -> mode.find.title
            is Mode.Items -> mode.title
            else -> ""
        }
        if (isTrash) sub.text = if (Trash.DAYS == 0) L.t("No se vacía sola", "Never empties itself") else L.t("Lo borrado se queda aquí ${Trash.DAYS} días", "Deleted items stay here for ${Trash.DAYS} days")

        selBarTop.addView(ctx.iconBtn("close") { exitSelection() })
        selBarTop.addView(selCount, lp(0, WRAP, 1f).m(l = 6.dp))
        selBarTop.addView(ctx.iconBtn("selall") { if (adapter.selected.size == adapter.items.size) exitSelection() else selectAll() })
    }

    private fun buildSearch() {
        val box = ctx.hbox().apply { background = round(Pal.card, 18f); setPadding(14.dp, 0, 8.dp, 0) }
        box.addView(ImageView(ctx).apply { setImageDrawable(Ic("search", Pal.sub)) }, lp(20.dp, 20.dp))
        val et = ctx.inputField("", L.t("Nombre del archivo", "File name")).apply {
            background = null; setPadding(12.dp, 15.dp, 8.dp, 15.dp); imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        box.addView(et, lp(0, WRAP, 1f))
        val spin = ProgressBar(ctx).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(Pal.accent); visibility = View.INVISIBLE }
        box.addView(spin, lp(22.dp, 22.dp).m(r = 6.dp))
        main.addView(box, lp(MATCH, WRAP).m(14.dp, 0, 14.dp, 4.dp))
        val inside = ctx.checkRow(L.t("Buscar también dentro de los documentos (PDF, Word, Excel, texto)", "Also search inside documents (PDF, Word, Excel, text)"), Prefs.sp.getBoolean("searchInside", false))
        inside.textSize = 13f
        inside.setOnCheckedChangeListener { _, c -> Prefs.sp.edit().putBoolean("searchInside", c).apply(); search(et.text.toString().trim()) }
        main.addView(inside, lp(MATCH, WRAP).m(14.dp, 0, 14.dp, 4.dp))
        searchField = et; searchSpin = spin
        val run = Runnable { search(et.text.toString().trim()) }
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { et.removeCallbacks(run); et.postDelayed(run, 350) }
        })
        et.postDelayed({
            et.requestFocus()
            (ctx.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(et, 0)
        }, 300)
    }

    private fun toggleGrid(btn: ImageView) {
        grid = !grid
        btn.setImageDrawable(Ic(if (grid) "list" else "grid", Pal.text))
        btn.animate().rotationBy(180f).setDuration(300).start()
        applyLayout()
        rv.scheduleLayoutAnimation()
    }

    private fun applyLayout() {
        adapter.grid = grid
        if (gallery != null) {
            adapter.photoGrid = true
            val g = GalleryDays(ctx, 3, { adapter.items }) { f -> gallery[f.path] ?: f.modified }
            rv.layoutManager = GridLayoutManager(ctx, 3).apply { spanSizeLookup = g.spans }
            rv.addItemDecoration(g)
            rv.setPadding(10.dp, 0, 10.dp, 110.dp)
            adapter.notifyDataSetChanged()
            return
        }
        val w = ctx.resources.displayMetrics.widthPixels / ctx.resources.displayMetrics.density
        rv.layoutManager = if (grid) GridLayoutManager(ctx, maxOf(3, (w / 118).toInt())) else LinearLayoutManager(ctx)
        adapter.notifyDataSetChanged()
    }

    private fun itemsSub() {
        val l = adapter.all
        sub.text = if (gallery != null) (if (l.size == 1) L.t("1 foto", "1 photo") else L.t("${l.size} fotos", "${l.size} photos")) + "  ·  " + fmtSize(l.sumOf { it.size })
            else fmtItems(l.size) + "  ·  " + fmtSize(l.sumOf { it.size })
    }

    // ---------- Cargar ----------
    private fun sorted(l: List<FItem>): List<FItem> {
        val cmp: Comparator<FItem> = when (sortBy) {
            1 -> compareBy { it.modified }
            2 -> compareBy { if (it.isDir) it.count.toLong() else it.size }
            3 -> compareBy<FItem> { extOf(it.name) }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            else -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val pins = Pins.all()
        return l.sortedWith(compareBy<FItem> { it.path !in pins }.thenBy { !it.isDir }.then(if (sortDesc) cmp.reversed() else cmp))
    }

    private fun saveScroll() {
        val d = dir ?: return
        val lm = rv.layoutManager as? LinearLayoutManager ?: return
        val pos = lm.findFirstVisibleItemPosition()
        val top = rv.getChildAt(0)?.top ?: 0
        scrollMemory[d.absolutePath] = pos to top
    }

    private fun showLoadingSoon(g: Int) {
        rv.postDelayed({ if (g == gen && loading.visibility != View.VISIBLE && adapter.items.isEmpty()) loading.visibility = View.VISIBLE }, 250)
    }

    /** dirAnim: 1 = entrar, -1 = salir, 0 = solo refrescar */
    fun loadFolder(d: File, dirAnim: Int) {
        // modo invitado: esta carpeta está escondida
        if (GuestMode.hides(d)) { a.toast(L.t("No disponible en modo invitado", "Not available in guest mode")); if (dir == null) a.pop(); return }
        // carpeta protegida: primero el PIN o la huella
        if (FolderLock.needs(d)) { FolderLock.ask(a, d, { loadFolder(d, dirAnim) }) { if (dir == null) a.pop() }; return }
        // al cambiar de carpeta se limpia la búsqueda de esta sección
        filterField?.let { if (it.text.isNotEmpty() && dir != d) it.setText("") }
        val g = ++gen
        showLoadingSoon(g)
        Ops.io.execute {
            val raw = d.listFiles() ?: emptyArray()
            val list = raw.filter { Prefs.hidden || !it.name.startsWith(".") }.map { f ->
                FItem(f).also { if (it.isDir) it.count = f.list()?.let { arr -> if (Prefs.hidden) arr.size else arr.count { n -> !n.startsWith(".") } } ?: 0 }
            }
            val s = sorted(list)
            Ops.main.post {
                if (g != gen) return@post
                loading.visibility = View.GONE
                dir = d
                onDir?.invoke(d)
                adapter.setItems(s)
                val rl = (mode as? Mode.Folder)?.rootLabel
                title.text = if (rl != null && d.absolutePath == (mode as Mode.Folder).start.absolutePath) rl
                    else if (d.absolutePath == Storage.rootOf(d, ctx).absolutePath) Storage.label(d, ctx) else d.name
                sub.text = fmtItems(s.size)
                updateCrumbs()
                if (s.isEmpty()) showEmpty("folder", L.t("Esta carpeta está vacía", "This folder is empty")) else hideEmpty()
                when (dirAnim) {
                    1 -> { rv.scrollToPosition(0); rv.scheduleLayoutAnimation() }
                    -1 -> {
                        scrollMemory[d.absolutePath]?.let { (p, t) -> (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(p, t) }
                        rv.translationX = (-30f).dp; rv.alpha = 0.3f
                        rv.animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
                    }
                }
            }
        }
    }

    private fun loadCategory(first: Boolean) {
        val cat = (mode as Mode.Category).cat
        val g = ++gen
        showLoadingSoon(g)
        Ops.io.execute {
            val l = sorted(Cats.query(ctx, cat).filter { it.file.exists() })
            Ops.main.post {
                if (g != gen) return@post
                loading.visibility = View.GONE
                adapter.setItems(l)
                sub.text = fmtItems(l.size) + "  ·  " + fmtSize(l.sumOf { it.size })
                if (l.isEmpty()) showEmpty(cat.icon, L.t("No hay archivos aquí", "No files here")) else hideEmpty()
                if (first) rv.scheduleLayoutAnimation()
            }
        }
    }

    private fun loadTrash(first: Boolean) {
        val g = ++gen
        Ops.io.execute {
            val l = Trash.load().sortedByDescending { it.time }.map { FItem(it.file, it.name, it.isDir, it.size, it.time, extra = it) }
            Ops.main.post {
                if (g != gen) return@post
                adapter.setItems(l)
                if (l.isEmpty()) showEmpty("trash", L.t("La papelera está vacía", "Trash is empty")) else hideEmpty()
                if (first) rv.scheduleLayoutAnimation()
            }
        }
    }

    private fun loadFind(first: Boolean) {
        val f = (mode as Mode.Finder).find
        val g = ++gen
        if (first) {
            loading.visibility = View.VISIBLE
            sub.text = if (f == Find.RECENT) "" else L.t("Buscando en todo el teléfono...", "Searching the whole phone...")
        }
        Ops.io.execute {
            val l = Finder.load(ctx, f) { g != gen }
            Ops.main.post {
                if (g != gen) return@post
                loading.visibility = View.GONE
                adapter.setItems(l)
                sub.text = fmtItems(l.size) + "  ·  " + fmtSize(l.sumOf { it.size })
                if (l.isEmpty()) showEmpty(f.icon, when (f) {
                    Find.LARGE -> L.t("No hay archivos de más de 10 MB", "No files over 10 MB")
                    Find.HIDDEN -> L.t("No se encontró multimedia oculta", "No hidden media found")
                    Find.DUPES -> L.t("No hay archivos repetidos", "No duplicate files")
                    Find.SIMILAR -> L.t("No hay fotos parecidas", "No similar photos")
                    Find.EMPTY -> L.t("No hay carpetas vacías", "No empty folders")
                    Find.LOCKED -> L.t("No hay archivos cifrados.\nSelecciona archivos y toca Más > Cifrar.", "No encrypted files.\nSelect files and tap More > Encrypt.")
                    else -> L.t("No hay archivos recientes", "No recent files")
                }) else hideEmpty()
                if (first) rv.scheduleLayoutAnimation()
            }
        }
    }

    private fun findSub(it: FItem): String = when (it.extra) {
        is Int -> L.t("Grupo ${it.extra}", "Group ${it.extra}") + "  ·  " + fmtSize(it.size) + "  ·  " + searchSub(it)
        else -> if (it.isDir) searchSub(it) else fmtSize(it.size) + "  ·  " + searchSub(it)
    }

    /** Duplicados: selecciona todo menos el primero (el más viejo) de cada grupo */
    private fun selectCopies() {
        if (!adapter.selecting) startSelection()
        adapter.selected.clear()
        val seen = HashSet<Any?>()
        for (x in adapter.items) { if (!seen.add(x.extra)) adapter.selected.add(x.path) }
        adapter.notifyItemRangeChanged(0, adapter.items.size, "sel")
        if (adapter.selected.isEmpty()) exitSelection() else updateSel()
    }

    private fun search(q: String) {
        val g = ++gen
        adapter.setItems(emptyList())
        if (q.isEmpty()) { searchSpin?.visibility = View.INVISIBLE; showEmpty("search", L.t("Escribe para buscar en todo el teléfono", "Type to search your whole phone")); return }
        hideEmpty()
        searchSpin?.visibility = View.VISIBLE
        val roots = listOf(Storage.root) + Storage.others(ctx)
        val qq = q.lowercase()
        val qn = norm(q)
        val inside = Prefs.sp.getBoolean("searchInside", false)
        val words = ContentIndex.normText(q).split(Regex("\\s+")).filter { it.isNotBlank() }
        ContentIndex.init(ctx)
        Ops.io.execute {
            var docs = 0; var lastNote = 0L
            val batch = ArrayList<FItem>()
            var last = System.currentTimeMillis()
            var total = 0
            val trash = Trash.dir.absolutePath
            fun flush() {
                if (batch.isEmpty()) return
                val copy = ArrayList(batch); batch.clear()
                Ops.main.post {
                    if (g != gen) return@post
                    adapter.appendItems(copy)
                    sub.text = fmtItems(adapter.all.size)
                }
            }
            val stack = ArrayDeque<File>(); stack.addAll(roots)
            while (stack.isNotEmpty() && g == gen && total < 3000) {
                val d = stack.removeLast()
                val p = d.absolutePath
                if (p.endsWith("/Android/data") || p.endsWith("/Android/obb") || p == trash || p == Vault.path) continue
                for (f in d.listFiles() ?: continue) {
                    if (!Prefs.hidden && f.name.startsWith(".")) continue
                    val isDir = f.isDirectory
                    if (isDir) stack.add(f)
                    if (norm(f.name).contains(qn)) { batch.add(FItem(f, isDir = isDir)); total++ }
                    else if (inside && !isDir && extOf(f.name) in ContentIndex.EXT && words.isNotEmpty()) {
                        // dentro del documento: todas las palabras, en cualquier orden
                        val t = ContentIndex.text(f); docs++
                        if (t != null) ContentIndex.match(t, words)?.let { snip -> batch.add(FItem(f, isDir = false, extra = "“$snip”")); total++ }
                        if (System.currentTimeMillis() - lastNote > 400) { lastNote = System.currentTimeMillis(); val n = docs; Ops.main.post { if (g == gen) sub.text = L.t("Leyendo documentos: $n", "Reading documents: $n") } }
                    }
                }
                if (System.currentTimeMillis() - last > 150) { flush(); last = System.currentTimeMillis() }
            }
            flush()
            Ops.main.post {
                if (g != gen) return@post
                searchSpin?.visibility = View.INVISIBLE
                sub.text = fmtItems(adapter.items.size)
                if (adapter.items.isEmpty()) showEmpty("search", L.t("Sin resultados para \"$q\"", "No results for \"$q\""))
            }
        }
    }

    fun refresh() {
        FolderSize.clear()
        when (mode) {
            is Mode.Folder -> dir?.let { saveScroll(); loadFolder(it, 0) }
            is Mode.Category -> loadCategory(false)
            is Mode.TrashBin -> loadTrash(false)
            is Mode.Search -> searchField?.let { search(it.text.toString().trim()) }
            is Mode.Items -> { val keep = adapter.all.filter { it.file.exists() }; if (keep.size != adapter.all.size) { adapter.setItems(keep); itemsSub() }; if (keep.isEmpty()) showEmpty("check", L.t("Listo, no queda nada", "Done, nothing left")) }
            is Mode.Finder -> if (mode.find == Find.RECENT || mode.find == Find.LOCKED) loadFind(false)
                else { val keep = adapter.all.filter { it.file.exists() }; if (keep.size != adapter.all.size) adapter.setItems(keep) }
        }
    }

    override fun resume() {
        if (isVault && !Vault.unlocked) { a.pop(); return }
        updatePasteBar()
        if (mode !is Mode.Search) refresh()
    }

    private fun showEmpty(icon: String, text: String) {
        emptyIcon.setImageDrawable(Ic(icon, Pal.sub, 1.4f)); emptyText.text = text
        if (empty.visibility != View.VISIBLE) { empty.visibility = View.VISIBLE; empty.popIn(0, 16f) }
    }
    private fun hideEmpty() { empty.visibility = View.GONE }

    private fun updateCrumbs() {
        val d = dir ?: return
        crumbs.removeAllViews()
        val rl = (mode as? Mode.Folder)?.rootLabel
        val root = if (rl != null) (mode as Mode.Folder).start else Storage.rootOf(d, ctx)
        val parts = ArrayList<File>()
        var f: File? = d
        while (f != null && f.absolutePath.length >= root.absolutePath.length) { parts.add(0, f); if (f.absolutePath == root.absolutePath) break; f = f.parentFile }
        parts.forEachIndexed { i, p ->
            val last = i == parts.size - 1
            if (i > 0) crumbs.addView(ImageView(ctx).apply { setImageDrawable(Ic("chev", Pal.sub)) }, lp(14.dp, 14.dp))
            val t = ctx.label(if (i == 0) (rl ?: Storage.label(p, ctx)) else p.name, 13.5f, if (last) Pal.accent else Pal.sub, last).apply {
                setPadding(8.dp, 8.dp, 8.dp, 8.dp); background = ripple(if (last) round(Pal.accentSoft, 12f) else null, 12f)
                setOnClickListener { if (!last) { loadFolder(p, -1) } }
            }
            crumbs.addView(t)
        }
        crumbScroll.post { crumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    // ---------- Tocar ----------
    private fun click(it: FItem, p: Int) {
        if (adapter.selecting) { toggle(it, p); return }
        // galería: tocar una foto muestra su panel con opciones (Abrir, Compartir, Marcar, Más)
        if (gallery != null) {
            rv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            QuickLook(a, adapter.items.toList(), p, { f -> val i = adapter.items.indexOfFirst { x -> x.path == f.path }; if (i >= 0) toggle(f, i) }) { f -> selectFile(f.file, true) }
            return
        }
        if (isTrash) { trashPreview(it); return }
        if (it.isDir) {
            if (isFolder) { saveScroll(); loadFolder(it.file, 1) }
            else a.push(FilesScreen(a, Mode.Folder(it.file)))
            return
        }
        openFile(it)
    }

    /** Abrir un archivo que mandó otra app, igual que si lo tocaras aquí (dest = dónde extraer si es una copia temporal) */
    fun openOutside(f: File, dest: File? = null) { extractDest = dest; openFile(FItem(f)) }
    private var extractDest: File? = null

    private fun openFile(it: FItem) {
        when (it.kind) {
            Kind.LOCKED -> decryptDialog(listOf(it.file))
            // fuera de una carpeta (favoritos, un lugar del mapa, búsquedas...) se desliza entre lo que se ve en esta lista
            Kind.IMAGE, Kind.AUDIO -> ViewerActivity.open(a, it.file, list = if (isFolder) null else adapter.items.filter { x -> x.kind == it.kind }.map { x -> x.file })
            Kind.VIDEO, Kind.PDF, Kind.TEXT -> ViewerActivity.open(a, it.file)
            Kind.DOC, Kind.BOOK -> if (DocView.canOpen(it.name)) ViewerActivity.open(a, it.file) else Open.with(a, it.file)
            Kind.ZIP -> if (Extract.canExtract(it.name)) Dlg(ctx).title(it.name).message(fmtSize(it.size))
                .apply { if (extOf(it.name) == "zip") option("eye", L.t("Ver contenido", "View contents")) { a.push(ZipScreen(a, it.file)) } }
                .option("extract", if (extractDest != null) L.t("Extraer en Descargas", "Extract to Downloads") else L.t("Extraer aquí", "Extract here")) { extract(it.file, extractDest) }
                .option("open", L.t("Abrir con otra app", "Open with another app")) { Open.with(a, it.file, true) }
                .show() else Open.with(a, it.file, true)
            Kind.APK -> PhoneInstall.install(a, it.file)
            else -> Open.with(a, it.file)
        }
    }

    private val drag by lazy {
        DragSelect(rv, { adapter.selecting }, { i -> adapter.items.getOrNull(i)?.path in adapter.selected },
            { i, on -> adapter.items.getOrNull(i)?.let { f -> if (on) adapter.selected.add(f.path) else adapter.selected.remove(f.path) } },
            { if (adapter.selected.isEmpty()) exitSelection() else updateSel() }, { !adapter.grid })
    }

    private fun longClick(it: FItem, p: Int) {
        rv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // doble panel: mantener presionado algo ya marcado = arrastrarlo al otro panel
        if (other != null && adapter.selecting && it.path in adapter.selected) { startDrag(p); return }
        // con cosas ya marcadas, mantener presionado abre el archivo para revisarlo (no cambia lo marcado)
        if (adapter.selecting && !it.isDir && peek(it)) return
        val wasSelecting = adapter.selecting
        if (!adapter.selecting) startSelection()
        toggle(it, p)
        // si el dedo sigue y se mueve, marca todo por donde pasa
        if (!wasSelecting && adapter.selecting) drag.armFrom(p)
        if (!Prefs.sp.getBoolean("peekTip", false) && !adapter.grid && !it.isDir) {
            Prefs.sp.edit().putBoolean("peekTip", true).apply()
            Snack.show(view, L.t("Consejo: toca la foto pequeña para verla, o mantén presionado un archivo para abrirlo, sin perder lo marcado.", "Tip: tap the small picture to view it, or long-press a file to open it, without losing your selection."))
        }
    }

    /** Marca un archivo de esta lista y, si se pide, muestra todas las opciones (como mantenerlo presionado y tocar Más) */
    fun selectFile(f: File, showMore: Boolean, tries: Int = 0) {
        val i = adapter.items.indexOfFirst { it.path == f.absolutePath }
        // la carpeta puede estar cargando todavía: se espera un poquito
        if (i < 0) { if (tries < 15) view.postDelayed({ selectFile(f, showMore, tries + 1) }, 200); return }
        if (adapter.selecting) exitSelection()
        toggle(adapter.items[i], i)
        rv.scrollToPosition(i)
        if (showMore) rv.post { moreSel(rv) }
    }

    // ---------- Arrastrar y soltar (doble panel) ----------
    private fun startDrag(p: Int) {
        val fs = files(); if (fs.isEmpty()) return
        val row = rv.findViewHolderForAdapterPosition(p)?.itemView ?: return
        val badge = ctx.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL; background = round(Pal.accent, 18f); setPadding(14.dp, 10.dp, 16.dp, 10.dp)
            addView(ImageView(ctx).apply { setImageDrawable(Ic(if (fs.size == 1 && fs[0].isDirectory) "folderfill" else "copy", Color.WHITE)) }, lp(20.dp, 20.dp).m(r = 8.dp))
            addView(ctx.label(if (fs.size == 1) fs[0].name else fmtItems(fs.size), 14f, Color.WHITE, true, 1))
        }
        badge.measure(View.MeasureSpec.makeMeasureSpec(row.width, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED)
        badge.layout(0, 0, badge.measuredWidth, badge.measuredHeight)
        val shadow = object : View.DragShadowBuilder(badge) {
            override fun onProvideShadowMetrics(size: android.graphics.Point, touch: android.graphics.Point) { size.set(badge.measuredWidth, badge.measuredHeight); touch.set(badge.measuredWidth / 2, badge.measuredHeight + 10.dp) }
            override fun onDrawShadow(c: android.graphics.Canvas) { badge.draw(c) }
        }
        val clip = android.content.ClipData.newPlainText("bestfiles", fs.joinToString("\n") { it.absolutePath })
        row.startDragAndDrop(clip, shadow, this, 0)
        if (!Prefs.sp.getBoolean("dragTip", false)) Prefs.sp.edit().putBoolean("dragTip", true).apply()
    }

    fun enableDrop() { if (dropOverlay == null) setupDrop() }
    private var dropOverlay: View? = null
    /** El otro panel recibe lo que se suelta encima */
    private fun setupDrop() {
        val ov = ctx.vbox().apply {
            gravity = Gravity.CENTER; visibility = View.GONE
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 22f.dp; setColor(Pal.accentSoft and 0x00FFFFFF or 0xDD000000.toInt()); setStroke(3.dp, Pal.accent, 14f.dp, 9f.dp) }
            addView(ImageView(ctx).apply { setImageDrawable(Ic("download", Pal.accent)) }, lp(36.dp, 36.dp))
            addView(ctx.label("", 16f, Pal.text, true).apply { gravity = Gravity.CENTER; tag = "t" }, lp(WRAP, WRAP).m(t = 10.dp))
        }
        view.addView(ov, FrameLayout.LayoutParams(MATCH, MATCH).apply { setMargins(10.dp, 10.dp, 10.dp, 10.dp) })
        dropOverlay = ov
        view.setOnDragListener { _, e ->
            val from = e.localState as? FilesScreen
            if (from == null || from === this) return@setOnDragListener e.action == android.view.DragEvent.ACTION_DRAG_STARTED && false
            when (e.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> true
                android.view.DragEvent.ACTION_DRAG_ENTERED -> {
                    ov.findViewWithTag<TextView>("t").text = L.t("Suelta aquí para pasarlo a\n", "Drop here to send it to\n") + (dir?.name ?: "")
                    ov.visibility = View.VISIBLE; ov.alpha = 0f; ov.scaleX = 0.96f; ov.scaleY = 0.96f
                    ov.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start()
                    rv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); true
                }
                android.view.DragEvent.ACTION_DRAG_EXITED, android.view.DragEvent.ACTION_DRAG_ENDED -> { ov.animate().alpha(0f).setDuration(140).withEndAction { ov.visibility = View.GONE }.start(); true }
                android.view.DragEvent.ACTION_DROP -> {
                    val d = dir ?: return@setOnDragListener false
                    val fs = from.files()
                    if (fs.isEmpty()) return@setOnDragListener false
                    rv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    Dlg(ctx).title(if (fs.size == 1) fs[0].name else fmtItems(fs.size)).message(L.t("¿Qué hago en \"${d.name}\"?", "What should I do in \"${d.name}\"?"))
                        .option("copy", L.t("Copiar aquí", "Copy here")) { from.exitSelection(); transfer(fs, d, false) }
                        .option("move", L.t("Mover aquí", "Move here")) { from.exitSelection(); transfer(fs, d, true) }
                        .btn(L.t("Cancelar", "Cancel"), Pal.sub).show()
                    true
                }
                else -> true
            }
        }
    }

    /** Ver un archivo sin tocar la selección. Devuelve false si no se puede ver aquí */
    private fun peek(it: FItem): Boolean {
        if (it.isDir) return false
        val e = it.extra as? Trash.Entry
        val name = e?.name ?: it.name
        val k = kindOf(name, false)
        val viewable = k == Kind.IMAGE || k == Kind.VIDEO || k == Kind.AUDIO || k == Kind.PDF || k == Kind.TEXT || ((k == Kind.DOC || k == Kind.BOOK) && DocView.canOpen(name) && e == null)
        if (!viewable) { if (e == null) Open.with(a, it.file) else return false; return true }
        if (e != null) ViewerActivity.open(a, e.file, name = e.name) else ViewerActivity.open(a, it.file)
        return true
    }

    private fun toggle(it: FItem, p: Int) {
        if (!adapter.selecting) startSelection()
        if (!adapter.selected.remove(it.path)) adapter.selected.add(it.path)
        adapter.notifyItemChanged(p, "sel")
        if (adapter.selected.isEmpty()) exitSelection() else updateSel()
    }

    private fun selectAll() {
        if (!adapter.selecting) startSelection()
        adapter.items.forEach { adapter.selected.add(it.path) }
        adapter.notifyItemRangeChanged(0, adapter.items.size, "sel")
        updateSel()
    }

    private fun startSelection() {
        if (other != null && !Prefs.sp.getBoolean("dragTip", false)) Snack.show(view, L.t("Para pasar al otro panel: mantén presionado algo marcado y arrástralo hacia allá.", "To send to the other pane: long-press something selected and drag it there."))
        adapter.selecting = true
        adapter.notifyItemRangeChanged(0, adapter.items.size, "sel")
        bar.visibility = View.GONE
        selBarTop.visibility = View.VISIBLE; selBarTop.popIn(0, -10f)
        selBar.visibility = View.VISIBLE
        selBar.translationY = 120f.dp
        selBar.animate().translationY(0f).setDuration(320).setInterpolator(OvershootInterpolator(1.2f)).start()
        fab.animate().scaleX(0f).scaleY(0f).setDuration(180).start()
        pasteBar.visibility = View.GONE
    }

    fun exitSelection() {
        adapter.selecting = false
        adapter.selected.clear()
        adapter.notifyItemRangeChanged(0, adapter.items.size, "sel")
        selBarTop.visibility = View.GONE
        bar.visibility = View.VISIBLE
        selBar.animate().translationY(140f.dp).setDuration(220).withEndAction { selBar.visibility = View.GONE }.start()
        if (isFolder) fab.animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(OvershootInterpolator(2f)).start()
        updatePasteBar()
    }

    private fun updateSel() {
        val n = adapter.selected.size
        selCount.text = if (L.es) "$n seleccionado" + (if (n == 1) "" else "s") else "$n selected"
        renameBtn?.alpha = 1f
    }

    override fun back(): Boolean {
        if (adapter.selecting) { exitSelection(); return true }
        if (mode is Mode.Folder) {
            val d = dir ?: return false
            if (d.absolutePath != mode.start.absolutePath && d.absolutePath != Storage.rootOf(d, ctx).absolutePath) {
                d.parentFile?.let { loadFolder(it, -1); return true }
            }
        }
        return false
    }

    // ---------- Búsqueda dentro de esta sección ----------
    private var filterField: android.widget.EditText? = null
    private fun buildFilter(): View {
        val box = ctx.hbox().apply { background = round(Pal.card, 18f); setPadding(14.dp, 0, 6.dp, 0); gravity = Gravity.CENTER_VERTICAL }
        box.addView(ImageView(ctx).apply { setImageDrawable(Ic("search", Pal.sub)) }, lp(18.dp, 18.dp))
        val where = when (val m = mode) {
            is Mode.Category -> m.cat.title; is Mode.Finder -> m.find.title; is Mode.Items -> m.title
            is Mode.TrashBin -> L.t("la papelera", "the trash"); else -> L.t("esta carpeta", "this folder")
        }
        val et = ctx.inputField("", L.t("Buscar en ", "Search in ") + where.lowercase()).apply { background = null; setPadding(10.dp, 11.dp, 6.dp, 11.dp); textSize = 15f; typeface = android.graphics.Typeface.DEFAULT }
        val clear = ImageView(ctx).apply { setImageDrawable(Ic("close", Pal.sub, 2f)); setPadding(8.dp, 8.dp, 8.dp, 8.dp); background = ripple(null, 16f); visibility = View.GONE; setOnClickListener { et.setText("") } }
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString() ?: ""
                clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
                adapter.filter = q
                if (adapter.all.isNotEmpty()) {
                    if (adapter.items.isEmpty()) showEmpty("search", L.t("Nada con \"$q\" aquí", "Nothing with \"$q\" here")) else { empty.visibility = View.GONE; rv.visibility = View.VISIBLE }
                }
            }
        })
        box.addView(et, lp(0, WRAP, 1f)); box.addView(clear, lp(34.dp, 34.dp))
        filterField = et
        return box
    }

    // ---------- Barra de acciones ----------

    private fun selAction(icon: String, text: String, color: Int = Pal.text, act: () -> Unit): View {
        val v = ctx.vbox().apply {
            gravity = Gravity.CENTER; setPadding(2.dp, 8.dp, 2.dp, 8.dp); background = ripple(null, 18f)
            setOnClickListener { act() }
        }
        v.addView(ImageView(ctx).apply { setImageDrawable(Ic(icon, color)) }, lp(22.dp, 22.dp))
        v.addView(ctx.label(text, 11.5f, color, lines = 1).apply {
            gravity = Gravity.CENTER
            // si no cabe, la letra se achica un poco en vez de cortar la palabra
            if (android.os.Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }, lp(MATCH, 16.dp).m(t = 5.dp))
        v.press(0.9f)
        selBar.addView(v, lp(0, WRAP, 1f))
        return v
    }

    private fun buildSelBar() {
        if (isTrash) {
            selAction("restore", L.t("Restaurar", "Restore")) { restoreSel() }
            selAction("trash", L.t("Borrar para siempre", "Delete forever"), Pal.danger) { deleteForeverSel() }
            return
        }
        selAction("share", L.t("Compartir", "Share")) { Open.share(a, adapter.selectedItems().map { it.file }) }
        selAction("copy", if (dual) L.t("Copiar allá", "Copy over") else L.t("Copiar", "Copy")) { toClip(false) }
        selAction("move", if (dual) L.t("Mover allá", "Move over") else L.t("Mover", "Move")) { toClip(true) }
        renameBtn = selAction("edit", L.t("Renombrar", "Rename")) { rename() }
        selAction("trash", L.t("Borrar", "Delete"), Pal.danger) { delete() }
        selActionV("more", L.t("Más", "More")) { v -> moreSel(v) }
    }

    private fun selActionV(icon: String, text: String, act: (View) -> Unit): View {
        lateinit var v: View
        v = selAction(icon, text, Pal.text) { act(v) }
        return v
    }

    private fun moreSel(@Suppress("UNUSED_PARAMETER") anchor: View) {
        val sel = adapter.selectedItems()
        if (sel.isEmpty()) return
        val fs = sel.map { it.file }
        val one = sel.size == 1
        val f1 = sel[0]
        val A = ActionSheet::Act
        fun done(go: () -> Unit): () -> Unit = { exitSelection(); go() }
        val isApk = sel.all { extOf(it.name) in setOf("apk", "apks", "xapk") }
        val locked = sel.filter { it.kind == Kind.LOCKED }

        // Abrir
        val open = ArrayList<ActionSheet.Act>()
        if (one && !f1.isDir) {
            open += A("eye", L.t("Abrir", "Open"), Pal.text, done { Open.smart(a, f1.file) })
            open += A("open", L.t("Abrir con...", "Open with..."), Pal.text) { Open.with(a, f1.file, true) }
            open += A("file", L.t("Abrir como", "Open as"), Pal.text) { Open.asType(a, f1.file) }
        }
        if (one && f1.isDir) open += A("folder", L.t("Abrir", "Open"), Pal.text, done { a.push(FilesScreen(a, Mode.Folder(f1.file))) })
        if (sel.size == 2 && sel.all { it.isDir }) open += A("copies", L.t("Comparar las dos", "Compare both"), Pal.text, done { a.push(CompareScreen(a, fs[0], fs[1])) })
        if (one && !f1.isDir && extOf(f1.name) == "pdf") open += A("edit", L.t("Llenar y firmar", "Fill and sign"), Pal.text, done { a.push(PdfSignScreen(a, f1.file)) })
        if (one && !f1.isDir && extOf(f1.name) == "pdf") open += A("grid", L.t("Páginas: ordenar, girar, dividir", "Pages: reorder, rotate, split"), Pal.text, done { a.push(PdfPagesScreen(a, f1.file)) })
        if (sel.size > 1 && sel.all { !it.isDir && extOf(it.name) == "pdf" }) open += A("copies", L.t("Unir en un PDF", "Merge into one PDF"), Pal.text, done { PdfTools.mergeDialog(a, fs, view) { refresh() } })
        if (isApk) open += A("download", L.t("Instalar", "Install"), Pal.text, done { fs.forEach { PhoneInstall.install(a, it) } })
        if (one && !isFolder) open += A("folder", L.t("Ir a la carpeta", "Go to folder"), Pal.text, done { f1.file.parentFile?.let { a.push(FilesScreen(a, Mode.Folder(it))) } })
        if (one && f1.isDir && tabs != null) open += A("tabs", L.t("Abrir en pestaña nueva", "Open in new tab"), Pal.text, done { tabs?.add(f1.file) })

        // Compartir y enviar
        val send = ArrayList<ActionSheet.Act>()
        send += A("share", L.t("Compartir", "Share"), Pal.text) { Open.share(a, fs) }
        send += A("phone", L.t("Compartir por Wi-Fi", "Share over Wi-Fi"), Pal.text, done { a.push(ShareScreen(a, fs)) })
        send += A("bluetooth", L.t("Bluetooth", "Bluetooth"), Pal.text) { Open.bluetooth(a, fs) }
        if (one && f1.kind.let { it == Kind.IMAGE || it == Kind.VIDEO || it == Kind.AUDIO }) send += A("tv", L.t("Ver en la TV", "Show on TV"), Pal.text, done { Cast.show(a, f1.file) })
        send += A("tv", if (isApk) L.t("Instalar en la TV", "Install on TV") else L.t("Enviar a la TV", "Send to TV"), Pal.text) {
            if (!Adb.connected) { a.toast(L.t("Primero conecta tu TV", "Connect your TV first")); a.push(TvScreen(a)) } else {
                exitSelection()
                if (isApk) {
                    var errors: List<String> = emptyList()
                    Ops.run(a, L.t("Instalando en la TV", "Installing on TV"), { job -> job.total = fs.size.toLong(); errors = Adb.install(a, fs, job) }) { err -> TvScreen.installResult(a, view, err, errors, fs.size) }
                } else Ops.run(a, L.t("Enviando a la TV", "Sending to TV"), { job -> Adb.push(fs, "/sdcard/Download/", job) }) { err ->
                    if (err == null) Snack.show(view, L.t("Enviado a Download de la TV", "Sent to the TV's Download folder")) else if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
                }
            }
        }
        if (one) send += A("home", L.t("Agregar al escritorio", "Add to home screen"), Pal.text, done { HomeShortcut.add(a, f1.file) })

        // Organizar
        val org = ArrayList<ActionSheet.Act>()
        org += A("copy", L.t("Copiar a...", "Copy to..."), Pal.text) { FolderPicker.pick(a, L.t("Copiar a", "Copy to"), dir) { d -> exitSelection(); transfer(fs, d, false) } }
        org += A("move", L.t("Mover a...", "Move to..."), Pal.text) { FolderPicker.pick(a, L.t("Mover a", "Move to"), dir) { d -> exitSelection(); transfer(fs, d, true) } }
        val allFav = sel.all { Favs.has(it.file) }
        org += A(if (allFav) "starfill" else "star", if (allFav) L.t("Quitar de favoritos", "Remove from favorites") else L.t("Agregar a favoritos", "Add to favorites"), Pal.text, done {
            fs.forEach { if (allFav) Favs.remove(it) else Favs.add(it) }
            adapter.notifyDataSetChanged()
            Snack.show(view, if (allFav) L.t("Quitado de favoritos", "Removed from favorites") else L.t("En favoritos, con su estrella", "In favorites, with its star"), L.t("Ver", "View")) { a.push(FavsScreen.make(a)) }
        })
        val allPin = sel.all { Pins.has(it.file) }
        if (isFolder) org += A("up", if (allPin) L.t("Quitar prioridad", "Remove priority") else L.t("Prioridad (arriba)", "Priority (on top)"), Pal.text, done { Pins.toggle(fs); refreshSorted() })
        if (sel.size > 1 && !isTrash) org += A("edit", L.t("Renombrar varios", "Batch rename"), Pal.text, done { MediaTools.batchRename(a, fs, view) { refresh() } })
        if (!isTrash) org += A("palette", L.t("Color", "Color"), Pal.text, done { Tags.quick(a, fs) { adapter.notifyDataSetChanged() } })
        if (!isTrash) org += A("tag", L.t("Etiqueta y nota", "Tag and note"), Pal.text, done { Tags.edit(a, fs) { adapter.notifyDataSetChanged() } })
        if (isVault) org += A("download", L.t("Sacar de la bóveda", "Out of the vault"), Pal.text, done { transfer(fs, File(Storage.root, "Download").apply { mkdirs() }, true) })
        else org += A("lock", L.t("A la bóveda", "To the vault"), Pal.text, done { Vault.moveIn(a, fs) { err -> refresh(); if (err == null) Snack.show(view, L.t("Guardado en la bóveda", "Moved to the vault"), L.t("Abrir", "Open")) { Vault.open(a) } } })
        if (sel.all { it.isDir } && !isVault && !isTrash) org += A(if (sel.all { FolderLock.isLockedDir(it.file) }) "unlock" else "finger", if (sel.all { FolderLock.isLockedDir(it.file) }) L.t("Quitar protección", "Remove protection") else L.t("Proteger con PIN", "Protect with PIN"), Pal.text, done { FolderLock.toggle(a, fs, view) { refresh() } })

        // Comprimir y proteger
        val pack = ArrayList<ActionSheet.Act>()
        pack += A("zip", L.t("Comprimir", "Compress"), Pal.text) { zip() }
        val arcs = sel.filter { !it.isDir && Extract.canExtract(it.name) }.map { it.file }
        if (arcs.isNotEmpty()) {
            pack += A("extract", L.t("Extraer aquí", "Extract here"), Pal.text, done { extractMany(arcs, null) })
            pack += A("extract", L.t("Extraer a...", "Extract to..."), Pal.text) { FolderPicker.pick(a, L.t("Extraer a", "Extract to"), dir) { d -> exitSelection(); extractMany(arcs, d) } }
        }
        if (locked.isNotEmpty() && locked.size == sel.size) pack += A("unlock", L.t("Descifrar", "Decrypt"), Pal.text) { decryptDialog(locked.map { it.file }) }
        else if (locked.isEmpty() && sel.none { it.isDir }) pack += A("lock", L.t("Cifrar", "Encrypt"), Pal.text) { encryptDialog(fs) }
        if (sel.any { it.kind == Kind.IMAGE || it.kind == Kind.VIDEO }) pack += A("shrink", L.t("Reducir tamaño", "Reduce size"), Pal.text, done { MediaTools.compress(a, sel.filter { it.kind == Kind.IMAGE || it.kind == Kind.VIDEO }.map { it.file }, view) { refresh() } })
        if (sel.all { it.kind == Kind.IMAGE }) pack += A("pdf", L.t("Fotos a PDF", "Photos to PDF"), Pal.text, done { MediaTools.photosToPdf(a, fs, view) { refresh() } })
        if (sel.all { DocPdf.can(it.file) }) pack += A("pdf", L.t("Convertir a PDF", "Convert to PDF"), Pal.text, done { DocPdf.run(a, fs, view) { refresh() } })
        if (sel.any { !it.isDir && (Convert.isImage(it.file) || Convert.isVideo(it.file)) }) pack += A("refresh", L.t("Convertir", "Convert"), Pal.text, done { Convert.menu(a, fs.filter { it.isFile }, view) { refresh() } })

        // Información
        val info = ArrayList<ActionSheet.Act>()
        info += A("info", L.t("Propiedades", "Properties"), Pal.text) { details(sel) }
        if (one && f1.kind == Kind.IMAGE) info += A("pin", L.t("Datos de la foto", "Photo info"), Pal.text) { PhotoDetails.show(a, f1.file) { refresh() } }
        if (one) info += A("globe", L.t("Búsqueda web", "Web search"), Pal.text) { Open.webSearch(a, f1.name) }
        if (one && !f1.isDir && TextOut.canRead(f1.file)) info += A("spark", L.t("Preguntar a la IA", "Ask the AI"), Pal.text, done { a.push(AiScreen(a, f1.file)) })

        val title = if (one) f1.name else L.t("${sel.size} seleccionados", "${sel.size} selected")
        ActionSheet.show(a, title, listOf(
            L.t("Abrir", "Open") to open, L.t("Compartir y enviar", "Share and send") to send, L.t("Organizar", "Organize") to org,
            L.t("Comprimir y proteger", "Compress and protect") to pack, L.t("Información", "Info") to info,
        ))
    }

    // ---------- Acciones ----------
    private fun files() = adapter.selectedItems().map { it.file }

    private fun toClip(cut: Boolean) {
        val f = files()
        if (f.isEmpty()) return
        val o = other
        if (o != null) { val d = o.dir ?: return; exitSelection(); transfer(f, d, cut); return }
        a.clip = f; a.clipCut = cut
        exitSelection()
        if (!isFolder) a.push(FilesScreen(a, Mode.Folder(Storage.root)))
        else Snack.show(view, L.t("Abre la carpeta de destino y toca \"Pegar aquí\"", "Open the destination folder and tap \"Paste here\""))
    }

    private fun updatePasteBar() {
        val c = a.clip
        if (!isFolder || c == null || adapter.selecting) {
            if (pasteBar.visibility == View.VISIBLE) pasteBar.animate().translationY(140f.dp).setDuration(200).withEndAction { pasteBar.visibility = View.GONE }.start()
            if (isFolder && !adapter.selecting) fab.animate().scaleX(1f).scaleY(1f).setDuration(250).start()
            return
        }
        pasteText.text = (if (a.clipCut) L.t("Mover ", "Move ") else L.t("Copiar ", "Copy ")) + fmtItems(c.size).lowercase()
        if (pasteBar.visibility != View.VISIBLE) {
            pasteBar.visibility = View.VISIBLE; pasteBar.translationY = 140f.dp
            pasteBar.animate().translationY(0f).setDuration(320).setInterpolator(OvershootInterpolator(1.2f)).start()
        }
        fab.animate().scaleX(0f).scaleY(0f).setDuration(150).start()
    }

    private fun paste() {
        val src = a.clip ?: return
        val d = dir ?: return
        transfer(src, d, a.clipCut)
    }

    /** Copia o mueve archivos a una carpeta */
    fun transfer(src: List<File>, d: File, cut: Boolean) {
        var result: List<File> = emptyList()
        var old: List<File> = emptyList()
        val pairs = ArrayList<Pair<File, File>>()
        Ops.run(a, if (cut) L.t("Moviendo", "Moving") else L.t("Copiando", "Copying"), { job ->
            if (cut) old = Ops.filePaths(src)
            result = if (cut) Ops.move(src, d, job, pairs) else Ops.copy(src, d, job, pairs)
        }) { err ->
            History.add(if (cut) History.MOVE else History.COPY, pairs.filter { it.first.absolutePath != it.second.absolutePath })
            if (a.clip === src) a.clip = null
            if (old.isNotEmpty()) Ops.scan(ctx, old)
            Ops.scan(ctx, result)
            refresh(); other?.refresh(); updatePasteBar()
            if (err == null) Snack.show(view, (if (cut) L.t("Movido: ", "Moved: ") else L.t("Copiado: ", "Copied: ")) + fmtItems(result.size).lowercase())
            else if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
        }
    }

    private fun newText() {
        val d = dir ?: return
        a.askName(L.t("Archivo de texto nuevo", "New text file"), L.t("Nota.txt", "Note.txt"), L.t("Crear", "Create")) { n0 ->
            val n = if (n0.contains('.')) n0 else "$n0.txt"
            val f = Ops.unique(d, n)
            try { f.createNewFile() } catch (_: Exception) {}
            if (!f.exists()) { ctx.toast(L.t("No se pudo crear", "Couldn't create")); return@askName }
            refresh(); ViewerActivity.open(a, f, edit = true)
        }
    }

    private fun newFolder() {
        val d = dir ?: return
        a.askName(L.t("Carpeta nueva", "New folder"), L.t("Carpeta nueva", "New folder"), L.t("Crear", "Create"), false) { n ->
            val f = File(d, n)
            if (f.exists()) { ctx.toast(L.t("Ya existe algo con ese nombre", "Something with that name already exists")); return@askName }
            if (f.mkdirs()) refresh() else ctx.toast(L.t("No se pudo crear la carpeta", "Couldn't create the folder"))
        }
    }

    private fun rename() {
        val sel = adapter.selectedItems()
        if (sel.size > 1) { val fs = sel.map { it.file }; exitSelection(); MediaTools.batchRename(a, fs, view) { refresh() }; return }
        if (sel.size != 1) return
        val it = sel[0]
        a.askName(L.t("Renombrar", "Rename"), it.name, L.t("Guardar", "Save"), !it.isDir) { n ->
            if (n == it.name) return@askName
            val nf = File(it.file.parentFile, n)
            if (nf.exists() && !nf.absolutePath.equals(it.file.absolutePath, true)) { ctx.toast(L.t("Ya existe algo con ese nombre", "Something with that name already exists")); return@askName }
            val old = Ops.filePaths(listOf(it.file))
            if (it.file.renameTo(nf)) {
                Tags.move(it.file.absolutePath, nf.absolutePath)
                History.add(History.RENAME, listOf(it.file to nf))
                Ops.scan(ctx, old); Ops.scan(ctx, listOf(nf))
                exitSelection(); refresh()
            } else ctx.toast(L.t("No se pudo renombrar", "Couldn't rename"))
        }
    }

    private fun delete() {
        val f = files()
        if (f.isEmpty()) return
        val forever = ctx.checkRow(L.t("Borrar para siempre (no se puede recuperar)", "Delete forever (can't be undone)"), false)
        // aviso si es algo grande y se va a borrar para siempre
        val bigWarn = ctx.label("", 13.5f, Pal.danger, true).apply { visibility = View.GONE; setPadding(12.dp, 10.dp, 12.dp, 10.dp); background = round(Pal.danger and 0x00FFFFFF or 0x1A000000, 12f) }
        var total = -1L
        Ops.io.execute { val t = try { f.sumOf { Ops.sizeOf(it, Job()) } } catch (_: Exception) { 0L }; Ops.main.post { total = t; if (forever.isChecked) forever.jumpDrawablesToCurrentState() } }
        forever.setOnCheckedChangeListener { _, c ->
            val big = total >= 100L * 1024 * 1024
            bigWarn.text = L.t("Ojo: esto ocupa ${fmtSize(total)} y no se podrá recuperar.", "Heads up: this is ${fmtSize(total)} and can't be recovered.")
            bigWarn.visibility = if (c && big) View.VISIBLE else View.GONE
        }
        Dlg(ctx).title(L.t("¿Borrar ${fmtItems(f.size).lowercase()}?", "Delete ${fmtItems(f.size)}?"))
            .message(if (Trash.DAYS == 0) L.t("Se moverá a la papelera. Puedes recuperarlo cuando quieras.", "It will go to the trash. You can restore it anytime.") else L.t("Se moverá a la papelera. Puedes recuperarlo durante ${Trash.DAYS} días.", "It will go to the trash. You can restore it for ${Trash.DAYS} days."))
            .add(forever, lp(MATCH, WRAP).m(t = 6.dp))
            .add(bigWarn, lp(MATCH, WRAP).m(t = 6.dp))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Borrar", "Delete"), Pal.danger) { doDelete(f, forever.isChecked) }
            .show()
    }

    private fun doDelete(f: List<File>, forever: Boolean) {
        var entries: List<Trash.Entry> = emptyList()
        var old: List<File> = emptyList()
        Ops.run(a, L.t("Borrando", "Deleting"), { job ->
            old = Ops.filePaths(f)
            if (forever) Ops.deleteForever(f, job) else entries = Trash.put(f, job)
        }) { err ->
            Ops.scan(ctx, old)
            History.addTrash(entries)
            exitSelection(); removeLocal(f); refresh()
            if (err != null && err !is Cancelled) { Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: "")); return@run }
            if (forever) Snack.show(view, L.t("Borrado para siempre", "Deleted forever"))
            else Snack.show(view, L.t("Movido a la papelera", "Moved to trash"), L.t("Deshacer", "Undo")) {
                var back: List<File> = emptyList()
                Ops.run(a, L.t("Restaurando", "Restoring"), { job -> back = Trash.restore(entries, job) }) { Ops.scan(ctx, back); refresh() }
            }
        }
    }

    private fun removeLocal(f: List<File>) {
        val paths = f.map { it.absolutePath }.toSet()
        val keep = adapter.all.filter { it.path !in paths }
        if (keep.size != adapter.all.size) adapter.setItems(keep)
    }

    private fun zip() {
        val sel = adapter.selectedItems()
        if (sel.isEmpty()) return
        val start = (if (sel.size == 1) sel[0].name.substringBeforeLast('.').ifEmpty { sel[0].name } else L.t("Archivo", "Archive")) + ".zip"
        val name = ctx.inputField(start, L.t("Nombre", "Name"))
        val lock = ctx.checkRow(L.t("Ponerle contraseña", "Add a password"), false)
        val pw1 = pwField(L.t("Contraseña", "Password")).apply { visibility = View.GONE }
        val pw2 = pwField(L.t("Repite la contraseña", "Repeat the password")).apply { visibility = View.GONE }
        val note = ctx.label(L.t("Se cifra con AES-256. Se abre en cualquier computadora (7-Zip, WinRAR, la Mac) con la contraseña. Si la olvidas, no hay forma de abrirlo.", "Encrypted with AES-256. Opens on any computer (7-Zip, WinRAR, Mac) with the password. If you forget it, there's no way to open it."), 12.5f, Pal.sub).apply { visibility = View.GONE }
        lock.setOnCheckedChangeListener { _, c -> listOf<View>(pw1, pw2, note).forEach { it.visibility = if (c) View.VISIBLE else View.GONE }; if (c) pw1.requestFocus() }
        val d = Dlg(ctx).title(L.t("Comprimir en ZIP", "Compress to ZIP")).add(name).add(lock, lp(MATCH, WRAP).m(t = 8.dp))
            .add(pw1, lp(MATCH, WRAP).m(t = 6.dp)).add(pw2, lp(MATCH, WRAP).m(t = 8.dp)).add(note, lp(MATCH, WRAP).m(t = 8.dp))
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Comprimir", "Compress"), close = false) {
            val n0 = name.text.toString().trim().ifEmpty { start }
            val pw = if (lock.isChecked) pw1.text.toString() else ""
            if (lock.isChecked && pw.length < 4) { pw1.error = L.t("Mínimo 4 letras o números", "At least 4 characters"); return@btn }
            if (lock.isChecked && pw != pw2.text.toString()) { pw2.error = L.t("No es igual a la primera", "Doesn't match"); return@btn }
            d.dismiss()
            val n = if (n0.lowercase().endsWith(".zip")) n0 else "$n0.zip"
            val parent = (if (isFolder) dir else sel[0].file.parentFile) ?: return@btn
            val dest = Ops.unique(parent, n)
            val src = sel.map { it.file }
            exitSelection()
            Ops.run(a, if (pw.isEmpty()) L.t("Comprimiendo", "Compressing") else L.t("Comprimiendo con contraseña", "Compressing with password"), { job -> if (pw.isEmpty()) Ops.zip(src, dest, job) else SecureZip.create(src, dest, pw.toCharArray(), job) }) { err ->
                if (err != null) dest.delete()
                Ops.scan(ctx, listOf(dest)); refresh()
                if (err == null) Snack.show(view, (if (pw.isEmpty()) L.t("Creado: ", "Created: ") else L.t("Creado con contraseña: ", "Created with password: ")) + dest.name)
                else if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
            }
        }
        d.show()
        name.requestFocus(); name.setSelection(0, start.length - 4)
    }

    /** Extraer uno o varios archivos (cada uno en su carpeta) */
    private fun extractMany(arcs: List<File>, dest: File?) {
        if (arcs.size == 1) { extract(arcs[0], dest); return }
        val outs = ArrayList<File>(); val bad = ArrayList<String>(); val locked = ArrayList<File>()
        Ops.run(a, L.t("Extrayendo ${arcs.size} archivos", "Extracting ${arcs.size} files"), { job ->
            for (z in arcs) { job.check(); try { outs.add(Extract.run(z, dest ?: z.parentFile ?: continue, job)) } catch (e: Cancelled) { throw e } catch (e: NeedPassword) { locked.add(z) } catch (_: Exception) { bad.add(z.name) } }
        }) { _ ->
            // los que tienen contraseña: se preguntan uno por uno al final
            locked.firstOrNull()?.let { z -> askArchivePassword(z, false) { extract(z, dest) } }
            Ops.scan(ctx, outs); refresh()
            Snack.show(view, L.t("Se extrajeron ${outs.size}", "${outs.size} extracted") + (if (bad.isNotEmpty()) L.t(". No se pudo: ", ". Couldn't: ") + bad.joinToString(", ") else ""))
        }
    }

    /** Pide la contraseña de un comprimido y lo intenta otra vez */
    private fun askArchivePassword(z: File, wrong: Boolean, again: () -> Unit) {
        val et = pwField(L.t("Contraseña", "Password"))
        if (wrong) et.error = L.t("Esa no era. Prueba otra vez.", "That wasn't it. Try again.")
        Dlg(ctx).title(z.name).message(L.t("Este archivo tiene contraseña. Escríbela para sacar lo que tiene adentro.", "This file has a password. Type it to extract what's inside."))
            .add(et, lp(MATCH, WRAP).m(t = 6.dp))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub) { Extract.passwords.remove(z.absolutePath) }
            .btn(L.t("Extraer", "Extract")) { Extract.passwords[z.absolutePath] = et.text.toString(); again() }.show()
        et.requestFocus()
    }

    private fun extract(z: File, dest: File? = null) {
        var out: File? = null
        val parent = dest ?: z.parentFile ?: return
        Ops.run(a, L.t("Extrayendo", "Extracting"), { job -> out = Extract.run(z, parent, job) }) { err ->
            out?.let { Ops.scan(ctx, listOf(it)) }
            refresh()
            if (err != null) {
                if (err is NeedPassword) askArchivePassword(z, err.wrong) { extract(z, dest) }
                else if (err !is Cancelled) Snack.show(view, L.t("No se pudo extraer: ", "Couldn't extract: ") + (err.message ?: ""))
                return@run
            }
            val o = out ?: return@run
            Snack.show(view, L.t("Extraído en ", "Extracted to ") + o.name, L.t("Abrir", "Open")) {
                if (isFolder) { saveScroll(); loadFolder(o, 1) } else a.push(FilesScreen(a, Mode.Folder(o)))
            }
        }
    }

    private fun details(sel: List<FItem>) {
        val col = ctx.vbox()
        fun row(k: String, v: String): TextView {
            col.addView(ctx.label(k, 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 10.dp))
            val t = ctx.label(v, 15f, Pal.text).apply { setTextIsSelectable(true) }
            col.addView(t, lp(MATCH, WRAP).m(t = 3.dp)); return t
        }
        val needCalc = sel.size > 1 || sel[0].isDir
        val sizeT: TextView
        if (sel.size == 1) {
            val it = sel[0]
            row(L.t("Nombre", "Name"), it.name)
            row(L.t("Ubicación", "Location"), if (isTrash) (it.extra as Trash.Entry).orig else it.file.parent ?: "")
            sizeT = row(L.t("Tamaño", "Size"), if (needCalc) L.t("Calculando...", "Calculating...") else "${fmtSize(it.size)}  (${"%,d".format(it.size)} bytes)")
            row(L.t("Modificado", "Modified"), fmtDate(it.modified))
            if (!it.isDir) row(L.t("Tipo", "Type"), mimeOf(it.name))
        } else {
            row(L.t("Seleccionados", "Selected"), fmtItems(sel.size))
            sizeT = row(L.t("Tamaño total", "Total size"), L.t("Calculando...", "Calculating..."))
        }
        val contT = if (sel.size == 1 && sel[0].isDir) row(L.t("Contenido", "Contents"), "...") else null
        Dlg(ctx).title(L.t("Detalles", "Details")).scrollable(col).btn(L.t("Cerrar", "Close")).show()
        if (needCalc) Ops.io.execute {
            val s = sel.sumOf { Ops.sizeOf(it.file) }
            val c = if (contT != null) Ops.countOf(sel[0].file) else null
            Ops.main.post {
                sizeT.text = "${fmtSize(s)}  (${"%,d".format(s)} bytes)"
                if (c != null) contT?.text = L.t("${c.first} archivos, ${c.second} carpetas", "${c.first} files, ${c.second} folders")
            }
        }
    }

    private fun sortDialog() {
        val d = Dlg(ctx).title(L.t("Ordenar por", "Sort by"))
        val names = listOf(L.t("Nombre", "Name"), L.t("Fecha", "Date"), L.t("Tamaño", "Size"), L.t("Tipo", "Type"))
        val icons = listOf("text", "clock", "sort", "file")
        names.forEachIndexed { i, n -> d.option(icons[i], n, selected = sortBy == i) { sortBy = i; refreshSorted() } }
        val order = ctx.checkRow(L.t("Al revés (de mayor a menor / Z-A)", "Reverse (largest first / Z-A)"), sortDesc)
        order.setOnCheckedChangeListener { _, c -> sortDesc = c; refreshSorted() }
        d.add(order, lp(MATCH, WRAP).m(t = 8.dp))
        d.btn(L.t("Listo", "Done")).show()
    }

    private fun refreshSorted() {
        adapter.setItems(sorted(adapter.all.toList()))
        rv.scheduleLayoutAnimation()
    }

    // ---------- Cifrado ----------
    private fun pwField(hint: String) = ctx.inputField("", hint).apply {
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
    }

    private fun encryptDialog(files: List<File>) {
        val p1 = pwField(L.t("Contraseña", "Password"))
        val p2 = pwField(L.t("Repite la contraseña", "Repeat password"))
        val del = ctx.checkRow(L.t("Borrar los originales (quedan solo los cifrados)", "Delete originals (keep only encrypted)"), true)
        val d = Dlg(ctx).title(L.t("Cifrar ${fmtItems(files.size).lowercase()}", "Encrypt ${fmtItems(files.size)}"))
            .message(L.t("Si olvidas la contraseña, nadie podrá abrir los archivos. Ni siquiera la app.", "If you forget the password, nobody can open the files. Not even the app."))
            .add(p1, lp(MATCH, WRAP).m(t = 8.dp)).add(p2, lp(MATCH, WRAP).m(t = 10.dp)).add(del, lp(MATCH, WRAP).m(t = 8.dp))
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Cifrar", "Encrypt"), close = false) {
            val pw = p1.text.toString()
            if (pw.length < 4) { p1.error = L.t("Mínimo 4 caracteres", "At least 4 characters"); return@btn }
            if (pw != p2.text.toString()) { p2.error = L.t("No coinciden", "They don't match"); return@btn }
            d.dismiss(); exitSelection()
            val out = ArrayList<File>()
            Ops.run(a, L.t("Cifrando", "Encrypting"), { job ->
                job.total = files.sumOf { it.length() }
                for (f in files) { out.add(Crypt.encrypt(f, pw, job)); if (del.isChecked) f.delete() }
            }) { err ->
                Ops.scan(ctx, files + out); refresh()
                if (err == null) Snack.show(view, L.t("Cifrado: ", "Encrypted: ") + fmtItems(out.size).lowercase())
                else if (err !is Cancelled) Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
            }
        }
        d.show(); p1.requestFocus()
    }

    private fun decryptDialog(files: List<File>) {
        val p = pwField(L.t("Contraseña", "Password"))
        val del = ctx.checkRow(L.t("Quitar la versión cifrada", "Remove the encrypted copy"), true)
        val d = Dlg(ctx).title(L.t("Descifrar", "Decrypt")).message(if (files.size == 1) files[0].name else fmtItems(files.size))
            .add(p, lp(MATCH, WRAP).m(t = 8.dp)).add(del, lp(MATCH, WRAP).m(t = 8.dp))
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Descifrar", "Decrypt"), close = false) {
            val pw = p.text.toString()
            if (pw.isEmpty()) return@btn
            d.dismiss(); if (adapter.selecting) exitSelection()
            val out = ArrayList<File>()
            Ops.run(a, L.t("Descifrando", "Decrypting"), { job ->
                for (f in files) { out.add(Crypt.decrypt(f, pw, job)); if (del.isChecked) f.delete() }
            }) { err ->
                Ops.scan(ctx, out); refresh()
                when {
                    err is Crypt.BadPassword -> { Snack.show(view, L.t("Contraseña incorrecta", "Wrong password")); decryptDialog(files.filter { it.exists() }) }
                    err == null -> {
                        val o = out.firstOrNull()
                        if (out.size == 1 && o != null) Snack.show(view, L.t("Descifrado: ", "Decrypted: ") + o.name, L.t("Abrir", "Open")) { openFile(FItem(o)) }
                        else Snack.show(view, L.t("Descifrado: ", "Decrypted: ") + fmtItems(out.size).lowercase())
                    }
                    err !is Cancelled -> Snack.show(view, L.t("Error: ", "Error: ") + (err.message ?: ""))
                }
            }
        }
        d.show(); p.requestFocus()
    }

    // ---------- Papelera ----------
    private fun trashSub(it: FItem): String {
        val e = it.extra as? Trash.Entry ?: return ""
        val left = Trash.daysLeft(e)
        return (if (it.isDir) "" else fmtSize(it.size) + "  ·  ") + when (left) { -1 -> L.t("se queda hasta que la vacíes", "stays until you empty it"); 0, 1 -> L.t("se borra mañana", "deleted tomorrow"); else -> L.t("se borra en $left días", "deleted in $left days") }
    }

    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private fun searchSub(it: FItem): String = (it.extra as? String)?.let { s -> s + "  ·  " } .orEmpty() + (it.file.parent ?: "").removePrefix(Storage.root.absolutePath).ifEmpty { "/" }

    private fun trashEntries() = adapter.selectedItems().mapNotNull { it.extra as? Trash.Entry }

    /** Vista previa en la papelera: ver la foto o el video antes de recuperar o borrar */
    private fun trashPreview(it: FItem) {
        val e = it.extra as? Trash.Entry ?: return
        val kind = if (e.isDir) Kind.FOLDER else kindOf(e.name, false)
        val box = a.vbox()
        if (!e.isDir && Thumbs.has(kind)) {
            val fr = FrameLayout(a).apply { background = round(0xFF111318.toInt(), 18f); clipToOutline = true; outlineProvider = RoundOutline(18f.dp) }
            val iv = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            fr.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            if (kind == Kind.VIDEO || kind == Kind.AUDIO) fr.addView(ImageView(a).apply { setImageDrawable(Ic("play", Color.WHITE, 2.4f)); background = round(0x66000000, 30f); setPadding(14.dp, 14.dp, 14.dp, 14.dp) }, FrameLayout.LayoutParams(60.dp, 60.dp, Gravity.CENTER))
            Thumbs.load(iv, e.file, kind, 900) { ok -> if (!ok) iv.setImageDrawable(Ic(kind.icon, kind.color, 1.6f)) }
            if (kind == Kind.IMAGE || kind == Kind.VIDEO || kind == Kind.AUDIO || kind == Kind.PDF) fr.setOnClickListener { ViewerActivity.open(a, e.file, name = e.name) }
            box.addView(fr, lp(MATCH, 260.dp))
            fr.alpha = 0f; fr.scaleX = 0.92f; fr.scaleY = 0.92f; fr.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).start()
        } else box.addView(ImageView(a).apply { setImageDrawable(Ic(kind.icon, kind.color, 1.6f)) }, lp(72.dp, 72.dp).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val left = Trash.daysLeft(e)
        fun info(k: String, v: String) { val r = a.hbox(); r.addView(a.label(k, 13f, Pal.sub), lp(96.dp, WRAP)); r.addView(a.label(v, 13f, Pal.text, lines = 3), lp(0, WRAP, 1f)); box.addView(r, lp(MATCH, WRAP).m(t = 8.dp)) }
        box.getChildAt(0).let { (it.layoutParams as? android.widget.LinearLayout.LayoutParams)?.bottomMargin = 6.dp }
        info(L.t("Tamaño", "Size"), fmtSize(e.size))
        info(L.t("Estaba en", "Was in"), (File(e.orig).parent ?: "").removePrefix(Storage.root.absolutePath).ifEmpty { "/" })
        info(L.t("Borrado", "Deleted"), fmtDate(e.time))
        info(L.t("Se borra en", "Gone in"), if (left < 0) L.t("Nunca (hasta que la vacíes)", "Never (until you empty it)") else L.t("$left días", "$left days"))
        val d = Dlg(a).title(e.name)
        d.add(box)
        d.btn(L.t("Borrar ya", "Delete now"), Pal.danger) {
            Ops.run(a, L.t("Borrando", "Deleting"), { job -> Trash.remove(listOf(e), job) }) { refresh() }
        }
        d.btn(L.t("Recuperar", "Restore")) {
            var back: List<File> = emptyList()
            Ops.run(a, L.t("Restaurando", "Restoring"), { job -> back = Trash.restore(listOf(e), job) }) { err ->
                Ops.scan(ctx, back); refresh()
                if (err == null) Snack.show(view, L.t("Recuperado en su carpeta: ", "Restored to its folder: ") + e.name)
            }
        }
        d.show()
    }

    private fun restoreSel() {
        val e = trashEntries()
        if (e.isEmpty()) return
        var back: List<File> = emptyList()
        Ops.run(a, L.t("Restaurando", "Restoring"), { job -> back = Trash.restore(e, job) }) { err ->
            Ops.scan(ctx, back); exitSelection(); refresh()
            if (err == null) Snack.show(view, L.t("Restaurado: ", "Restored: ") + fmtItems(back.size).lowercase())
        }
    }

    private fun deleteForeverSel() {
        val e = trashEntries()
        if (e.isEmpty()) return
        Dlg(ctx).title(L.t("¿Borrar para siempre?", "Delete forever?"))
            .message(L.t("${fmtItems(e.size)} se borrarán y no se podrán recuperar.", "${fmtItems(e.size)} will be deleted and can't be recovered.") + e.sumOf { it.size }.let { t -> if (t >= 100L * 1024 * 1024) L.t("\n\nOjo: es algo grande, ${fmtSize(t)}.", "\n\nHeads up: it's big, ${fmtSize(t)}.") + (e.maxByOrNull { it.size }?.let { b -> L.t(" Lo más grande: ${b.name} (${fmtSize(b.size)}).", " Biggest: ${b.name} (${fmtSize(b.size)}).") } ?: "") else "" })
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Borrar", "Delete"), Pal.danger) {
                Ops.run(a, L.t("Borrando", "Deleting"), { job -> Trash.remove(e, job) }) { exitSelection(); refresh() }
            }.show()
    }

    private fun trashDays() {
        val d = Dlg(ctx).title(L.t("Vaciar la papelera sola", "Empty the trash automatically"))
            .message(L.t("Lo que lleve más tiempo que esto en la papelera se borra para siempre. Un día antes te aviso.", "Anything older than this in the trash is deleted forever. I'll warn you a day before."))
        for (n in Trash.choices) d.option("clock", Trash.daysName(n), selected = Trash.DAYS == n) {
            Prefs.sp.edit().putInt("trash_days", n).apply(); StorageAlert.schedule(ctx); refresh()
            sub.text = if (n == 0) L.t("No se vacía sola", "Never empties itself") else L.t("Lo borrado se queda aquí $n días", "Deleted items stay here for $n days")
        }
        d.btn(L.t("Cerrar", "Close"), Pal.sub).show()
    }

    private fun emptyTrash() {
        val all = Trash.load()
        if (all.isEmpty()) { ctx.toast(L.t("La papelera ya está vacía", "Trash is already empty")); return }
        Dlg(ctx).title(L.t("¿Vaciar la papelera?", "Empty trash?"))
            .message(L.t("Se borrarán ${fmtItems(all.size).lowercase()} para siempre.", "${fmtItems(all.size)} will be deleted forever."))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Vaciar", "Empty"), Pal.danger) {
                Ops.run(a, L.t("Vaciando", "Emptying"), { job -> Trash.remove(all, job) }) { refresh(); Snack.show(view, L.t("Papelera vacía", "Trash emptied")) }
            }.show()
    }
}

@Suppress("unused")
private fun LinearLayout.unused() {}

/** Cuadrícula de fotos agrupada por día: el título del día va encima y cada día empieza en una fila nueva */
class GalleryDays(ctx: android.content.Context, private val cols: Int, private val items: () -> List<FItem>, private val date: (FItem) -> Long) : RecyclerView.ItemDecoration() {
    private val headH = 50.dp
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Pal.text; textSize = 15.5f * ctx.resources.displayMetrics.scaledDensity; typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val fmt = java.text.SimpleDateFormat(if (L.es) "EEEE d 'de' MMMM 'de' yyyy" else "EEEE, MMMM d, yyyy", if (L.es) java.util.Locale("es") else java.util.Locale.US)
    // por cada foto: su lugar dentro del día (0, 1, 2...) y el nombre del día
    private var key = ""
    private var pos = IntArray(0); private var size = IntArray(0); private var label = arrayOf<String>()
    private fun calc() {
        val l = items()
        val k = "${l.size}:${l.firstOrNull()?.path}:${l.lastOrNull()?.path}"
        if (k == key) return
        key = k
        pos = IntArray(l.size); size = IntArray(l.size); label = Array(l.size) { "" }
        var start = 0
        for (i in l.indices) {
            val d = fmt.format(java.util.Date(date(l[i]))).replaceFirstChar { it.uppercase() }
            label[i] = d
            if (i > 0 && d != label[i - 1]) start = i
            pos[i] = i - start
        }
        // cuántas fotos tiene el día de cada foto
        var i = 0
        while (i < l.size) { var j = i; while (j + 1 < l.size && label[j + 1] == label[i]) j++; for (x in i..j) size[x] = j - i + 1; i = j + 1 }
    }
    val spans = object : GridLayoutManager.SpanSizeLookup() {
        override fun getSpanSize(p: Int): Int {
            calc(); if (p !in pos.indices) return 1
            // la última foto del día ocupa lo que queda de la fila, así el día siguiente empieza en fila nueva
            return if (pos[p] == size[p] - 1) cols - pos[p] % cols else 1
        }
    }
    override fun getItemOffsets(out: android.graphics.Rect, v: View, parent: RecyclerView, st: RecyclerView.State) {
        val p = parent.getChildAdapterPosition(v); calc()
        if (p in pos.indices && pos[p] < cols) out.top = headH
    }
    override fun onDraw(c: android.graphics.Canvas, parent: RecyclerView, st: RecyclerView.State) {
        calc()
        for (i in 0 until parent.childCount) {
            val v = parent.getChildAt(i); val p = parent.getChildAdapterPosition(v)
            if (p !in pos.indices || pos[p] != 0) continue
            c.drawText(label[p], parent.paddingLeft + 8f.dp, v.top + v.translationY - 16f.dp, paint)
        }
    }
}
