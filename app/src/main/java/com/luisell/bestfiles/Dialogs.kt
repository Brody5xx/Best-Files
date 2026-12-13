package com.luisell.bestfiles

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/** Ventana bonita con bordes redondeados y animación al abrir */
class Dlg(val ctx: Context) {
    val d = Dialog(ctx)
    val box = ctx.vbox().apply {
        background = round(Pal.card, 26f)
        setPadding(22.dp, 22.dp, 22.dp, 14.dp)
        elevation = 12f.dp
    }
    private val body = ctx.vbox()
    private val btns = ctx.hbox().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
    var onDismiss: (() -> Unit)? = null

    init {
        box.addView(body, lp(MATCH, WRAP))
        box.addView(btns, lp(MATCH, WRAP).m(t = 14.dp))
    }

    fun title(t: String) = apply { body.addView(ctx.label(t, 19f, Pal.text, true), lp(MATCH, WRAP).m(b = 10.dp)) }
    fun message(m: String) = apply { body.addView(ctx.label(m, 15f, Pal.sub).apply { setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }, lp(MATCH, WRAP).m(b = 6.dp)) }
    fun add(v: View, params: LinearLayout.LayoutParams = lp(MATCH, WRAP)) = apply { body.addView(v, params) }
    fun scrollable(v: View) = apply {
        body.addView(ScrollView(ctx).apply { addView(v); isVerticalScrollBarEnabled = false }, lp(MATCH, WRAP))
    }

    fun btn(text: String, color: Int = Pal.accent, close: Boolean = true, action: () -> Unit = {}) = apply {
        val b = ctx.label(text, 15f, color, true).apply {
            setPadding(16.dp, 12.dp, 16.dp, 12.dp)
            background = ripple(null, 14f)
            setOnClickListener { if (close) dismiss(); action() }
            press()
        }
        btns.addView(b)
    }

    /** Fila de opción con ícono (para menús en ventana) */
    fun option(icon: String?, text: String, color: Int = Pal.text, selected: Boolean = false, action: () -> Unit) = apply {
        val row = ctx.hbox().apply {
            setPadding(12.dp, 13.dp, 12.dp, 13.dp)
            background = ripple(if (selected) round(Pal.accentSoft, 14f) else null, 14f)
            setOnClickListener { dismiss(); action() }
        }
        if (icon != null) row.addView(ImageView(ctx).apply { setImageDrawable(Ic(icon, if (selected) Pal.accent else color)) }, lp(22.dp, 22.dp).m(r = 14.dp))
        row.addView(ctx.label(text, 15.5f, if (selected) Pal.accent else color, selected), lp(0, WRAP, 1f))
        if (selected) row.addView(ImageView(ctx).apply { setImageDrawable(Ic("check", Pal.accent, 2.2f)) }, lp(20.dp, 20.dp))
        body.addView(row, lp(MATCH, WRAP))
    }

    fun show(): Dlg {
        val wrap = FrameLayout(ctx)
        wrap.addView(box, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER).apply { setMargins(20.dp, 20.dp, 20.dp, 20.dp) })
        d.setContentView(wrap)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(MATCH, WRAP)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.45f)
        }
        d.setOnDismissListener { onDismiss?.invoke() }
        box.scaleX = 0.88f; box.scaleY = 0.88f; box.alpha = 0f
        d.show()
        box.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(280).setInterpolator(OvershootInterpolator(1.4f)).start()
        return this
    }

    fun dismiss() { try { d.dismiss() } catch (_: Exception) {} }
}

fun Context.inputField(text: String, hint: String) = EditText(this).apply {
    setText(text); this.hint = hint; textSize = 16f
    setTextColor(Pal.text); setHintTextColor(Pal.sub)
    setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    background = round(Pal.card2, 14f)
    setPadding(16.dp, 14.dp, 16.dp, 14.dp)
    backgroundTintList = null
}

/** Pide un nombre (renombrar, carpeta nueva, zip) */
fun Activity.askName(title: String, start: String, okText: String, selectBase: Boolean = true, onOk: (String) -> Unit) {
    val et = inputField(start, L.t("Nombre", "Name"))
    val dlg = Dlg(this).title(title).add(et)
    dlg.btn(L.t("Cancelar", "Cancel"), Pal.sub)
    dlg.btn(okText, close = false) {
        val n = et.text.toString().trim()
        if (n.isEmpty() || n.contains('/') || n == "." || n == "..") { et.error = L.t("Nombre no válido", "Invalid name"); return@btn }
        dlg.dismiss(); onOk(n)
    }
    dlg.show()
    et.requestFocus()
    val dot = start.lastIndexOf('.')
    if (selectBase && dot > 0) et.setSelection(0, dot) else et.selectAll()
    dlg.d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    et.postDelayed({ (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(et, 0) }, 200)
}

/** Ventana de progreso para copiar, mover, comprimir... */
class ProgressDlg(val act: Activity, title: String, onCancel: () -> Unit) {
    private val dlg = Dlg(act)
    private val name = act.label("", 14f, Pal.sub, lines = 1)
    private val pct = act.label("", 14f, Pal.text, true)
    private val bar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000; progressTintList = ColorStateList.valueOf(Pal.accent)
        progressBackgroundTintList = ColorStateList.valueOf(Pal.line)
    }
    init {
        dlg.title(title)
        val row = act.hbox()
        row.addView(name, lp(0, WRAP, 1f)); row.addView(pct, lp(WRAP, WRAP).m(l = 10.dp))
        dlg.add(row).add(bar, lp(MATCH, WRAP).m(t = 10.dp))
        dlg.btn(L.t("Cancelar", "Cancel"), Pal.danger) { onCancel() }
        dlg.d.setCancelable(false)
    }
    fun show() { dlg.show() }
    fun update(n: String, f: Float) {
        name.text = n
        if (f < 0) { bar.isIndeterminate = true; pct.text = "" }
        else { bar.isIndeterminate = false; bar.progress = (f * 1000).toInt(); pct.text = "${(f * 100).toInt()}%" }
    }
    fun dismiss() = dlg.dismiss()
}

/** Avisito abajo con botón (por ejemplo "Deshacer") */
object Snack {
    private var current: View? = null
    private val h = Handler(Looper.getMainLooper())
    fun show(root: ViewGroup, text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        current?.let { root.removeView(it) }
        h.removeCallbacksAndMessages(null)
        val ctx = root.context
        val v = ctx.hbox().apply {
            background = round(if (Pal.dark) 0xFF2C3140.toInt() else 0xFF1F2430.toInt(), 16f)
            setPadding(18.dp, 6.dp, 8.dp, 6.dp); elevation = 10f.dp; minimumHeight = 52.dp
        }
        v.addView(ctx.label(text, 14.5f, Color.WHITE, lines = 2), lp(0, WRAP, 1f))
        if (action != null) v.addView(ctx.label(action, 14.5f, 0xFF8FB2FF.toInt(), true).apply {
            setPadding(14.dp, 12.dp, 14.dp, 12.dp); background = ripple(null, 12f)
            setOnClickListener { hide(root, v); onAction?.invoke() }
        })
        val p = if (root is FrameLayout) FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(14.dp, 0, 14.dp, 18.dp) }
        else ViewGroup.LayoutParams(MATCH, WRAP)
        root.addView(v, p)
        current = v
        v.translationY = 120f.dp; v.alpha = 0f
        v.animate().translationY(0f).alpha(1f).setDuration(320).setInterpolator(DecelerateInterpolator(2f)).start()
        h.postDelayed({ hide(root, v) }, 4500)
    }
    private fun hide(root: ViewGroup, v: View) {
        v.animate().translationY(120f.dp).alpha(0f).setDuration(220).withEndAction { root.removeView(v); if (current == v) current = null }.start()
    }
}

/** Menú flotante con íconos y animación */
object PopMenu {
    class Item(val icon: String, val text: String, val color: Int = Pal.text, val action: () -> Unit)
    fun show(anchor: View, items: List<Item>) {
        val ctx = anchor.context
        val box = ctx.vbox().apply { background = round(Pal.card, 18f); elevation = 14f.dp; setPadding(6.dp, 6.dp, 6.dp, 6.dp) }
        val pw = PopupWindow(box, 240.dp, WRAP, true)
        pw.elevation = 14f.dp
        pw.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        items.forEachIndexed { i, it ->
            val row = ctx.hbox().apply {
                setPadding(14.dp, 13.dp, 14.dp, 13.dp); background = ripple(null, 12f)
                setOnClickListener { _ -> pw.dismiss(); it.action() }
            }
            row.addView(ImageView(ctx).apply { setImageDrawable(Ic(it.icon, it.color)) }, lp(21.dp, 21.dp).m(r = 14.dp))
            row.addView(ctx.label(it.text, 15f, it.color), lp(0, WRAP, 1f))
            box.addView(row, lp(MATCH, WRAP))
            row.alpha = 0f; row.translationY = (-8f).dp
            row.animate().alpha(1f).translationY(0f).setStartDelay(30L * i).setDuration(220).start()
        }
        box.pivotX = 240f.dp; box.pivotY = 0f
        box.scaleX = 0.8f; box.scaleY = 0.8f; box.alpha = 0f
        pw.showAsDropDown(anchor, -(200).dp, -(36).dp)
        box.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).setInterpolator(DecelerateInterpolator(2f)).start()
    }
}

fun Context.checkRow(text: String, checked: Boolean): CheckBox = CheckBox(this).apply {
    this.text = text; isChecked = checked; setTextColor(Pal.text); textSize = 14.5f
    buttonTintList = ColorStateList.valueOf(Pal.accent)
}

@Suppress("unused")
fun TextView.bold() = apply { paint.isFakeBoldText = true }
