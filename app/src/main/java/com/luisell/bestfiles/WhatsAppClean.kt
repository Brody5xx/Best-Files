package com.luisell.bestfiles

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/**
 * Limpiar WhatsApp: cuánto ocupan sus fotos, videos, notas de voz, documentos, stickers, estados y copias del chat,
 * y borrar lo que ya no sirve (por antigüedad, o solo lo que tú enviaste).
 * WhatsApp no guarda de qué chat es cada archivo, por eso se ordena por tipo y fecha.
 */
object WhatsAppData {
    enum class Cat(val es: String, val en: String, val icon: String, val color: Int, val match: (String) -> Boolean) {
        IMAGES("Fotos", "Photos", "image", 0xFF22B07D.toInt(), { it.contains("images") }),
        VIDEOS("Videos", "Videos", "video", 0xFFE5484D.toInt(), { it.contains("video") }),
        VOICE("Notas de voz", "Voice notes", "mic", 0xFF9B5CF6.toInt(), { it.contains("voice notes") }),
        AUDIO("Audios y música", "Audio and music", "audio", 0xFF6366F1.toInt(), { it.contains("whatsapp audio") || it.contains("business audio") }),
        DOCS("Documentos", "Documents", "doc", 0xFF3D7BFF.toInt(), { it.contains("documents") }),
        STATUS("Estados vistos", "Viewed statuses", "eye", 0xFF0EA5E9.toInt(), { it.contains(".statuses") }),
        GIFS("GIFs", "GIFs", "gif", 0xFFF97316.toInt(), { it.contains("animated gifs") }),
        STICKERS("Stickers", "Stickers", "sticker", 0xFFF5B400.toInt(), { it.contains("stickers") }),
        BACKUPS("Copias viejas del chat", "Old chat backups", "history", 0xFF64748B.toInt(), { it.contains("/databases/") }),
        OTHER("Otros", "Other", "file", 0xFF8B95A5.toInt(), { true });
        val title get() = L.t(es, en)
    }

    class Item(val file: File, val cat: Cat, val sent: Boolean)

    /** Carpetas de WhatsApp y WhatsApp Business (nuevas y viejas) */
    fun roots(): List<File> {
        val r = Storage.root
        return listOf(File(r, "Android/media/com.whatsapp/WhatsApp"), File(r, "Android/media/com.whatsapp.w4b/WhatsApp Business"), File(r, "WhatsApp"), File(r, "WhatsApp Business"))
            .filter { it.isDirectory }
    }

    fun scan(job: Job): List<Item> {
        val out = ArrayList<Item>()
        for (root in roots()) {
            val st = ArrayDeque<File>(); listOf("Media", "Databases").map { File(root, it) }.filter { it.isDirectory }.forEach { st.add(it) }
            val backups = ArrayList<File>()
            while (st.isNotEmpty()) {
                job.check()
                for (f in st.removeLast().listFiles() ?: continue) {
                    if (f.isDirectory) { st.add(f); continue }
                    if (f.name == ".nomedia" || f.length() == 0L) continue
                    val p = f.absolutePath.lowercase()
                    if (p.contains("/databases/")) { if (f.name.startsWith("msgstore-")) backups += f; continue }   // la copia más reciente (msgstore.db...) no se toca
                    val cat = Cat.values().first { it != Cat.BACKUPS && it.match(p) }
                    if (cat == Cat.OTHER && (p.contains("profile photos") || p.contains("wallpaper"))) continue
                    out += Item(f, cat, p.contains("/sent/") || p.contains("/private/"))
                    job.done++
                }
            }
            backups.forEach { out += Item(it, Cat.BACKUPS, false) }
        }
        return out
    }
}

class WhatsAppScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val col = a.vbox().apply { setPadding(16.dp, 4.dp, 16.dp, 40.dp) }
    private val total = a.label("", 30f, Pal.text, true)
    private val totalSub = a.label("", 13f, Pal.sub)
    private val bar = a.hbox()
    private val list = a.vbox()
    private val ageChips = a.hbox()
    private val sentRow = a.checkRow(L.t("Solo lo que yo envié", "Only what I sent"), false)
    private var items: List<WhatsAppData.Item> = emptyList()
    private var age = 0   // 0 todo, 1 más de 1 mes, 2 más de 3 meses, 3 más de 1 año
    private val ages = listOf(0L, 30L, 90L, 365L)

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val top = a.hbox().apply { setPadding(6.dp, 6.dp, 10.dp, 6.dp); minimumHeight = 60.dp; gravity = Gravity.CENTER_VERTICAL }
        top.addView(a.iconBtn("back") { a.onBackPressed() })
        top.addView(a.label(L.t("Limpiar WhatsApp", "Clean WhatsApp"), 19f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        top.addView(a.iconBtn("refresh") { load() })
        outer.addView(top, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        val head = a.vbox().apply { background = round(Pal.card, 22f); setPadding(18.dp, 16.dp, 18.dp, 16.dp) }
        head.addView(a.label(L.t("WhatsApp ocupa", "WhatsApp uses"), 13.5f, Pal.sub))
        head.addView(total, lp(MATCH, WRAP).m(t = 2.dp))
        head.addView(totalSub)
        head.addView(bar.apply { background = round(Pal.bg, 6f); clipToOutline = true; outlineProvider = RoundOutline(6f.dp) }, lp(MATCH, 12.dp).m(t = 12.dp))
        col.addView(head, lp(MATCH, WRAP).m(t = 4.dp))

        col.addView(a.label(L.t("Más viejos de", "Older than"), 13f, Pal.sub, true), lp(MATCH, WRAP).m(t = 16.dp, b = 6.dp))
        col.addView(android.widget.HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(ageChips) }, lp(MATCH, WRAP))
        sentRow.setOnCheckedChangeListener { _, _ -> paint() }
        col.addView(sentRow, lp(MATCH, WRAP).m(t = 6.dp))
        col.addView(list, lp(MATCH, WRAP).m(t = 8.dp))
        col.addView(a.label(L.t("WhatsApp no guarda de qué chat es cada archivo, por eso aquí se ordena por tipo y por fecha. Lo que borres ya no se podrá ver dentro del chat (sale \"no disponible\"). Lo más reciente de tus chats (la copia de hoy) nunca se toca.",
            "WhatsApp doesn't save which chat each file comes from, so here it's sorted by type and date. What you delete can no longer be seen inside the chat. Your latest chat backup is never touched."), 12.5f, Pal.sub).apply { setLineSpacing(0f, 1.2f) }, lp(MATCH, WRAP).m(t = 14.dp))
        load()
    }

    private fun load() {
        if (WhatsAppData.roots().isEmpty()) {
            total.text = "0 B"; totalSub.text = L.t("No encontré WhatsApp en este teléfono", "WhatsApp wasn't found on this phone"); return
        }
        totalSub.text = L.t("Revisando...", "Checking...")
        Ops.io.execute {
            val l = try { WhatsAppData.scan(Job()) } catch (_: Exception) { emptyList() }
            Ops.main.post { items = l; paint() }
        }
    }

    private fun shown(): List<WhatsAppData.Item> {
        val limit = System.currentTimeMillis() - ages[age] * 86_400_000L
        return items.filter { (age == 0 || it.file.lastModified() < limit) && (!sentRow.isChecked || it.sent) }
    }

    private fun paint() {
        ageChips.removeAllViews()
        listOf(L.t("Todo", "All"), L.t("1 mes", "1 month"), L.t("3 meses", "3 months"), L.t("1 año", "1 year")).forEachIndexed { i, t ->
            val on = i == age
            ageChips.addView(a.label(t, 14f, if (on) Color.WHITE else Pal.text, true).apply {
                setPadding(16.dp, 10.dp, 16.dp, 10.dp); background = ripple(round(if (on) 0xFF25D366.toInt() else Pal.card, 18f), 18f)
                setOnClickListener { age = i; paint() }
            }, lp(WRAP, WRAP).m(r = 8.dp))
        }
        val all = items.sumOf { it.file.length() }
        val sh = shown()
        val groups = sh.groupBy { it.cat }
        total.text = fmtSize(all)
        totalSub.text = L.t("${items.size} archivos", "${items.size} files") + if (sh.size != items.size) L.t("  ·  con este filtro: ${fmtSize(sh.sumOf { it.file.length() })}", "  ·  with this filter: ${fmtSize(sh.sumOf { it.file.length() })}") else ""
        // barra de colores con lo que ocupa cada cosa
        bar.removeAllViews()
        val byCat = items.groupBy { it.cat }.mapValues { e -> e.value.sumOf { it.file.length() } }
        for (c in WhatsAppData.Cat.values()) { val v = byCat[c] ?: 0L; if (v > 0 && all > 0) bar.addView(View(a).apply { setBackgroundColor(c.color) }, lp(0, MATCH, v.toFloat() / all)) }
        list.removeAllViews()
        var i = 0
        for (c in WhatsAppData.Cat.values().sortedByDescending { groups[it]?.sumOf { x -> x.file.length() } ?: 0L }) {
            val g = groups[c] ?: continue
            val size = g.sumOf { it.file.length() }
            val r = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL; background = ripple(round(Pal.card, 18f), 18f); setPadding(14.dp, 12.dp, 10.dp, 12.dp) }
            val ic = FrameLayout(a).apply { background = round(c.color and 0x00FFFFFF or 0x24000000, 14f) }
            ic.addView(ImageView(a).apply { setImageDrawable(Ic(if (c.icon == "gif" || c.icon == "sticker") "image" else c.icon, c.color)) }, FrameLayout.LayoutParams(22.dp, 22.dp, Gravity.CENTER))
            r.addView(ic, lp(44.dp, 44.dp).m(r = 12.dp))
            val tc = a.vbox()
            tc.addView(a.label(c.title, 15.5f, Pal.text, true, 1))
            tc.addView(a.label(fmtItems(g.size) + "  ·  " + fmtSize(size), 12.5f, Pal.sub, lines = 1), lp(MATCH, WRAP).m(t = 2.dp))
            r.addView(tc, lp(0, WRAP, 1f))
            r.addView(a.label(L.t("Borrar", "Delete"), 14f, Pal.danger, true).apply { setPadding(12.dp, 10.dp, 12.dp, 10.dp); background = ripple(round(Pal.danger and 0x00FFFFFF or 0x1A000000, 14f), 14f); setOnClickListener { askDelete(c, g) } })
            r.setOnClickListener {
                // ver la lista (lo más pesado primero) para escoger qué borrar
                a.push(FilesScreen(a, Mode.Items("WhatsApp: " + c.title, g.sortedByDescending { it.file.length() }.map { FItem(it.file) })))
            }
            list.addView(r, lp(MATCH, WRAP).m(b = 8.dp))
            r.popIn(40L * i++, 10f)
        }
        if (groups.isEmpty()) list.addView(a.label(if (items.isEmpty()) L.t("No hay nada que limpiar", "Nothing to clean") else L.t("Nada con este filtro", "Nothing with this filter"), 15f, Pal.sub).apply { gravity = Gravity.CENTER; setPadding(0, 30.dp, 0, 30.dp) }, lp(MATCH, WRAP))
    }

    private fun askDelete(c: WhatsAppData.Cat, g: List<WhatsAppData.Item>) {
        val size = g.sumOf { it.file.length() }
        val forever = a.checkRow(L.t("Borrar para siempre (libera el espacio ya)", "Delete forever (frees the space now)"), false)
        val filt = listOfNotNull(if (age > 0) L.t("más viejos de " + listOf("", "1 mes", "3 meses", "1 año")[age], "older than " + listOf("", "1 month", "3 months", "1 year")[age]) else null, if (sentRow.isChecked) L.t("solo enviados", "only sent") else null)
        Dlg(a).title(L.t("¿Borrar ${c.title.lowercase()}?", "Delete ${c.title.lowercase()}?"))
            .message(fmtItems(g.size) + "  ·  " + fmtSize(size) + (if (filt.isNotEmpty()) "  (" + filt.joinToString(", ") + ")" else "") + "\n\n" +
                L.t("Ya no se verán dentro de los chats de WhatsApp. Si no marcas la casilla, van a la papelera y puedes recuperarlos; el espacio se libera cuando se vacíe.", "They won't show inside WhatsApp chats anymore. If you don't tick the box, they go to the trash and can be restored; the space is freed when it's emptied."))
            .add(forever, lp(MATCH, WRAP).m(t = 6.dp))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Borrar", "Delete"), Pal.danger) {
                val fs = g.map { it.file }
                var entries: List<Trash.Entry> = emptyList()
                Ops.run(a, L.t("Borrando", "Deleting"), { job -> if (forever.isChecked) Ops.deleteForever(fs, job) else entries = Trash.put(fs, job) }) { err ->
                    Ops.scan(a, fs)
                    if (entries.isNotEmpty()) History.addTrash(entries, "WhatsApp: " + c.title)
                    Snack.show(view, if (err != null && err !is Cancelled) L.t("Error: ", "Error: ") + (err.message ?: "") else if (forever.isChecked) L.t("Listo: se liberaron ${fmtSize(size)}", "Done: ${fmtSize(size)} freed") else L.t("Listo: ${fmtSize(size)} a la papelera", "Done: ${fmtSize(size)} moved to trash"))
                    load()
                }
            }.show()
    }

    override fun resume() { load() }
}
