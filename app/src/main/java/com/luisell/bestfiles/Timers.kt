package com.luisell.bestfiles

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * Temporizador para dormir ("apaga todo en 30 minutos") y horarios ("prende todo a las 7 AM").
 * Usa alarmas del teléfono, así funciona aunque la app esté cerrada.
 */
object Timers {
    class Plan(val id: Int, val hour: Int, val minute: Int, val days: Int, val scene: String, val on: Boolean) {
        // days: bit 0 = lunes ... bit 6 = domingo
        fun json(): JSONObject = JSONObject().put("id", id).put("h", hour).put("m", minute).put("d", days).put("s", scene).put("on", on)
        companion object { fun of(j: JSONObject) = Plan(j.optInt("id"), j.optInt("h"), j.optInt("m"), j.optInt("d", 127), j.optString("s"), j.optBoolean("on", true)) }
        fun time(): String = String.format(java.util.Locale.getDefault(), "%d:%02d %s", if (hour % 12 == 0) 12 else hour % 12, minute, if (hour < 12) "AM" else "PM")
        fun daysText(): String {
            val n = if (L.es) listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom") else listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            return when (days) { 127 -> L.t("Todos los días", "Every day"); 31 -> L.t("Lunes a viernes", "Weekdays"); 96 -> L.t("Fines de semana", "Weekends"); 0 -> L.t("Una vez", "Once")
                else -> (0..6).filter { days and (1 shl it) != 0 }.joinToString(", ") { n[it] } }
        }
    }

    const val OFF = "Apagar todo"

    fun plans(): List<Plan> = try { val a = JSONArray(Prefs.sp.getString("plans", "[]")); (0 until a.length()).map { Plan.of(a.getJSONObject(it)) } } catch (_: Exception) { emptyList() }
    private fun savePlans(l: List<Plan>) = Prefs.sp.edit().putString("plans", JSONArray().apply { l.forEach { put(it.json()) } }.toString()).apply()
    fun save(c: Context, p: Plan) { savePlans(plans().filter { it.id != p.id } + p); schedule(c) }
    fun remove(c: Context, p: Plan) { cancel(c, p.id); savePlans(plans().filter { it.id != p.id }) }

    private fun am(c: Context) = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    fun canExact(c: Context) = Build.VERSION.SDK_INT < 31 || am(c).canScheduleExactAlarms()

    /** Pide el permiso de alarmas exactas (Android 12 en adelante) */
    fun askExact(a: MainActivity, then: () -> Unit) {
        if (canExact(a)) { then(); return }
        Dlg(a).title(L.t("Permitir alarmas", "Allow alarms"))
            .message(L.t("Para que la TV se prenda o se apague a la hora exacta, Android pide un permiso. Toca Permitir y activa \"Alarmas y recordatorios\" para Best Files.",
                "To turn the TV on or off at the exact time, Android needs a permission. Tap Allow and turn on \"Alarms & reminders\" for Best Files."))
            .btn(L.t("Ahora no", "Not now"), Pal.sub) { then() }
            .btn(L.t("Permitir", "Allow")) { try { a.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + a.packageName))) } catch (_: Exception) {}; then() }
            .show()
    }

    private fun pi(c: Context, action: String, code: Int, extra: Int = 0) = PendingIntent.getBroadcast(c, code,
        Intent(c, TimerReceiver::class.java).setAction(action).putExtra("id", extra), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun set(c: Context, at: Long, p: PendingIntent) {
        val m = am(c)
        try {
            if (canExact(c)) m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
            else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        } catch (_: Exception) { m.set(AlarmManager.RTC_WAKEUP, at, p) }
    }

    // ---------- horarios ----------
    fun next(p: Plan, from: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = from; set(Calendar.HOUR_OF_DAY, p.hour); set(Calendar.MINUTE, p.minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        for (i in 0..7) {
            if (cal.timeInMillis > from + 1000) {
                val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7     // lunes = 0
                if (p.days == 0 || p.days and (1 shl dow) != 0) return cal.timeInMillis
            }
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return cal.timeInMillis
    }

    fun schedule(c: Context) { for (p in plans()) if (p.on) set(c, next(p), pi(c, "plan", 1000 + p.id, p.id)) else cancel(c, p.id) }
    private fun cancel(c: Context, id: Int) = am(c).cancel(pi(c, "plan", 1000 + id, id))

    // ---------- temporizador para dormir ----------
    val sleepAt: Long get() = Prefs.sp.getLong("sleepAt", 0L).takeIf { it > System.currentTimeMillis() } ?: 0L

    fun startSleep(c: Context, minutes: Int) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        Prefs.sp.edit().putLong("sleepAt", at).apply()
        set(c, at, pi(c, "sleep", 2))
        if (minutes > 1) set(c, at - 60_000L, pi(c, "warn", 3)) else am(c).cancel(pi(c, "warn", 3))
        notifySleep(c, false)
    }

    fun extend(c: Context, minutes: Int) {
        val at = maxOf(sleepAt, System.currentTimeMillis()) + minutes * 60_000L
        Prefs.sp.edit().putLong("sleepAt", at).apply()
        set(c, at, pi(c, "sleep", 2)); set(c, at - 60_000L, pi(c, "warn", 3))
        notifySleep(c, false)
    }

    fun stopSleep(c: Context) {
        Prefs.sp.edit().remove("sleepAt").apply()
        am(c).cancel(pi(c, "sleep", 2)); am(c).cancel(pi(c, "warn", 3))
        nm(c).cancel(NOTI)
    }

    private const val NOTI = 7701
    private const val CH = "timers"
    private fun nm(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    fun channel(c: Context) { if (Build.VERSION.SDK_INT >= 26) nm(c).createNotificationChannel(NotificationChannel(CH, L.t("Temporizador y horarios", "Timer and schedules"), NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) }) }

    /** Aviso con la cuenta regresiva (y botones +15 min y Cancelar) */
    fun notifySleep(c: Context, warning: Boolean) {
        val at = sleepAt; if (at == 0L) return
        channel(c)
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).putExtra("timers", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CH) else @Suppress("DEPRECATION") Notification.Builder(c))
            .setSmallIcon(R.drawable.ic_tv)
            .setContentTitle(if (warning) L.t("Todo se apaga en 1 minuto", "Everything turns off in 1 minute") else L.t("Se apaga todo a las ", "Everything turns off at ") + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at)))
            .setContentText(L.t("TV, barra de sonido y aparato Android", "TV, soundbar and Android device"))
            .setWhen(at).setShowWhen(true).setUsesChronometer(true).setOngoing(true).setOnlyAlertOnce(!warning).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, L.t("+15 min", "+15 min"), pi(c, "extend", 4)).build())
            .addAction(Notification.Action.Builder(null, L.t("Cancelar", "Cancel"), pi(c, "cancel", 5)).build())
        if (Build.VERSION.SDK_INT >= 24) b.setChronometerCountDown(true)
        try { nm(c).notify(NOTI, b.build()) } catch (_: Exception) {}
    }
}

/** Recibe las alarmas */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Prefs.init(c.applicationContext); L.update()
        when (i.action) {
            Intent.ACTION_BOOT_COMPLETED, "android.intent.action.MY_PACKAGE_REPLACED" -> {
                Timers.schedule(c)
                val at = Timers.sleepAt
                if (at > 0) Timers.startSleep(c, ((at - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1))
            }
            "warn" -> Timers.notifySleep(c, true)
            "extend" -> Timers.extend(c, 15)
            "cancel" -> Timers.stopSleep(c)
            "sleep" -> { Timers.stopSleep(c); SceneService.start(c, Timers.OFF) }
            "plan" -> {
                val p = Timers.plans().firstOrNull { it.id == i.getIntExtra("id", -1) } ?: return
                if (!p.on) return
                if (p.days == 0) Timers.save(c, Plan0.off(p)) else Timers.schedule(c)
                SceneService.start(c, p.scene)
            }
        }
    }
}
private object Plan0 { fun off(p: Timers.Plan) = Timers.Plan(p.id, p.hour, p.minute, p.days, p.scene, false) }

/** Hace la escena en segundo plano, con un aviso mientras trabaja */
class SceneService : Service() {
    companion object {
        fun start(c: Context, scene: String) {
            val i = Intent(c, SceneService::class.java).putExtra("scene", scene)
            try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) } catch (_: Exception) {
                // si Android no deja, se intenta sin aviso
                Thread { runScene(c.applicationContext, scene) { } }.start()
            }
        }
        fun runScene(c: Context, name: String, say: (String) -> Unit) {
            val s = if (name == Timers.OFF) Scenes.offAll else Scenes.all().firstOrNull { it.name == name }
            if (s == null) { problem(c, name, listOf(L.t("La escena \"$name\" ya no existe. Revisa el horario.", "The scene \"$name\" no longer exists. Check the schedule."))); return }
            val bad = Scenes.runSync(c, s, say)
            if (bad.isNotEmpty()) problem(c, s.name, bad)
        }

        /** Aviso cuando algo de un horario o temporizador no funcionó */
        fun problem(c: Context, scene: String, bad: List<String>) {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("fallos", L.t("Avisos de fallos", "Failure alerts"), NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(c, 3, Intent(c, MainActivity::class.java).putExtra("tvremote", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())
            val text = bad.joinToString("\n") { "• $it" } + "\n" + L.t("Revisa que esté enchufado y en el mismo Wi-Fi que el teléfono.", "Check it's plugged in and on the same Wi-Fi as the phone.")
            val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, "fallos") else @Suppress("DEPRECATION") Notification.Builder(c))
                .setSmallIcon(R.drawable.ic_tv).setContentTitle(L.t("Algo no funcionó: ", "Something didn't work: ") + (if (scene == Timers.OFF) Scenes.offAll.name else scene) + " ($time)")
                .setContentText(bad.first()).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build()
            try { nm.notify(7703 + (scene.hashCode() and 0xFF), n) } catch (_: Exception) {}
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Prefs.init(applicationContext); L.update(); Timers.channel(this)
        val name = intent?.getStringExtra("scene") ?: Timers.OFF
        fun noti(t: String) = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "timers") else @Suppress("DEPRECATION") Notification.Builder(this))
            .setSmallIcon(R.drawable.ic_tv).setContentTitle(if (name == Timers.OFF) L.t("Apagando todo", "Turning everything off") else name).setContentText(t).setOnlyAlertOnce(true).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(7702, noti(L.t("Empezando...", "Starting...")), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(7702, noti(L.t("Empezando...", "Starting...")))
        } catch (_: Exception) {}
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val wl = (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "bestfiles:scene").apply { acquire(2 * 60_000L) }
        Thread {
            try { runScene(applicationContext, name) { m -> try { nm.notify(7702, noti(m)) } catch (_: Exception) {} } }
            finally {
                try { if (wl.isHeld) wl.release() } catch (_: Exception) {}
                Ops.main.post { if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true); stopSelf(startId) }
            }
        }.start()
        return START_NOT_STICKY
    }
}

// =================== PANTALLA: TEMPORIZADOR Y HORARIOS ===================
class TimersScreen(a: MainActivity) : Screen(a) {
    override val view = FrameLayout(a)
    private val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 40.dp) }
    private val sleepBox = a.vbox().apply { background = round(Pal.card, 22f); setPadding(18.dp, 16.dp, 18.dp, 16.dp) }
    private val plansBox = a.vbox()
    private val tick = object : Runnable { override fun run() { paintSleep(); view.postDelayed(this, 1000) } }

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Temporizador y horarios", "Timer and schedules"), 20f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        col.addView(a.label(L.t("Para dormir", "Sleep timer"), 14.5f, Pal.text, true), lp(MATCH, WRAP).m(t = 6.dp, b = 10.dp))
        col.addView(sleepBox, lp(MATCH, WRAP))
        val hp = a.hbox().apply { gravity = Gravity.CENTER_VERTICAL }
        hp.addView(a.label(L.t("Horarios", "Schedules"), 14.5f, Pal.text, true), lp(0, WRAP, 1f))
        hp.addView(a.label(L.t("+ Agregar", "+ Add"), 14f, Pal.accent, true).apply { setPadding(12.dp, 8.dp, 12.dp, 8.dp); background = ripple(round(Pal.accentSoft, 14f), 14f); setOnClickListener { Timers.askExact(a) { editPlan(null) } }; press(0.94f) })
        col.addView(hp, lp(MATCH, WRAP).m(t = 26.dp, b = 10.dp))
        col.addView(plansBox, lp(MATCH, WRAP))
        col.addView(a.label(L.t("Los horarios usan tus escenas. Crea una en el control (+ Escena), por ejemplo \"Noticias\": prender la TV, la barra y abrir la app de noticias. Funciona aunque la app esté cerrada, si el teléfono está en el mismo Wi-Fi.",
            "Schedules use your scenes. Create one in the remote (+ Scene), e.g. \"News\": turn on the TV, the soundbar and open the news app. Works even with the app closed, if the phone is on the same Wi-Fi."), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 14.dp))
        paintSleep(); paintPlans()
        for (i in 0 until col.childCount) col.getChildAt(i).popIn(50L * i, 18f)
        view.post(tick)
    }

    private var lastState = -1
    private fun paintSleep() {
        val at = Timers.sleepAt
        val state = if (at > 0) 1 else 0
        if (state == 1 && lastState == 1) { (sleepBox.tag as? TextView)?.text = left(at); return }
        lastState = state
        sleepBox.removeAllViews()
        if (at > 0) {
            val big = a.label(left(at), 42f, Pal.text, true).apply { gravity = Gravity.CENTER }
            sleepBox.tag = big
            sleepBox.addView(a.label(L.t("Todo se apaga en", "Everything turns off in"), 13f, Pal.sub, true).apply { gravity = Gravity.CENTER }, lp(MATCH, WRAP))
            sleepBox.addView(big, lp(MATCH, WRAP).m(t = 2.dp))
            val r = a.hbox().apply { gravity = Gravity.CENTER }
            r.addView(pill(L.t("+15 min", "+15 min"), Pal.accentSoft, Pal.accent) { Timers.extend(a, 15); lastState = -1; paintSleep() }, lp(WRAP, WRAP).m(r = 10.dp))
            r.addView(pill(L.t("Cancelar", "Cancel"), Pal.bg, Pal.danger) { Timers.stopSleep(a); lastState = -1; paintSleep() }, lp(WRAP, WRAP))
            sleepBox.addView(r, lp(MATCH, WRAP).m(t = 12.dp))
            big.popIn(0, 10f)
        } else {
            sleepBox.tag = null
            sleepBox.addView(a.label(L.t("Apagar la TV, la barra y el aparato Android en:", "Turn off the TV, soundbar and Android device in:"), 13.5f, Pal.sub), lp(MATCH, WRAP))
            val f = FlowBox(a)
            for (m in listOf(15, 30, 45, 60, 90, 120)) f.addView(pill(if (m < 60) "$m min" else if (m % 60 == 0) "${m / 60} h" else "${m / 60} h ${m % 60}", Pal.bg, Pal.text) { start(m) })
            f.addView(pill(L.t("Otro", "Other"), Pal.bg, Pal.accent) {
                a.askName(L.t("¿En cuántos minutos?", "In how many minutes?"), "40", L.t("Empezar", "Start"), false) { t -> t.trim().toIntOrNull()?.takeIf { it in 1..600 }?.let { start(it) } }
            })
            sleepBox.addView(f, lp(MATCH, WRAP).m(t = 12.dp))
        }
    }

    private fun start(m: Int) = Timers.askExact(a) {
        Timers.startSleep(a, m); lastState = -1; paintSleep()
        Snack.show(view, L.t("Listo. Te aviso 1 minuto antes.", "Done. I'll warn you 1 minute before."))
    }

    private fun left(at: Long): String { val s = ((at - System.currentTimeMillis()) / 1000).coerceAtLeast(0); val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60; return if (h > 0) String.format("%d:%02d:%02d", h, m, sec) else String.format("%d:%02d", m, sec) }

    private fun pill(t: String, bg: Int, fg: Int, on: () -> Unit) = a.label(t, 14f, fg, true).apply {
        gravity = Gravity.CENTER; setPadding(16.dp, 10.dp, 16.dp, 10.dp); background = ripple(round(bg, 16f), 16f)
        setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); on() }; press(0.94f)
    }

    private fun paintPlans() {
        plansBox.removeAllViews()
        val l = Timers.plans().sortedBy { it.hour * 60 + it.minute }
        if (l.isEmpty()) { plansBox.addView(a.label(L.t("Todavía no tienes horarios. Ej: a las 7:00 AM prender todo y poner las noticias.", "No schedules yet. E.g.: at 7:00 AM turn everything on and play the news."), 13.5f, Pal.sub).apply { background = round(Pal.card, 18f); setPadding(16.dp, 16.dp, 16.dp, 16.dp) }, lp(MATCH, WRAP)); return }
        for (p in l) {
            val r = a.hbox().apply { background = ripple(round(Pal.card, 18f), 18f); setPadding(16.dp, 12.dp, 10.dp, 12.dp); gravity = Gravity.CENTER_VERTICAL }
            val c = a.vbox()
            c.addView(a.label(p.time(), 22f, if (p.on) Pal.text else Pal.sub, true), lp(WRAP, WRAP))
            c.addView(a.label(p.daysText() + "  ·  " + (if (p.scene == Timers.OFF) Scenes.offAll.name else p.scene), 12.5f, Pal.sub, lines = 1), lp(MATCH, WRAP))
            r.addView(c, lp(0, WRAP, 1f))
            r.addView(android.widget.Switch(a).apply { isChecked = p.on; setOnCheckedChangeListener { _, on -> Timers.save(a, Timers.Plan(p.id, p.hour, p.minute, p.days, p.scene, on)); paintPlans() } })
            r.setOnClickListener { editPlan(p) }
            r.setOnLongClickListener { PopMenu.show(it, listOf(PopMenu.Item("trash", L.t("Borrar", "Delete")) { Timers.remove(a, p); paintPlans() })); true }
            plansBox.addView(r, lp(MATCH, WRAP).m(b = 8.dp))
        }
    }

    private fun editPlan(old: Timers.Plan?) {
        var h = old?.hour ?: 7; var m = old?.minute ?: 0
        var days = old?.days ?: 127
        val scenes = listOf(Timers.OFF) + Scenes.all().map { it.name }
        var scene = old?.scene ?: Scenes.all().firstOrNull()?.name ?: Timers.OFF
        val box = a.vbox()
        val timeT = a.label("", 34f, Pal.accent, true).apply { gravity = Gravity.CENTER; setPadding(0, 8.dp, 0, 8.dp); background = ripple(round(Pal.bg, 16f), 16f) }
        fun paintTime() { timeT.text = Timers.Plan(0, h, m, 0, "", true).time() }
        paintTime()
        timeT.setOnClickListener { android.app.TimePickerDialog(a, { _, hh, mm -> h = hh; m = mm; paintTime() }, h, m, android.text.format.DateFormat.is24HourFormat(a)).show() }
        box.addView(timeT, lp(MATCH, WRAP))
        box.addView(a.label(L.t("Días", "Days"), 13.5f, Pal.sub, true), lp(MATCH, WRAP).m(t = 14.dp, b = 6.dp))
        val dn = if (L.es) listOf("L", "M", "M", "J", "V", "S", "D") else listOf("M", "T", "W", "T", "F", "S", "S")
        val dr = a.hbox()
        val dv = ArrayList<TextView>()
        fun paintDays() { dv.forEachIndexed { i, t -> val on = days and (1 shl i) != 0; t.setTextColor(if (on) Color.WHITE else Pal.text); t.background = round(if (on) Pal.accent else Pal.bg, 18f) } }
        for (i in 0..6) { val t = a.label(dn[i], 14f, Pal.text, true).apply { gravity = Gravity.CENTER; setOnClickListener { days = days xor (1 shl i); paintDays() } }; dv.add(t); dr.addView(t, lp(0, 36.dp, 1f).m(r = if (i < 6) 5.dp else 0)) }
        paintDays()
        box.addView(dr, lp(MATCH, WRAP))
        box.addView(a.label(L.t("Qué hacer", "What to do"), 13.5f, Pal.sub, true), lp(MATCH, WRAP).m(t = 14.dp, b = 6.dp))
        val f = FlowBox(a); var sel: TextView? = null
        for (s in scenes) {
            val ch = a.label(if (s == Timers.OFF) Scenes.offAll.name else s, 13f, Pal.text, true, 1).apply { setPadding(13.dp, 8.dp, 13.dp, 8.dp); background = round(Pal.bg, 14f) }
            fun mark() { sel?.apply { setTextColor(Pal.text); background = round(Pal.bg, 14f) }; ch.setTextColor(Color.WHITE); ch.background = round(Pal.accent, 14f); sel = ch; scene = s }
            ch.setOnClickListener { mark() }; f.addView(ch); if (s == scene) mark()
        }
        box.addView(f, lp(MATCH, WRAP))
        if (Scenes.all().isEmpty()) box.addView(a.label(L.t("Para prender cosas, primero crea una escena en el control (+ Escena).", "To turn things on, first create a scene in the remote (+ Scene)."), 12.5f, Pal.sub), lp(MATCH, WRAP).m(t = 8.dp))
        val d = Dlg(a).title(if (old == null) L.t("Nuevo horario", "New schedule") else L.t("Editar horario", "Edit schedule")).scrollable(box)
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Guardar", "Save")) {
            val id = old?.id ?: ((Timers.plans().maxOfOrNull { it.id } ?: 0) + 1)
            val p = Timers.Plan(id, h, m, days, scene, true)
            Timers.save(a, p); paintPlans()
            val mins = ((Timers.next(p) - System.currentTimeMillis()) / 60_000L)
            Snack.show(view, L.t("Va a pasar en ", "It will run in ") + (if (mins >= 60 * 24) "${mins / (60 * 24)} " + L.t("días", "days") else if (mins >= 60) "${mins / 60} h ${mins % 60} min" else "$mins min"))
        }
        d.show()
    }

    override fun back(): Boolean { view.removeCallbacks(tick); return false }
}
