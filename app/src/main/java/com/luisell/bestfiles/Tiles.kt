package com.luisell.bestfiles

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Botones en el panel de notificaciones (bajar la barra de arriba y tocar el lápiz para agregarlos) */
abstract class BaseTile : TileService() {
    abstract val label: String
    override fun onStartListening() {
        super.onStartListening()
        Prefs.init(applicationContext); L.update()
        qsTile?.let { it.label = label; it.state = Tile.STATE_INACTIVE; it.updateTile() }
    }

    /** Abre Best Files en una pantalla y cierra el panel */
    protected fun openApp(extra: String) {
        val i = Intent(this, MainActivity::class.java).putExtra(extra, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, extra.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
    }
}

/** Control de la TV */
class RemoteTile : BaseTile() {
    override val label get() = L.t("Control TV", "TV remote")
    override fun onClick() { openApp("tvremote") }
}

/** Buscar mi control */
class FindRemoteTile : BaseTile() {
    override val label get() = L.t("Buscar control", "Find remote")
    override fun onClick() { openApp("findremote") }
}

/** Prender o apagar la TV sin abrir la app */
class PowerTile : BaseTile() {
    override val label get() = L.t("Prender/Apagar TV", "TV on/off")
    override fun onClick() {
        val t = qsTile
        t?.let { it.state = Tile.STATE_ACTIVE; it.subtitleCompat(L.t("Enviando...", "Sending...")); it.updateTile() }
        val c = applicationContext
        Thread {
            var ok = false
            try {
                if (Adb.lastDevice != null || Adb.saved().isNotEmpty()) {
                    Scenes.ensureAdb(c, 2)
                    if (Adb.connected) { Adb.sh("input keyevent 26"); ok = true }
                }
                if (!ok && Samsung.linked) { Samsung.power { }; ok = true }
            } catch (_: Exception) {}
            Ops.main.post {
                qsTile?.let { it.state = Tile.STATE_INACTIVE; it.subtitleCompat(if (ok) L.t("Listo", "Done") else L.t("No encontré la TV", "TV not found")); it.updateTile() }
                Ops.main.postDelayed({ qsTile?.let { it.subtitleCompat(null); it.updateTile() } }, 3000)
            }
        }.start()
    }
}

private fun Tile.subtitleCompat(s: String?) { if (Build.VERSION.SDK_INT >= 29) subtitle = s }
