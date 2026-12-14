package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File

fun qrBitmap(text: String, size: Int = 600): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { if (m.get(it % size, it / size)) Color.BLACK else Color.WHITE }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

/** Pasar archivos a otro teléfono (o recibirlos) por Wi-Fi con un código QR. El otro teléfono no necesita la app. */
class ShareScreen(a: MainActivity, private val files: List<File>?) : Screen(a) {
    override val view = FrameLayout(a)
    private var server: WebServer? = null
    private val sending = files != null
    private val recvDir = File(Storage.root, "Download/Best Files Recibidos")
    private val got = a.vbox()

    init {
        view.setBackgroundColor(Pal.bg)
        a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(if (sending) L.t("Enviar a otro teléfono", "Send to another phone") else L.t("Recibir de otro teléfono", "Receive from another phone"), 20f, Pal.text, true, 1), lp(0, WRAP, 1f).m(l = 4.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { setPadding(18.dp, 4.dp, 18.dp, 40.dp); gravity = Gravity.CENTER_HORIZONTAL }
        outer.addView(ScrollView(a).apply { addView(col) }, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        val ip = WebServer.ip()
        if (ip == null) {
            col.addView(a.label(L.t("Conecta los dos teléfonos al mismo Wi-Fi.\n\nSi no hay Wi-Fi: activa el \"Punto de acceso\" (hotspot) en un teléfono y conecta el otro a esa red. No gasta datos de internet.",
                "Connect both phones to the same Wi-Fi.\n\nNo Wi-Fi? Turn on the \"Hotspot\" on one phone and connect the other to it. It doesn't use internet data."), 15.5f, Pal.text).apply {
                background = round(Pal.card, 20f); setPadding(20.dp, 20.dp, 20.dp, 20.dp); setLineSpacing(0f, 1.25f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp)
            }, lp(MATCH, WRAP).m(t = 20.dp))
        } else {
            val s = WebServer(a)
            if (sending) s.shareFiles = files else { recvDir.mkdirs(); s.receiveDir = recvDir; s.onReceived = { f -> Ops.main.post { addGot(f) } } }
            if (s.start()) {
                server = s
                val url = "http://$ip:${s.port}/?k=${s.token}"
                val card = a.vbox().apply { background = round(Color.WHITE, 26f); setPadding(22.dp, 22.dp, 22.dp, 18.dp); gravity = Gravity.CENTER_HORIZONTAL; elevation = 6f.dp }
                val qr = ImageView(a).apply { setImageBitmap(qrBitmap(url)) }
                card.addView(qr, lp(230.dp, 230.dp))
                card.addView(a.label(url, 12.5f, 0xFF6B7280.toInt()).apply { gravity = Gravity.CENTER; setTextIsSelectable(true) }, lp(MATCH, WRAP).m(t = 10.dp))
                col.addView(card, lp(MATCH, WRAP).m(t = 10.dp))
                qr.scaleX = 0.6f; qr.scaleY = 0.6f; qr.alpha = 0f
                qr.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(500).setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
                val steps = listOf(
                    L.t("Los dos teléfonos en el mismo Wi-Fi (o uno conectado al hotspot del otro).", "Both phones on the same Wi-Fi (or one on the other's hotspot)."),
                    L.t("En el otro teléfono abre la cámara y apunta a este código. Toca el enlace que aparece.", "On the other phone open the camera and point it at this code. Tap the link that appears."),
                    if (sending) L.t("Se abre una página: toca Descargar. El otro teléfono no necesita Best Files.", "A page opens: tap Download. The other phone doesn't need Best Files.")
                    else L.t("Se abre una página: elige los archivos y toca Enviar. Llegan a Descargas > Best Files Recibidos.", "A page opens: pick the files and tap Send. They arrive in Downloads > Best Files Recibidos."),
                    L.t("Deja esta pantalla abierta hasta que termine.", "Keep this screen open until it finishes."),
                )
                steps.forEachIndexed { i, st ->
                    val r = a.hbox().apply { gravity = Gravity.TOP }
                    r.addView(a.label("${i + 1}", 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = round(Pal.accent, 12f) }, lp(24.dp, 24.dp).m(r = 12.dp))
                    r.addView(a.label(st, 14.5f, Pal.text).apply { setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }, lp(0, WRAP, 1f))
                    col.addView(r, lp(MATCH, WRAP).m(t = if (i == 0) 22.dp else 10.dp))
                }
                col.addView(a.label(if (sending) L.t("Enviando", "Sending") + ": " + fmtItems(files!!.size).lowercase() + "  ·  " + fmtSize(files.sumOf { Ops.sizeOf(it) }) else L.t("Recibidos", "Received"), 16f, Pal.text, true), lp(MATCH, WRAP).m(t = 24.dp, b = 8.dp))
                got.background = round(Pal.card, 20f); got.setPadding(4.dp, 4.dp, 4.dp, 4.dp)
                col.addView(got, lp(MATCH, WRAP))
                if (sending) files!!.forEach { addGot(it, false) }
                else got.addView(a.label(L.t("Esperando archivos...", "Waiting for files..."), 14f, Pal.sub).apply { setPadding(14.dp, 14.dp, 14.dp, 14.dp); tag = "wait" })
            }
        }
    }

    private fun addGot(f: File, anim: Boolean = true) {
        got.findViewWithTag<View>("wait")?.let { got.removeView(it) }
        val k = kindOf(f.name, f.isDirectory)
        val r = a.hbox().apply { setPadding(12.dp, 10.dp, 12.dp, 10.dp); background = ripple(null, 14f) }
        val ic = FrameLayout(a).apply { background = round(k.color and 0x00FFFFFF or 0x24000000, 11f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic(if (k == Kind.FOLDER) "folderfill" else k.icon, k.color)) }, FrameLayout.LayoutParams(18.dp, 18.dp, Gravity.CENTER))
        r.addView(ic, lp(34.dp, 34.dp).m(r = 12.dp))
        r.addView(a.label(f.name, 14.5f, Pal.text, lines = 1), lp(0, WRAP, 1f))
        if (!sending) {
            r.addView(ImageView(a).apply { setImageDrawable(Ic("check", Pal.ok, 2.4f)) }, lp(20.dp, 20.dp))
            r.setOnClickListener { if (f.exists()) when (k) { Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.PDF, Kind.TEXT -> ViewerActivity.open(a, f); else -> Open.with(a, f) } }
            Ops.scan(a, listOf(f))
        }
        got.addView(r, if (sending) got.childCount else 0)
        if (anim) r.popIn(0, 10f)
    }

    override fun back(): Boolean {
        server?.stop(); server = null
        a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        return false
    }
}
