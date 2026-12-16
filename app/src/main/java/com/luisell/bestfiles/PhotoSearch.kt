package com.luisell.bestfiles

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Buscar en las fotos por lo que tienen (perro, carro, playa...) y por el texto que aparece en ellas.
 * Todo se hace en el teléfono, sin internet. La primera vez revisa todas las fotos (puede tardar) y lo guarda.
 */
object PhotoIndex {
    class Entry(val path: String, val size: Long, val mod: Long, val labels: List<String>, val text: String)

    private val map = HashMap<String, Entry>()
    private var loaded = false
    @Volatile var running = false; private set
    @Volatile var done = 0; private set
    @Volatile var total = 0; private set
    val listeners = ArrayList<() -> Unit>()
    private fun changed() = Ops.main.post { listeners.toList().forEach { it() } }

    private fun file(c: Context) = File(c.filesDir, "fotos-indice.txt")
    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.Builder().setConfidenceThreshold(0.62f).build()) }

    fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

    @Synchronized fun load(c: Context) {
        if (loaded) return
        loaded = true
        try { file(c).forEachLine { l -> try { val j = JSONObject(l); val e = Entry(j.getString("p"), j.optLong("s"), j.optLong("m"), j.optString("l").split(',').filter { it.isNotEmpty() }, j.optString("t")); map[e.path] = e } catch (_: Exception) {} } } catch (_: Exception) {}
    }

    @Synchronized private fun save(c: Context) {
        try { file(c).bufferedWriter().use { w -> for (e in map.values) { w.write(JSONObject().put("p", e.path).put("s", e.size).put("m", e.mod).put("l", e.labels.joinToString(",")).put("t", e.text).toString()); w.newLine() } } } catch (_: Exception) {}
    }

    val count: Int get() = map.size

    /** Fotos del teléfono (las más nuevas primero) */
    private fun photos(c: Context): List<Triple<String, Long, Long>> {
        val out = ArrayList<Triple<String, Long, Long>>()
        try {
            c.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media.DATA, MediaStore.Images.Media.SIZE, MediaStore.Images.Media.DATE_MODIFIED), null, null, MediaStore.Images.Media.DATE_MODIFIED + " DESC")?.use { cur ->
                while (cur.moveToNext()) {
                    val p = cur.getString(0) ?: continue
                    if (p.contains("/.") || p.startsWith(Trash.dir.absolutePath)) continue
                    out.add(Triple(p, cur.getLong(1), cur.getLong(2)))
                }
            }
        } catch (_: Exception) {}
        return out
    }

    private fun decode(path: String, max: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(path, o)
        var s = 1; while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    } catch (_: Throwable) { null }

    /** Revisa las fotos nuevas (en segundo plano). Se puede buscar mientras tanto. */
    fun start(c: Context) {
        if (running) return
        running = true
        Thread {
            try {
                load(c)
                val all = photos(c)
                val alive = all.map { it.first }.toHashSet()
                synchronized(this) { map.keys.retainAll(alive) }
                val todo = all.filter { (p, s, m) -> map[p]?.let { it.size != s || it.mod != m } ?: true }
                total = all.size; done = all.size - todo.size; changed()
                val pool = Executors.newFixedThreadPool(2)
                val n = AtomicInteger(0)
                for ((p, s, m) in todo) pool.execute {
                    val bm = decode(p, 1280)
                    var labels = emptyList<String>(); var text = ""
                    if (bm != null) {
                        val img = InputImage.fromBitmap(bm, 0)
                        labels = try { Tasks.await(labeler.process(img)).sortedByDescending { it.confidence }.take(8).map { it.text } } catch (_: Exception) { emptyList() }
                        text = try { TextOut.ocr(bm).replace(Regex("\\s+"), " ").trim().take(800) } catch (_: Exception) { "" }
                        bm.recycle()
                    }
                    synchronized(this) { map[p] = Entry(p, s, m, labels, text) }
                    done++
                    if (n.incrementAndGet() % 25 == 0) { save(c); changed() }
                }
                pool.shutdown(); pool.awaitTermination(3, java.util.concurrent.TimeUnit.HOURS)
                save(c)
            } finally { running = false; changed() }
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    class Hit(val entry: Entry, val why: String, val score: Int)

    /** Busca: palabras en español o inglés, en lo que tiene la foto, en su texto o en su nombre */
    fun search(q: String): List<Hit> {
        val words = norm(q).split(' ').filter { it.length >= 2 }
        if (words.isEmpty()) return emptyList()
        val out = ArrayList<Hit>()
        val snap = synchronized(this) { map.values.toList() }
        for (e in snap) {
            if (!FolderLock.visible(File(e.path))) continue
            var score = 0; var why = ""
            var all = true
            for (w in words) {
                val lab = e.labels.firstOrNull { l -> Labels.words(l).any { it.startsWith(w) } }
                val t = norm(e.text); val ti = t.indexOf(w)
                when {
                    lab != null -> { score += 3; if (why.isEmpty()) why = Labels.es(lab) }
                    ti >= 0 -> { score += 2; if (why.isEmpty()) {
                        var a0 = maxOf(0, ti - 14); if (a0 > 0) a0 = e.text.indexOf(' ', a0).let { if (it in 0 until ti) it + 1 else ti }
                        var b0 = minOf(e.text.length, ti + w.length + 18); if (b0 < e.text.length) b0 = e.text.lastIndexOf(' ', b0).let { if (it > ti + w.length) it else b0 }
                        why = "“" + e.text.substring(a0, b0).trim() + "”" } }
                    norm(File(e.path).name).contains(w) -> { score += 1; if (why.isEmpty()) why = File(e.path).name }
                    else -> all = false
                }
            }
            if (all && score > 0) out.add(Hit(e, why, score))
        }
        return out.sortedWith(compareByDescending<Hit> { it.score }.thenByDescending { it.entry.mod })
    }

    /** Lo que más aparece en tus fotos (para sugerir) */
    fun top(n: Int): List<String> = synchronized(this) { map.values.flatMap { it.labels } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(n).map { it.key }
}

/** Nombres en español de lo que reconoce ML Kit (y otras formas de decirlo) */
object Labels {
    private val es = mapOf(
        "Dog" to "perro,perros,mascota", "Cat" to "gato,gatos,mascota", "Bird" to "pajaro,ave,pajaros", "Pet" to "mascota", "Horse" to "caballo", "Fish" to "pez,pescado", "Insect" to "insecto", "Butterfly" to "mariposa",
        "Car" to "carro,auto,coche,vehiculo", "Vehicle" to "vehiculo,carro", "Bicycle" to "bicicleta,bici", "Motorcycle" to "moto,motocicleta", "Bus" to "autobus,guagua", "Truck" to "camion,camioneta", "Boat" to "bote,barco,lancha", "Airplane" to "avion", "Train" to "tren", "Wheel" to "rueda,llanta", "Tire" to "llanta,goma",
        "Food" to "comida", "Pizza" to "pizza", "Cake" to "pastel,bizcocho,torta", "Bread" to "pan", "Fruit" to "fruta", "Vegetable" to "vegetal,verdura", "Cookie" to "galleta", "Cheeseburger" to "hamburguesa", "Hot dog" to "hot dog,perro caliente", "Sushi" to "sushi", "Coffee" to "cafe", "Drink" to "bebida", "Juice" to "jugo", "Wine" to "vino", "Beer" to "cerveza", "Cup" to "taza,vaso", "Plate" to "plato", "Dessert" to "postre", "Icing" to "glaseado",
        "Beach" to "playa", "Sea" to "mar", "Lake" to "lago", "River" to "rio", "Waterfall" to "cascada", "Mountain" to "montana", "Sky" to "cielo", "Cloud" to "nube,nubes", "Sunset" to "atardecer,puesta de sol", "Snow" to "nieve", "Tree" to "arbol,arboles", "Plant" to "planta", "Flower" to "flor,flores", "Garden" to "jardin", "Grass" to "hierba,grama", "Park" to "parque", "Desert" to "desierto", "Rainbow" to "arcoiris", "Moon" to "luna", "Star" to "estrella", "Fireworks" to "fuegos artificiales", "Pool" to "piscina,alberca",
        "Building" to "edificio", "House" to "casa", "Skyscraper" to "rascacielos", "Bridge" to "puente", "Church" to "iglesia", "Tower" to "torre", "Room" to "cuarto,habitacion", "Kitchen" to "cocina", "Bathroom" to "bano", "Bedroom" to "dormitorio,cuarto", "Couch" to "sofa,mueble", "Chair" to "silla", "Table" to "mesa", "Bed" to "cama", "Door" to "puerta", "Window" to "ventana", "Stairs" to "escaleras", "Shelf" to "estante", "Lamp" to "lampara",
        "Selfie" to "selfie,autofoto,persona", "Smile" to "sonrisa,persona", "Hand" to "mano,manos", "Beard" to "barba", "Hair" to "pelo,cabello", "Eyelash" to "pestanas", "Baby" to "bebe", "Team" to "equipo,grupo", "Crowd" to "multitud,gente", "Dance" to "baile", "Wedding" to "boda", "Party" to "fiesta", "Concert" to "concierto", "Sports" to "deporte", "Gymnastics" to "gimnasia", "Swimming" to "natacion",
        "Shoe" to "zapato,tenis,zapatos", "Sneakers" to "tenis,zapatillas", "Jacket" to "chaqueta,abrigo", "Jeans" to "jeans,pantalon", "Hat" to "sombrero,gorra", "Glasses" to "lentes,gafas", "Sunglasses" to "lentes de sol,gafas de sol", "Bag" to "bolso,mochila,cartera", "Handbag" to "bolso,cartera", "Watch" to "reloj", "Jewelry" to "joya,joyas", "Necklace" to "collar", "Shirt" to "camisa", "Dress" to "vestido", "Clothing" to "ropa", "Underwear" to "ropa interior",
        "Computer" to "computadora,ordenador,laptop", "Laptop" to "laptop,computadora", "Mobile phone" to "telefono,celular,movil", "Television" to "television,tele,tv", "Monitor" to "monitor,pantalla", "Screenshot" to "captura,pantallazo", "Keyboard" to "teclado", "Camera" to "camara", "Cable" to "cable,cables", "Musical instrument" to "instrumento", "Guitar" to "guitarra", "Piano" to "piano", "Toy" to "juguete", "Balloon" to "globo", "Christmas" to "navidad", "Gift" to "regalo", "Paper" to "papel,documento,recibo", "Receipt" to "recibo,factura", "Poster" to "cartel,afiche", "Menu" to "menu", "Bottle" to "botella", "Flag" to "bandera", "Map" to "mapa", "Money" to "dinero", "Pattern" to "patron,diseno",
    )
    fun es(label: String): String = es[label]?.substringBefore(',')?.replaceFirstChar { it.uppercase() } ?: label
    fun words(label: String): List<String> = (listOf(PhotoIndex.norm(label)) + (es[label]?.split(',') ?: emptyList()).map { PhotoIndex.norm(it) })
}

// =================== PANTALLA: BUSCAR EN FOTOS ===================
class PhotoSearchScreen(a: MainActivity, private val start: String? = null) : Screen(a) {
    override val view = FrameLayout(a)
    private val status = a.label("", 12.5f, Pal.sub, lines = 2)
    private val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progressTintList = android.content.res.ColorStateList.valueOf(Pal.accent) }
    private val chips = a.hbox()
    private val hint = a.label("", 14f, Pal.sub).apply { gravity = Gravity.CENTER; setPadding(24.dp, 40.dp, 24.dp, 0) }
    private val grid = RecyclerView(a)
    private var hits: List<PhotoIndex.Hit> = emptyList()
    private val et = a.inputField(start ?: "", L.t("Ej: perro, playa, recibo, una palabra...", "E.g.: dog, beach, receipt, a word...")).apply { background = null; typeface = android.graphics.Typeface.DEFAULT }
    private val listener = { paintStatus(); if (et.text.isNotBlank()) search() }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val top = a.hbox().apply { setPadding(6.dp, 6.dp, 12.dp, 6.dp); minimumHeight = 60.dp }
        top.addView(a.iconBtn("back") { a.onBackPressed() })
        val sb = a.hbox().apply { background = round(Pal.card, 22f); setPadding(14.dp, 0, 8.dp, 0) }
        sb.addView(ImageView(a).apply { setImageDrawable(Ic("search", Pal.sub)) }, lp(20.dp, 20.dp).m(r = 6.dp))
        sb.addView(et.apply { setPadding(4.dp, 13.dp, 4.dp, 13.dp); textSize = 15.5f }, lp(0, WRAP, 1f))
        top.addView(sb, lp(0, WRAP, 1f).m(l = 4.dp))
        outer.addView(top, lp(MATCH, WRAP))
        val info = a.vbox().apply { setPadding(18.dp, 2.dp, 18.dp, 6.dp) }
        info.addView(status, lp(MATCH, WRAP))
        info.addView(bar, lp(MATCH, 6.dp).m(t = 6.dp))
        outer.addView(info, lp(MATCH, WRAP))
        outer.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; setPadding(14.dp, 4.dp, 14.dp, 8.dp); clipToPadding = false; addView(chips) }, lp(MATCH, WRAP))
        val body = FrameLayout(a)
        grid.layoutManager = GridLayoutManager(a, 3)
        grid.setPadding(10.dp, 0, 10.dp, 40.dp); grid.clipToPadding = false
        grid.adapter = Adapter()
        body.addView(grid, FrameLayout.LayoutParams(MATCH, MATCH))
        body.addView(hint, FrameLayout.LayoutParams(MATCH, WRAP))
        outer.addView(body, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))
        et.addTextChangedListener(object : TextWatcher {
            val run = Runnable { search() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { et.removeCallbacks(run); et.postDelayed(run, 300) }
        })
        PhotoIndex.listeners.add(listener)
        Ops.io.execute { PhotoIndex.load(a); Ops.main.post { paintStatus(); paintChips(); search() } }
        PhotoIndex.start(a)
        paintStatus()
        if (start == null) et.postDelayed({ et.requestFocus(); (a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(et, 0) }, 300)
    }

    private fun paintStatus() {
        val t = PhotoIndex.total; val d = PhotoIndex.done
        if (PhotoIndex.running && t > 0) {
            status.text = L.t("Revisando tus fotos: $d de $t. Puedes buscar mientras tanto (deja la app abierta para que termine más rápido).", "Checking your photos: $d of $t. You can search meanwhile (keep the app open to finish faster).")
            bar.visibility = View.VISIBLE; bar.progress = (d * 100 / t)
        } else {
            status.text = L.t("${PhotoIndex.count} fotos revisadas. Busca lo que tienen (perro, playa, comida) o el texto que aparece en ellas.", "${PhotoIndex.count} photos checked. Search what's in them (dog, beach, food) or text that appears in them.")
            bar.visibility = View.GONE
            if (chips.childCount == 0) paintChips()
        }
    }

    private fun paintChips() {
        chips.removeAllViews()
        val top = PhotoIndex.top(14)
        val base = if (top.isEmpty()) listOf("Dog", "Car", "Food", "Beach", "Receipt", "Screenshot") else top
        for (l in base.distinctBy { Labels.es(it) }) chips.addView(a.label(Labels.es(l), 13.5f, Pal.text, true).apply {
            setPadding(14.dp, 8.dp, 14.dp, 8.dp); background = ripple(round(Pal.card, 16f), 16f)
            setOnClickListener { et.setText(Labels.es(l)); et.setSelection(et.text.length) }; press(0.94f)
        }, lp(WRAP, WRAP).m(r = 8.dp))
    }

    private fun search() {
        val q = et.text.toString()
        Ops.io.execute {
            val r = PhotoIndex.search(q)
            Ops.main.post {
                if (et.text.toString() != q) return@post
                hits = r; grid.adapter?.notifyDataSetChanged()
                hint.visibility = if (r.isEmpty()) View.VISIBLE else View.GONE
                hint.text = if (q.isBlank()) L.t("Escribe lo que buscas o toca una sugerencia", "Type what you're looking for or tap a suggestion")
                    else if (PhotoIndex.running) L.t("Nada todavía. Sigo revisando fotos...", "Nothing yet. Still checking photos...") else L.t("No encontré fotos con \"$q\"", "No photos with \"$q\"")
            }
        }
    }

    private inner class VH(v: View, val iv: ImageView, val cap: TextView) : RecyclerView.ViewHolder(v)
    private inner class Adapter : RecyclerView.Adapter<VH>() {
        override fun getItemCount() = hits.size
        override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
            val box = FrameLayout(a).apply { layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { setMargins(4.dp, 4.dp, 4.dp, 4.dp) } }
            val sq = SquareFrame(a).apply { background = round(Pal.card, 14f); clipToOutline = true; outlineProvider = RoundOutline(14f.dp) }
            val iv = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            sq.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            val cap = a.label("", 10.5f, Color.WHITE, true, 1).apply { setPadding(6.dp, 3.dp, 6.dp, 4.dp); background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xAA000000.toInt(), 0)) }
            sq.addView(cap, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
            box.addView(sq, FrameLayout.LayoutParams(MATCH, WRAP))
            return VH(box, iv, cap)
        }
        override fun onBindViewHolder(h: VH, i: Int) {
            val e = hits[i].entry; val f = File(e.path)
            h.iv.setImageDrawable(null); Thumbs.load(h.iv, f, Kind.IMAGE, 260) {}
            h.cap.text = hits[i].why
            h.itemView.setOnClickListener { ViewerActivity.open(a, f) }
            h.itemView.setOnLongClickListener { a.push(FilesScreen(a, Mode.Folder(f.parentFile ?: Storage.root))); true }
        }
    }

    override fun back(): Boolean { PhotoIndex.listeners.remove(listener); return false }
}
