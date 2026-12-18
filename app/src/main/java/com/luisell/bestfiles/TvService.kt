package com.luisell.bestfiles

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder

/** Mantiene la TV conectada en segundo plano hasta tocar Detener o salir del Wi-Fi */
class TvService : Service() {
    companion object {
        @Volatile var running = false
        fun start(c: Context) {
            val i = Intent(c, TvService::class.java).setAction("start")
            try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (_: Exception) {}
        }
        fun stop(c: Context) { try { c.startService(Intent(c, TvService::class.java).setAction("stop")) } catch (_: Exception) {} }
    }

    private var wifiLock: WifiManager.WifiLock? = null
    private var netCb: ConnectivityManager.NetworkCallback? = null
    @Volatile private var alive = false
    private var pinger: Thread? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            "stop" -> { finish(L.t("Desconectado", "Disconnected"), false); return START_NOT_STICKY }
            "key" -> { press(i.getIntExtra("k", 0)); return START_STICKY }
            else -> begin()
        }
        return START_STICKY
    }

    /** Un botón de la notificación: el volumen va a donde lo tengas puesto en la app (barra de sonido, TV Samsung o la caja) */
    private fun press(k: Int) {
        if (k == 0) return
        Thread {
            Prefs.init(applicationContext); L.update()
            // si Android cerró la app, se vuelve a conectar a la TV antes de mandar el botón
            if (!Adb.connected) {
                val d = Adb.device ?: Adb.saved().firstOrNull()
                try { if (d != null) { if (d.tls) Adb.connectTls(this, d.host, d.port.takeIf { it > 0 }) else Adb.connect(this, d.host, d.port) } } catch (_: Exception) {}
            }
            try {
                when (k) {
                    24 -> Vol.up()
                    25 -> Vol.down()
                    164 -> Vol.mute()
                    else -> if (Adb.connected) Adb.key(k)
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun channel(): NotificationManager {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("tv", "TV", NotificationManager.IMPORTANCE_LOW))
        return nm
    }

    private fun notif(): Notification {
        channel()
        val name = Adb.device?.name ?: "TV"
        val open = PendingIntent.getActivity(this, 20, Intent(this, MainActivity::class.java).putExtra("tv", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val remote = PendingIntent.getActivity(this, 21, Intent(this, MainActivity::class.java).putExtra("tvremote", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 22, Intent(this, TvService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun key(k: Int) = PendingIntent.getService(this, 100 + k, Intent(this, TvService::class.java).setAction("key").putExtra("k", k), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun act(icon: Int, t: String, pi: PendingIntent) = Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), t, pi).build()
        return (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "tv") else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(R.drawable.ic_tv)
            .setContentTitle(L.t("Conectado a ", "Connected to ") + name)
            .setContentText(L.t("Volumen: ", "Volume: ") + Vol.name() + "  ·  " + L.t("toca para abrir el control", "tap to open the remote"))
            .setContentIntent(remote).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(act(R.drawable.ic_n_voldown, L.t("Bajar volumen", "Volume down"), key(25)))
            .addAction(act(R.drawable.ic_n_playpause, L.t("Pausa", "Pause"), key(85)))
            .addAction(act(R.drawable.ic_n_volup, L.t("Subir volumen", "Volume up"), key(24)))
            .addAction(act(R.drawable.ic_n_ok, "OK", key(23)))
            .addAction(act(R.drawable.ic_n_stop, L.t("Detener", "Stop"), stop))
            .setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2))
            .also { if (open.hashCode() == 0) it.setContentIntent(open) }
            .build()
    }

    private fun begin() {
        val n = notif()
        if (Build.VERSION.SDK_INT >= 29) startForeground(11, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) else startForeground(11, n)
        if (running) return
        running = true; alive = true
        // que el Wi-Fi no se duerma con la pantalla apagada
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wm.createWifiLock(if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_HIGH_PERF else WifiManager.WIFI_MODE_FULL, "bestfiles-tv").apply { setReferenceCounted(false); acquire() }
        // si el teléfono sale del Wi-Fi, se desconecta
        val cm = getSystemService(ConnectivityManager::class.java)
        netCb = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                val still = cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true && it != network }
                if (!still) finish(L.t("Se desconectó: el teléfono salió del Wi-Fi", "Disconnected: the phone left the Wi-Fi"), true)
            }
        }
        try { cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), netCb!!) } catch (_: Exception) {}
        // revisar la conexión cada 25 segundos y reconectar si se cayó
        pinger = Thread {
            var fails = 0
            // si Android cerró la app y la volvió a abrir, reconectar a la última TV
            if (Adb.dadb == null) {
                Prefs.init(this); L.update()
                val d = Adb.saved().firstOrNull()
                val ok = d != null && try { if (d.tls) Adb.connectTls(this, d.host, d.port.takeIf { it > 0 }) else Adb.connect(this, d.host, d.port); true } catch (_: Exception) { false }
                if (!ok) { finish(L.t("Se perdió la conexión con la TV", "Lost connection to the TV"), false); return@Thread }
                getSystemService(NotificationManager::class.java).notify(11, notif())
            }
            while (alive) {
                try { Thread.sleep(25_000) } catch (_: InterruptedException) { break }
                if (!alive) break
                val ok = try { Adb.dadb != null && Adb.require().shell("echo ok").allOutput.contains("ok") } catch (_: Exception) { false }
                if (ok) { fails = 0; continue }
                val d = Adb.device ?: break
                val re = try {
                    if (d.tls) Adb.connectTls(this, d.host, d.port.takeIf { it > 0 }) else Adb.connect(this, d.host, d.port); true
                } catch (_: Exception) { false }
                if (re) { fails = 0; continue }
                if (++fails >= 3) { finish(L.t("Se perdió la conexión con la TV", "Lost connection to the TV"), true); break }
            }
        }.apply { isDaemon = true; start() }
    }

    private fun finish(msg: String, notify: Boolean) {
        if (!alive && !running) { stopSelf(); return }
        alive = false; running = false
        pinger?.interrupt()
        try { netCb?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } } catch (_: Exception) {}
        try { wifiLock?.release() } catch (_: Exception) {}
        Thread { Adb.disconnect() }.start()
        Adb.device?.let { Adb.lastDevice = it }
        Adb.device = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        if (notify) {
            val nm = channel()
            nm.notify(12, (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "tv") else @Suppress("DEPRECATION") Notification.Builder(this))
                .setSmallIcon(R.drawable.ic_tv).setContentTitle("Best Files").setContentText(msg).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(this, 23, Intent(this, MainActivity::class.java).putExtra("tv", true), PendingIntent.FLAG_IMMUTABLE)).build())
        }
        Adb.notifyUi()
        stopSelf()
    }

    override fun onDestroy() { alive = false; running = false; super.onDestroy() }
}
