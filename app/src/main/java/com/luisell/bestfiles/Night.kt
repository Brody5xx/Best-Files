package com.luisell.bestfiles

import android.view.WindowManager
import java.util.Calendar

/**
 * Modo noche del control: de noche el control se pone oscuro y la pantalla baja el brillo,
 * para no molestar la vista en el cuarto. Vuelve a la normalidad al salir del control.
 */
object Night {
    // 0 = automático (9 PM a 7 AM), 1 = siempre, 2 = nunca
    var mode: Int get() = Prefs.sp.getInt("night", 0); set(v) { Prefs.sp.edit().putInt("night", v).apply() }
    var dim: Boolean get() = Prefs.sp.getBoolean("nightDim", true); set(v) { Prefs.sp.edit().putBoolean("nightDim", v).apply() }

    fun isNight(): Boolean = when (mode) {
        1 -> true; 2 -> false
        else -> Calendar.getInstance().get(Calendar.HOUR_OF_DAY).let { it >= 21 || it < 7 }
    }

    private var count = 0
    private var saved = false
    val active get() = count > 0

    /** Lo llama cada pantalla del control al crearse (antes de dibujar nada) */
    fun enter(a: MainActivity): Boolean {
        if (!isNight()) return false
        if (count++ == 0) {
            saved = Pal.dark
            Pal.dark = true
            a.paintBars()
            if (dim) a.window.attributes = a.window.attributes.apply { screenBrightness = 0.08f }
        }
        return true
    }

    /** Y esto al salir */
    fun exit(a: MainActivity, entered: Boolean) {
        if (!entered || count == 0) return
        if (--count == 0) {
            Pal.dark = saved
            a.paintBars()
            a.window.attributes = a.window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }

    /** Menú de la luna */
    fun menu(a: MainActivity, anchor: android.view.View, rebuild: () -> Unit) {
        fun pick(m: Int) { mode = m; rebuild() }
        PopMenu.show(anchor, listOf(
            PopMenu.Item(if (mode == 0) "check" else "clock", L.t("Noche automática (9 PM a 7 AM)", "Auto night (9 PM to 7 AM)")) { pick(0) },
            PopMenu.Item(if (mode == 1) "check" else "moon", L.t("Siempre oscuro", "Always dark")) { pick(1) },
            PopMenu.Item(if (mode == 2) "check" else "theme", L.t("Nunca", "Never")) { pick(2) },
            PopMenu.Item(if (dim) "check" else "textsize", L.t("Bajar el brillo de noche", "Lower brightness at night")) { dim = !dim; rebuild() },
        ))
    }
}
