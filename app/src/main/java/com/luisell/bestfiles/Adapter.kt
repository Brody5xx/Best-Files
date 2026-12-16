package com.luisell.bestfiles

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Lista de archivos (en lista o en cuadrícula) con selección múltiple */
class FileAdapter(
    val onClick: (FItem, Int) -> Unit,
    val onLong: (FItem, Int) -> Unit,
    val subText: ((FItem) -> String)? = null,
) : RecyclerView.Adapter<FileAdapter.VH>() {

    val items = ArrayList<FItem>()
    val selected = LinkedHashSet<String>()
    var selecting = false
    var grid = false
    /** Cuadrícula de fotos sin nombres (galería) */
    var photoGrid = false
    var photoCols = 3
    /** Tocar la foto pequeña mientras hay cosas marcadas (para verla sin desmarcar) */
    var onThumb: ((FItem, Int) -> Boolean)? = null
    /** Tocar la miniatura sin estar seleccionando: vista rápida */
    var onQuick: ((FItem, Int) -> Unit)? = null

    class VH(val root: View, val thumbBox: FrameLayout, val icon: ImageView, val thumb: ImageView,
             val name: TextView, val sub: TextView?, val check: ImageView, val playBadge: ImageView) : RecyclerView.ViewHolder(root)

    override fun getItemViewType(position: Int) = if (grid) 1 else 0
    override fun getItemCount() = items.size
    override fun getItemId(position: Int) = items[position].path.hashCode().toLong()

    /** Todos los elementos (items = los que se ven con el filtro de búsqueda) */
    val all = ArrayList<FItem>()
    var filter = ""
        set(v) { field = v; refilter() }
    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
    private fun match(l: List<FItem>): List<FItem> {
        val words = norm(filter).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return l
        return l.filter { f -> val n = norm(f.name); words.all { n.contains(it) } }
    }
    private fun refilter() { items.clear(); items.addAll(match(all)); notifyDataSetChanged() }
    fun setItems(list: List<FItem>) { val c = list.filter { FolderLock.visible(it.file) }; all.clear(); all.addAll(c); refilter() }
    fun appendItems(list0: List<FItem>) { val list = list0.filter { FolderLock.visible(it.file) }; all.addAll(list); val m = match(list); val start = items.size; items.addAll(m); notifyItemRangeInserted(start, m.size) }
    fun selectedItems() = items.filter { it.path in selected }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val c = parent.context
        val thumbBox = FrameLayout(c)
        val icon = ImageView(c)
        val thumb = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true }
        val play = ImageView(c).apply { setImageDrawable(Ic("play", Color.WHITE)); setPadding(5.dp, 5.dp, 4.dp, 5.dp); background = round(0x88000000.toInt(), 20f); visibility = View.GONE }
        val check = ImageView(c).apply { visibility = View.GONE; setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
        if (viewType == 1 && photoGrid) {
            // galería: solo la foto cuadrada, con la marca encima al seleccionar
            // cada foto mide un tercio del ancho, aunque la última del día ocupe el resto de la fila
            val root = object : FrameLayout(c) {
                override fun onMeasure(ws: Int, hs: Int) {
                    val rv = parent as? View
                    val w = View.MeasureSpec.getSize(ws)
                    val cell = if (rv != null && rv.width > 0) (rv.width - rv.paddingLeft - rv.paddingRight) / photoCols else w
                    val inner = View.MeasureSpec.makeMeasureSpec(cell - 4.dp, View.MeasureSpec.EXACTLY)
                    getChildAt(0).measure(inner, inner)
                    setMeasuredDimension(w, cell)
                }
                override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { getChildAt(0).layout(2.dp, 2.dp, 2.dp + getChildAt(0).measuredWidth, 2.dp + getChildAt(0).measuredHeight) }
            }
            thumbBox.background = round(Pal.card2, 12f)
            thumb.outlineProvider = RoundOutline(12f.dp)
            thumbBox.foreground = ripple(null, 12f)
            thumbBox.addView(icon, FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.CENTER))
            thumbBox.addView(thumb, FrameLayout.LayoutParams(MATCH, MATCH))
            thumbBox.addView(play, FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.CENTER))
            thumbBox.addView(check, FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.TOP or Gravity.END).apply { setMargins(0, 7.dp, 7.dp, 0) })
            root.addView(thumbBox, FrameLayout.LayoutParams(MATCH, MATCH))
            root.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            val name = TextView(c).apply { visibility = View.GONE }
            return VH(root, thumbBox, icon, thumb, name, null, check, play)
        }
        if (viewType == 1) {
            val root = c.vbox().apply { setPadding(5.dp, 5.dp, 5.dp, 8.dp); background = ripple(null, 16f) }
            val sq = SquareFrame(c)
            thumbBox.background = round(Pal.card2, 16f)
            thumb.outlineProvider = RoundOutline(16f.dp)
            thumbBox.addView(icon, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
            thumbBox.addView(thumb, FrameLayout.LayoutParams(MATCH, MATCH))
            thumbBox.addView(play, FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.CENTER))
            thumbBox.addView(check, FrameLayout.LayoutParams(26.dp, 26.dp, Gravity.TOP or Gravity.END).apply { setMargins(0, 6.dp, 6.dp, 0) })
            sq.addView(thumbBox, FrameLayout.LayoutParams(MATCH, MATCH))
            root.addView(sq, lp(MATCH, WRAP))
            val name = c.label("", 12.5f, Pal.text, lines = 2).apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(2.dp, 6.dp, 2.dp, 0) }
            root.addView(name, lp(MATCH, WRAP))
            root.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            return VH(root, thumbBox, icon, thumb, name, null, check, play)
        }
        val root = c.hbox().apply { setPadding(14.dp, 9.dp, 14.dp, 9.dp); background = ripple(null, 16f); minimumHeight = 64.dp }
        thumbBox.background = round(Pal.card2, 14f)
        thumb.outlineProvider = RoundOutline(14f.dp)
        thumbBox.addView(icon, FrameLayout.LayoutParams(24.dp, 24.dp, Gravity.CENTER))
        thumbBox.addView(thumb, FrameLayout.LayoutParams(MATCH, MATCH))
        thumbBox.addView(play, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
        root.addView(thumbBox, lp(46.dp, 46.dp).m(r = 14.dp))
        val col = c.vbox()
        val name = c.label("", 15.5f, Pal.text, lines = 1)
        val sub = c.label("", 12.5f, Pal.sub, lines = 1)
        col.addView(name, lp(MATCH, WRAP)); col.addView(sub, lp(MATCH, WRAP).m(t = 4.dp))
        root.addView(col, lp(0, WRAP, 1f))
        root.addView(check, lp(28.dp, 28.dp).m(l = 8.dp))
        root.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        return VH(root, thumbBox, icon, thumb, name, sub, check, play)
    }

    override fun onBindViewHolder(h: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains("sel")) { bindCheck(h, items[position], true); return }
        if (payloads.contains("size")) { val it = items[position]; val tag = Tags.get(it.path); val base = subText?.invoke(it) ?: defaultSub(it); h.sub?.text = if (tag != null && tag.note.isNotBlank()) tag.note.replace('\n', ' ') + "  ·  " + base else base; return }
        super.onBindViewHolder(h, position, payloads)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val it = items[position]
        h.name.text = it.name
        val tag = Tags.get(it.path)
        val tagColor = if (tag != null && tag.color >= 0) Tags.COLORS.getOrNull(tag.color) else null
        // estrella al final si es favorito; puntito de color al principio (en carpetas el color va en la carpeta misma)
        val star = if (Favs.has(it.file)) Ic("starfill", 0xFFF5A524.toInt()).apply { setBounds(0, 0, 16.dp, 16.dp) } else null
        val dot = if (tagColor != null && !it.isDir) Tags.dot(tag!!.color).apply { setBounds(0, 0, 10.dp, 10.dp) } else null
        h.name.setCompoundDrawables(dot, null, star, null); h.name.compoundDrawablePadding = 7.dp
        val base = subText?.invoke(it) ?: defaultSub(it)
        h.sub?.text = if (tag != null && tag.note.isNotBlank()) tag.note.replace('\n', ' ') + "  ·  " + base else base
        val k = it.kind
        val ic = if (k == Kind.FOLDER && tagColor != null) tagColor else k.color
        h.icon.setImageDrawable(Ic(if (k == Kind.FOLDER) "folderfill" else k.icon, ic))
        h.thumbBox.background = round(if (k == Kind.FOLDER) (ic and 0x00FFFFFF or 0x26000000) else (k.color and 0x00FFFFFF or 0x1F000000), if (grid) 16f else 14f)
        h.thumb.setImageDrawable(null); h.thumb.tag = null
        h.thumb.scaleType = if (k == Kind.APK) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        h.thumb.setPadding(if (k == Kind.APK) 6.dp else 0, if (k == Kind.APK) 6.dp else 0, if (k == Kind.APK) 6.dp else 0, if (k == Kind.APK) 6.dp else 0)
        h.icon.visibility = View.VISIBLE
        h.playBadge.visibility = View.GONE
        if (Thumbs.has(k)) {
            val px = if (grid) 260 else 128
            Thumbs.load(h.thumb, it.file, k, px) { fresh ->
                h.icon.visibility = View.INVISIBLE
                if (k == Kind.VIDEO) h.playBadge.visibility = View.VISIBLE
                if (fresh) { h.thumb.alpha = 0f; h.thumb.animate().alpha(1f).setDuration(200).start() }
            }
        }
        bindCheck(h, it, false)
        h.root.setOnClickListener { _ -> val p = h.bindingAdapterPosition; if (p >= 0) onClick(items[p], p) }
        h.root.setOnLongClickListener { _ -> val p = h.bindingAdapterPosition; if (p >= 0) onLong(items[p], p); true }
        if (!grid) {
            h.thumbBox.setOnClickListener { _ ->
                val p = h.bindingAdapterPosition; if (p < 0) return@setOnClickListener
                if (!selecting && onQuick != null) { onQuick?.invoke(items[p], p); return@setOnClickListener }
                if (!(selecting && onThumb?.invoke(items[p], p) == true)) onClick(items[p], p)
            }
            h.thumbBox.setOnLongClickListener { _ -> val p = h.bindingAdapterPosition; if (p >= 0) onLong(items[p], p); true }
        }
    }

    private fun bindCheck(h: VH, it: FItem, animate: Boolean) {
        val sel = it.path in selected
        if (photoGrid) {
            val sc = if (sel) 0.86f else 1f
            if (animate) h.thumbBox.animate().scaleX(sc).scaleY(sc).setDuration(200).start() else { h.thumbBox.scaleX = sc; h.thumbBox.scaleY = sc }
        } else
        h.root.background = ripple(if (sel) round(Pal.accentSoft, 16f) else null, 16f)
        if (!selecting) { h.check.visibility = View.GONE; return }
        h.check.visibility = View.VISIBLE
        if (sel) {
            h.check.setImageDrawable(Ic("check", Color.WHITE, 2.6f)); h.check.background = round(Pal.accent, 14f)
        } else {
            h.check.setImageDrawable(null); h.check.background = round(if (grid) 0x55000000 else 0, 14f, 2.dp, if (grid) Color.WHITE else Pal.sub)
        }
        if (animate) {
            h.check.scaleX = 0.5f; h.check.scaleY = 0.5f
            h.check.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(3f)).start()
        }
    }

    private fun defaultSub(it: FItem): String =
        if (it.isDir) (if (FolderLock.isLockedDir(it.file)) L.t("Protegida  ·  ", "Protected  ·  ") else "") + (if (it.count >= 0) fmtItems(it.count) + "  ·  " else "") + folderSize(it) + fmtDate(it.modified)
        else fmtSize(it.size) + "  ·  " + fmtDate(it.modified)

    /** Peso de la carpeta: si todavía no se sabe, se pide y la fila se actualiza sola */
    private fun folderSize(it: FItem): String {
        if (!FolderSize.on || it.extra is Trash.Entry) return ""
        FolderSize.cached(it.file)?.let { s -> return fmtSize(s) + "  ·  " }
        val path = it.path
        FolderSize.get(it.file) { _ -> val i = items.indexOfFirst { x -> x.path == path }; if (i >= 0) notifyItemChanged(i, "size") }
        return "…  ·  "
    }
}

class SquareFrame(c: android.content.Context) : FrameLayout(c) {
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}

class RoundOutline(val r: Float) : android.view.ViewOutlineProvider() {
    override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
}

@Suppress("unused")
private fun LinearLayout.noop() {}
