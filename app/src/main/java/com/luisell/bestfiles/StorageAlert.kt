package com.luisell.bestfiles

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.StatFs

/** Aviso cuando la memoria del teléfono se está llenando (se revisa unas veces al día, sin gastar batería) */
object StorageAlert {
    var on: Boolean
        get() = Prefs.sp.getBoolean("storage_alert", true)
        set(v) { Prefs.sp.edit().putBoolean("storage_alert", v).apply() }

    /** Libre y total, en bytes */
    fun space(): Pair<Long, Long> = try { val s = StatFs(Storage.root.absolutePath); s.availableBytes to s.totalBytes } catch (_: Exception) { 0L to 0L }

    /** Poco espacio = menos del 10 % libre, o menos de 3 GB */
    fun low(free: Long, total: Long) = total > 0 && (free < total / 10 || free < 3L * 1024 * 1024 * 1024)

    fun schedule(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(c, 7820, Intent(c, TempReceiver::class.java).setAction("storage"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (!on && Trash.DAYS == 0) { am.cancel(pi); return }
        try { am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + AlarmManager.INTERVAL_HOUR, AlarmManager.INTERVAL_HALF_DAY, pi) } catch (_: Exception) {}
    }

    fun check(c: Context, force: Boolean = false): Boolean {
        if (!on && !force) return false
        val (free, total) = space()
        if (!low(free, total)) { Prefs.sp.edit().remove("storage_alert_last").apply(); return false }
        val last = Prefs.sp.getLong("storage_alert_last", 0L)
        if (!force && System.currentTimeMillis() - last < 24 * 3_600_000L) return false
        Prefs.sp.edit().putLong("storage_alert_last", System.currentTimeMillis()).apply()
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("espacio", L.t("Memoria llena", "Storage full"), NotificationManager.IMPORTANCE_DEFAULT))
        fun pi(extra: String, req: Int) = PendingIntent.getActivity(c, 7830 + req, Intent(c, MainActivity::class.java).putExtra(extra, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val pct = (free * 100 / total.coerceAtLeast(1)).toInt()
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, "espacio") else @Suppress("DEPRECATION") Notification.Builder(c))
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(L.t("Tu memoria se está llenando", "Your storage is filling up"))
            .setContentText(L.t("Quedan ${fmtSize(free)} libres ($pct %). Toca para limpiar.", "${fmtSize(free)} free ($pct%). Tap to clean up."))
            .setContentIntent(pi("cleaner", 0)).setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, L.t("Limpiar", "Clean up"), pi("cleaner", 1)).build())
            .addAction(Notification.Action.Builder(null, L.t("Ver qué ocupa más", "See what takes space"), pi("analyzer", 2)).build())
            .build()
        try { nm.notify(7820, n) } catch (_: Exception) {}
        return true
    }
}
