package com.luisell.bestfiles

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/** Proteger Best Files con el PIN (el mismo de la Bóveda) o la huella */
object AppLock {
    var on: Boolean
        get() = Prefs.sp.getBoolean("appLock", false); set(v) = Prefs.sp.edit().putBoolean("appLock", v).apply()
    @Volatile var need = true
    private var view: View? = null

    fun check(a: MainActivity) {
        if (!on || !Vault.hasPin() || !need || view != null) return
        show(a)
    }

    private fun show(a: MainActivity) {
        val root = FrameLayout(a).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Pal.accent, Pal.accent2))
            isClickable = true; isFocusable = true
        }
        val col = a.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(30.dp, 70.dp, 30.dp, 30.dp) }
        val logo = FrameLayout(a).apply { background = round(0x33FFFFFF, 28f) }
        logo.addView(ImageView(a).apply { setImageDrawable(Ic("lock", Color.WHITE, 1.8f)) }, FrameLayout.LayoutParams(38.dp, 38.dp, Gravity.CENTER))
        col.addView(logo, lp(84.dp, 84.dp))
        col.addView(a.label("Best Files", 24f, Color.WHITE, true).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP).m(t = 18.dp))
        val msg = a.label(L.t("Escribe tu PIN", "Enter your PIN"), 15f, 0xE6FFFFFF.toInt()).apply { gravity = Gravity.CENTER }
        col.addView(msg, lp(MATCH, WRAP).m(t = 6.dp))
        val dots = a.hbox().apply { gravity = Gravity.CENTER; minimumHeight = 20.dp }
        col.addView(dots, lp(MATCH, WRAP).m(t = 26.dp, b = 26.dp))
        val pin = StringBuilder()
        fun paintDots() {
            dots.removeAllViews()
            repeat(maxOf(4, pin.length)) { i -> dots.addView(View(a).apply { background = round(if (i < pin.length) Color.WHITE else 0x55FFFFFF, 7f) }, lp(14.dp, 14.dp).m(l = 7.dp, r = 7.dp)) }
        }
        fun unlock() {
            need = false
            root.animate().alpha(0f).translationY((-40f).dp).setDuration(280).withEndAction { (root.parent as? ViewGroup)?.removeView(root); view = null }.start()
        }
        fun wrong() {
            msg.text = L.t("PIN incorrecto", "Wrong PIN")
            dots.animate().translationX(14f.dp).setDuration(60).withEndAction { dots.animate().translationX(-14f.dp).setDuration(60).withEndAction { dots.animate().translationX(0f).setDuration(80).start() }.start() }.start()
            pin.clear(); paintDots()
        }
        fun press(k: String) {
            when (k) {
                "<" -> if (pin.isNotEmpty()) pin.deleteCharAt(pin.length - 1)
                "ok" -> { if (Vault.check(pin.toString())) unlock() else wrong(); return }
                "f" -> { Vault.finger(a) { unlock() }; return }
                else -> if (pin.length < 8) pin.append(k)
            }
            paintDots()
            if (pin.length >= 4 && Vault.check(pin.toString())) unlock()
            else if (pin.length == 8) wrong()
        }
        val finger = Vault.useFinger && Vault.canFinger(a)
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", if (finger) "f" else "ok", "0", "<")
        val grid = a.vbox()
        for (r in 0 until 4) {
            val row = a.hbox().apply { gravity = Gravity.CENTER }
            for (c in 0 until 3) {
                val k = keys[r * 3 + c]
                val b = FrameLayout(a).apply { background = ripple(round(0x22FFFFFF, 38f), 38f); setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); press(k) } }.press(0.88f)
                when (k) {
                    "f" -> b.addView(ImageView(a).apply { setImageDrawable(Ic("finger", Color.WHITE, 1.8f)) }, FrameLayout.LayoutParams(30.dp, 30.dp, Gravity.CENTER))
                    "<" -> b.addView(ImageView(a).apply { setImageDrawable(Ic("backspace", Color.WHITE, 1.8f)) }, FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.CENTER))
                    "ok" -> b.addView(ImageView(a).apply { setImageDrawable(Ic("check", Color.WHITE, 2.4f)) }, FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.CENTER))
                    else -> b.addView(a.label(k, 28f, Color.WHITE).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(MATCH, MATCH))
                }
                row.addView(b, lp(76.dp, 76.dp).m(l = 12.dp, r = 12.dp, t = 8.dp, b = 8.dp))
            }
            grid.addView(row, lp(MATCH, WRAP))
        }
        col.addView(grid, lp(MATCH, WRAP))
        root.addView(android.widget.ScrollView(a).apply { addView(col); isFillViewport = true }, FrameLayout.LayoutParams(MATCH, MATCH))
        a.addContentView(root, ViewGroup.LayoutParams(MATCH, MATCH))
        view = root
        paintDots()
        logo.scaleX = 0.6f; logo.scaleY = 0.6f; logo.animate().scaleX(1f).scaleY(1f).setDuration(450).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
        if (finger) root.postDelayed({ Vault.finger(a) { unlock() } }, 400)
    }

    /** Activar o desactivar desde Ajustes */
    fun toggle(a: MainActivity, want: Boolean, done: (Boolean) -> Unit) {
        if (!want) { on = false; done(false); return }
        if (Vault.hasPin()) { on = true; need = false; done(true); return }
        Vault.unlock(a) { on = true; need = false; done(true) }
    }
}

@Suppress("unused") private fun LinearLayout.n() {}
