package com.luisell.bestfiles

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** Íconos dibujados a mano (sin emojis), se ven nítidos en cualquier tamaño */
class Ic(val name: String, var color: Int, private val sw: Float = 1.8f) : Drawable() {
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fl = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private lateinit var c: Canvas

    override fun getIntrinsicWidth() = 24.dp
    override fun getIntrinsicHeight() = 24.dp
    override fun setAlpha(alpha: Int) { st.alpha = alpha; fl.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { st.colorFilter = cf; fl.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private fun ln(x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(x1, y1, x2, y2, st)
    private fun circ(x: Float, y: Float, r: Float, fill: Boolean = false) = c.drawCircle(x, y, r, if (fill) fl else st)
    private fun rr(l: Float, t: Float, r: Float, b: Float, rad: Float, fill: Boolean = false) =
        c.drawRoundRect(RectF(l, t, r, b), rad, rad, if (fill) fl else st)
    private fun path(fill: Boolean = false, f: Path.() -> Unit) = c.drawPath(Path().apply(f), if (fill) fl else st)

    private fun fileShape() = path {
        moveTo(6.5f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 19.5f); quadTo(19f, 21f, 17.5f, 21f)
        lineTo(6.5f, 21f); quadTo(5f, 21f, 5f, 19.5f); lineTo(5f, 4.5f); quadTo(5f, 3f, 6.5f, 3f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
    }
    private fun folderShape(fill: Boolean = false) = path(fill) {
        moveTo(3f, 6.5f); quadTo(3f, 5f, 4.5f, 5f); lineTo(9.5f, 5f); lineTo(11.5f, 7f); lineTo(19.5f, 7f)
        quadTo(21f, 7f, 21f, 8.5f); lineTo(21f, 17.5f); quadTo(21f, 19f, 19.5f, 19f); lineTo(4.5f, 19f)
        quadTo(3f, 19f, 3f, 17.5f); close()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0) return
        c = canvas
        st.color = color; fl.color = color; st.strokeWidth = sw
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.scale(b.width() / 24f, b.height() / 24f)
        when (name) {
            "folder" -> folderShape()
            "folderfill" -> { fl.alpha = 255; folderShape(true) }
            "file" -> fileShape()
            "image" -> { rr(3f, 4f, 21f, 20f, 2.5f); circ(8.5f, 9.5f, 1.6f); path { moveTo(3.5f, 17f); lineTo(9f, 12f); lineTo(13f, 16f); lineTo(16f, 13f); lineTo(20.5f, 17.5f) } }
            "video" -> { rr(3f, 6f, 16f, 18f, 2.5f); path { moveTo(16f, 10f); lineTo(21f, 7.5f); lineTo(21f, 16.5f); lineTo(16f, 14f) } }
            "audio" -> { path { moveTo(9f, 18f); lineTo(9f, 5.5f); lineTo(19f, 3.5f); lineTo(19f, 16f) }; circ(6.5f, 18f, 2.5f); circ(16.5f, 16f, 2.5f) }
            "doc" -> { fileShape(); ln(8.5f, 12f, 15.5f, 12f); ln(8.5f, 15f, 15.5f, 15f); ln(8.5f, 18f, 12.5f, 18f) }
            "pdf" -> { fileShape(); rr(8f, 11.5f, 16f, 18f, 1.2f); ln(10f, 14.7f, 14f, 14.7f) }
            "text" -> { fileShape(); ln(8.5f, 12f, 13f, 12f); ln(8.5f, 15f, 15.5f, 15f); ln(8.5f, 18f, 14f, 18f) }
            "apk" -> path {
                moveTo(12f, 3f); lineTo(20f, 7.5f); lineTo(20f, 16.5f); lineTo(12f, 21f); lineTo(4f, 16.5f); lineTo(4f, 7.5f); close()
                moveTo(4f, 7.5f); lineTo(12f, 12f); lineTo(20f, 7.5f); moveTo(12f, 12f); lineTo(12f, 21f)
            }
            "zip" -> { fileShape(); for (y in listOf(4.5f, 7.5f, 10.5f)) { ln(10.5f, y, 12f, y); ln(12f, y + 1.5f, 13.5f, y + 1.5f) }; rr(10.3f, 13.5f, 13.7f, 17.5f, 1f) }
            "file2" -> fileShape()
            "download" -> { ln(12f, 4f, 12f, 15f); path { moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f) }; ln(5f, 19.5f, 19f, 19.5f) }
            "trash" -> {
                ln(4f, 7f, 20f, 7f); path { moveTo(9f, 7f); lineTo(9f, 4.5f); lineTo(15f, 4.5f); lineTo(15f, 7f) }
                path { moveTo(6f, 7f); lineTo(7f, 19.5f); quadTo(7.1f, 21f, 8.5f, 21f); lineTo(15.5f, 21f); quadTo(16.9f, 21f, 17f, 19.5f); lineTo(18f, 7f) }
                ln(10f, 11f, 10f, 17f); ln(14f, 11f, 14f, 17f)
            }
            "search" -> { circ(10.5f, 10.5f, 6f); ln(15f, 15f, 20f, 20f) }
            "back" -> path { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) }
            "chev" -> path { moveTo(9.5f, 6f); lineTo(15.5f, 12f); lineTo(9.5f, 18f) }
            "more" -> { circ(12f, 5.5f, 1.7f, true); circ(12f, 12f, 1.7f, true); circ(12f, 18.5f, 1.7f, true) }
            "copy" -> {
                rr(8f, 8f, 20f, 20f, 2.2f)
                path { moveTo(16f, 8f); lineTo(16f, 5.5f); quadTo(16f, 4f, 14.5f, 4f); lineTo(5.5f, 4f); quadTo(4f, 4f, 4f, 5.5f); lineTo(4f, 14.5f); quadTo(4f, 16f, 5.5f, 16f); lineTo(8f, 16f) }
            }
            "move" -> { folderShape(); ln(8.5f, 13f, 15f, 13f); path { moveTo(12.5f, 10.5f); lineTo(15f, 13f); lineTo(12.5f, 15.5f) } }
            "paste" -> { rr(5f, 5f, 19f, 21f, 2.2f); rr(9f, 3f, 15f, 7f, 1.2f); ln(9f, 12f, 15f, 12f); ln(9f, 16f, 13f, 16f) }
            "edit" -> { path { moveTo(4f, 20f); lineTo(4.6f, 16.2f); lineTo(15.5f, 5.3f); quadTo(16.5f, 4.3f, 17.5f, 5.3f); lineTo(18.7f, 6.5f); quadTo(19.7f, 7.5f, 18.7f, 8.5f); lineTo(7.8f, 19.4f); close() }; ln(13.8f, 7f, 17f, 10.2f) }
            "share" -> { circ(17.5f, 5.5f, 2.5f); circ(6.5f, 12f, 2.5f); circ(17.5f, 18.5f, 2.5f); ln(8.7f, 10.7f, 15.3f, 6.8f); ln(8.7f, 13.3f, 15.3f, 17.2f) }
            "info" -> { circ(12f, 12f, 9f); ln(12f, 11f, 12f, 16.5f); circ(12f, 7.8f, 1.1f, true) }
            "plus" -> { ln(12f, 5f, 12f, 19f); ln(5f, 12f, 19f, 12f) }
            "newfolder" -> { folderShape(); ln(12f, 10.3f, 12f, 15.7f); ln(9.3f, 13f, 14.7f, 13f) }
            "sort" -> { ln(4f, 7f, 20f, 7f); ln(4f, 12f, 15f, 12f); ln(4f, 17f, 10f, 17f) }
            "check" -> path { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
            "close" -> { ln(6f, 6f, 18f, 18f); ln(18f, 6f, 6f, 18f) }
            "settings" -> for ((y, x) in listOf(6f to 9f, 12f to 15f, 18f to 7.5f)) { ln(4f, y, x - 2.3f, y); ln(x + 2.3f, y, 20f, y); circ(x, y, 2.3f) }
            "restore" -> path { moveTo(9f, 5f); lineTo(4f, 10f); lineTo(9f, 15f); moveTo(4f, 10f); lineTo(14f, 10f); quadTo(20f, 10f, 20f, 15f); quadTo(20f, 20f, 14.5f, 20f); lineTo(11f, 20f) }
            "grid" -> { rr(4f, 4f, 10.5f, 10.5f, 1.8f); rr(13.5f, 4f, 20f, 10.5f, 1.8f); rr(4f, 13.5f, 10.5f, 20f, 1.8f); rr(13.5f, 13.5f, 20f, 20f, 1.8f) }
            "list" -> { ln(4f, 6f, 20f, 6f); ln(4f, 12f, 20f, 12f); ln(4f, 18f, 20f, 18f) }
            "phone" -> { rr(6f, 2.5f, 18f, 21.5f, 2.6f); ln(10.5f, 18.3f, 13.5f, 18.3f) }
            "sd" -> {
                path { moveTo(9f, 3f); lineTo(17f, 3f); quadTo(19f, 3f, 19f, 5f); lineTo(19f, 19f); quadTo(19f, 21f, 17f, 21f); lineTo(7f, 21f); quadTo(5f, 21f, 5f, 19f); lineTo(5f, 7f); close() }
                ln(10f, 6f, 10f, 8.5f); ln(13f, 6f, 13f, 8.5f); ln(16f, 6f, 16f, 8.5f)
            }
            "play" -> path(true) { moveTo(8f, 5f); lineTo(19f, 12f); lineTo(8f, 19f); close() }
            "up" -> { ln(5f, 4.5f, 19f, 4.5f); ln(12f, 20f, 12f, 9f); path { moveTo(7.5f, 13.5f); lineTo(12f, 9f); lineTo(16.5f, 13.5f) } }
            "history" -> { path { moveTo(4.5f, 12f); quadTo(4.5f, 4.5f, 12f, 4.5f); quadTo(19.5f, 4.5f, 19.5f, 12f); quadTo(19.5f, 19.5f, 12f, 19.5f); quadTo(7.5f, 19.5f, 5.5f, 16f) }; path { moveTo(2.5f, 9.5f); lineTo(4.5f, 12.5f); lineTo(7f, 10f) }; path { moveTo(12f, 8f); lineTo(12f, 12f); lineTo(15f, 14f) } }
            "moon" -> { path { moveTo(19f, 14.5f); quadTo(17.5f, 15.5f, 15.5f, 15.5f); quadTo(9f, 15.5f, 8.5f, 9f); quadTo(8.5f, 6.5f, 10f, 4.8f); quadTo(4.5f, 6f, 4.5f, 12f); quadTo(4.5f, 19.5f, 12f, 19.5f); quadTo(17f, 19.5f, 19f, 14.5f) } }
            "mic" -> { rr(9f, 3f, 15f, 14f, 3f, false); path { moveTo(5.5f, 11f); quadTo(5.5f, 17.5f, 12f, 17.5f); quadTo(18.5f, 17.5f, 18.5f, 11f) }; ln(12f, 17.5f, 12f, 21f); ln(9f, 21f, 15f, 21f) }
            "hdmi" -> { rr(3.5f, 5f, 20.5f, 16f, 2f, false); ln(8f, 20f, 16f, 20f); ln(12f, 16f, 12f, 20f); path { moveTo(9f, 10.5f); lineTo(15f, 10.5f); moveTo(12.5f, 8f); lineTo(15f, 10.5f); lineTo(12.5f, 13f) } }
            "refresh" -> { path { moveTo(19f, 12f); quadTo(19f, 19f, 12f, 19f); quadTo(5f, 19f, 5f, 12f); quadTo(5f, 5f, 12f, 5f); quadTo(15.5f, 5f, 17.5f, 7.5f) }; path { moveTo(18f, 3.5f); lineTo(18f, 8f); lineTo(13.5f, 8f) } }
            "pause" -> { rr(6.5f, 5f, 10f, 19f, 1f, true); rr(14f, 5f, 17.5f, 19f, 1f, true) }
            "next" -> { path(true) { moveTo(6f, 5.5f); lineTo(15f, 12f); lineTo(6f, 18.5f); close() }; rr(16f, 5.5f, 18.5f, 18.5f, 1f, true) }
            "prev" -> { path(true) { moveTo(18f, 5.5f); lineTo(9f, 12f); lineTo(18f, 18.5f); close() }; rr(5.5f, 5.5f, 8f, 18.5f, 1f, true) }
            "open" -> {
                path { moveTo(14f, 4f); lineTo(20f, 4f); lineTo(20f, 10f) }; ln(20f, 4f, 11f, 13f)
                path { moveTo(10f, 5f); lineTo(5.5f, 5f); quadTo(4f, 5f, 4f, 6.5f); lineTo(4f, 18.5f); quadTo(4f, 20f, 5.5f, 20f); lineTo(17.5f, 20f); quadTo(19f, 20f, 19f, 18.5f); lineTo(19f, 14f) }
            }
            "selall" -> { rr(4f, 4f, 20f, 20f, 3.5f); path { moveTo(8f, 12.3f); lineTo(11f, 15.3f); lineTo(16.5f, 9f) } }
            "home" -> { path { moveTo(4f, 10.5f); lineTo(12f, 4f); lineTo(20f, 10.5f) }; path { moveTo(6f, 9f); lineTo(6f, 19f); quadTo(6f, 20f, 7f, 20f); lineTo(17f, 20f); quadTo(18f, 20f, 18f, 19f); lineTo(18f, 9f) } }
            "eye" -> { path { moveTo(2.5f, 12f); quadTo(12f, 2.5f, 21.5f, 12f); quadTo(12f, 21.5f, 2.5f, 12f); close() }; circ(12f, 12f, 3f) }
            "clock" -> { circ(12f, 12f, 9f); path { moveTo(12f, 7f); lineTo(12f, 12f); lineTo(15.5f, 14f) } }
            "camera" -> { rr(3f, 7f, 21f, 19f, 2.5f); path { moveTo(8f, 7f); lineTo(9.5f, 4.5f); lineTo(14.5f, 4.5f); lineTo(16f, 7f) }; circ(12f, 13f, 3.5f) }
            "globe" -> { circ(12f, 12f, 9f); c.drawOval(RectF(8.3f, 3f, 15.7f, 21f), st); ln(3f, 12f, 21f, 12f) }
            "theme" -> { circ(12f, 12f, 8.5f); path(true) { moveTo(12f, 3.5f); arcTo(RectF(3.5f, 3.5f, 20.5f, 20.5f), -90f, 180f); close() } }
            "extract" -> { path { moveTo(12f, 3f); lineTo(20f, 7.5f); lineTo(20f, 16.5f); lineTo(12f, 21f); lineTo(4f, 16.5f); lineTo(4f, 7.5f); close() }; ln(12f, 8f, 12f, 15f); path { moveTo(9f, 12f); lineTo(12f, 15f); lineTo(15f, 12f) } }
            "user" -> { circ(12f, 8f, 4f); path { moveTo(4.5f, 20.5f); quadTo(5f, 14f, 12f, 14f); quadTo(19f, 14f, 19.5f, 20.5f) } }
            "lock" -> { rr(5f, 10.5f, 19f, 20.5f, 2.2f); path { moveTo(8f, 10.5f); lineTo(8f, 7.5f); quadTo(8f, 3.5f, 12f, 3.5f); quadTo(16f, 3.5f, 16f, 7.5f); lineTo(16f, 10.5f) }; circ(12f, 15.4f, 1.3f, true) }
            "unlock" -> { rr(5f, 10.5f, 19f, 20.5f, 2.2f); path { moveTo(8f, 10.5f); lineTo(8f, 7.5f); quadTo(8f, 3.5f, 12f, 3.5f); quadTo(15.5f, 3.5f, 15.9f, 6.5f) }; circ(12f, 15.4f, 1.3f, true) }
            "book" -> {
                path { moveTo(12f, 6.5f); quadTo(12f, 4.5f, 10f, 4.5f); lineTo(4.5f, 4.5f); lineTo(4.5f, 18f); lineTo(10f, 18f); quadTo(12f, 18f, 12f, 20f); close() }
                path { moveTo(12f, 6.5f); quadTo(12f, 4.5f, 14f, 4.5f); lineTo(19.5f, 4.5f); lineTo(19.5f, 18f); lineTo(14f, 18f); quadTo(12f, 18f, 12f, 20f) }
            }
            "apps" -> { rr(4f, 4f, 10.5f, 10.5f, 2.5f); rr(13.5f, 4f, 20f, 10.5f, 2.5f); rr(4f, 13.5f, 10.5f, 20f, 2.5f); circ(16.75f, 16.75f, 3.25f) }
            "pc" -> { rr(3f, 4f, 21f, 16f, 2f); ln(9f, 20f, 15f, 20f); ln(12f, 16f, 12f, 20f) }
            "bluetooth" -> path { moveTo(7f, 7.5f); lineTo(17f, 16.5f); lineTo(12f, 21f); lineTo(12f, 3f); lineTo(17f, 7.5f); lineTo(7f, 16.5f) }
            "clouddl" -> {
                path { moveTo(7.5f, 18f); quadTo(3f, 18f, 3f, 14.3f); quadTo(3f, 10.8f, 6.6f, 10.6f); quadTo(7.4f, 5.5f, 12f, 5.5f); quadTo(16.6f, 5.5f, 17.4f, 10.6f); quadTo(21f, 10.8f, 21f, 14.3f); quadTo(21f, 18f, 16.5f, 18f) }
                ln(12f, 10.5f, 12f, 18.5f); path { moveTo(9.5f, 16f); lineTo(12f, 18.5f); lineTo(14.5f, 16f) }
            }
            "star" -> path { moveTo(12f, 3.5f); lineTo(14.6f, 8.9f); lineTo(20.5f, 9.6f); lineTo(16.1f, 13.6f); lineTo(17.3f, 19.5f); lineTo(12f, 16.6f); lineTo(6.7f, 19.5f); lineTo(7.9f, 13.6f); lineTo(3.5f, 9.6f); lineTo(9.4f, 8.9f); close() }
            "starfill" -> path(true) { moveTo(12f, 3.5f); lineTo(14.6f, 8.9f); lineTo(20.5f, 9.6f); lineTo(16.1f, 13.6f); lineTo(17.3f, 19.5f); lineTo(12f, 16.6f); lineTo(6.7f, 19.5f); lineTo(7.9f, 13.6f); lineTo(3.5f, 9.6f); lineTo(9.4f, 8.9f); close() }
            "chart" -> { rr(4f, 12f, 8f, 20f, 1.2f); rr(10f, 7f, 14f, 20f, 1.2f); rr(16f, 3.5f, 20f, 20f, 1.2f) }
            "hidden" -> { path { moveTo(2.5f, 12f); quadTo(12f, 2.5f, 21.5f, 12f); quadTo(12f, 21.5f, 2.5f, 12f); close() }; circ(12f, 12f, 3f); ln(4f, 4f, 20f, 20f) }
            "help" -> { circ(12f, 12f, 9f); path { moveTo(9.3f, 9.4f); quadTo(9.5f, 6.8f, 12f, 6.8f); quadTo(14.7f, 6.8f, 14.7f, 9.3f); quadTo(14.7f, 11f, 12.8f, 11.8f); quadTo(12f, 12.2f, 12f, 13.6f) }; circ(12f, 16.9f, 1.1f, true) }
            "lan" -> { rr(9f, 3f, 15f, 8.5f, 1.3f); rr(3f, 15.5f, 9f, 21f, 1.3f); rr(15f, 15.5f, 21f, 21f, 1.3f); ln(12f, 8.5f, 12f, 12f); path { moveTo(6f, 15.5f); lineTo(6f, 12f); lineTo(18f, 12f); lineTo(18f, 15.5f) } }
            "server" -> { rr(4f, 3.5f, 20f, 10.5f, 2f); rr(4f, 13.5f, 20f, 20.5f, 2f); circ(7.5f, 7f, 1f, true); circ(7.5f, 17f, 1f, true); ln(11f, 7f, 16.5f, 7f); ln(11f, 17f, 16.5f, 17f) }
            "cloud" -> path { moveTo(7.5f, 18.5f); quadTo(3f, 18.5f, 3f, 14.6f); quadTo(3f, 11.1f, 6.6f, 10.9f); quadTo(7.4f, 5.8f, 12f, 5.8f); quadTo(16.6f, 5.8f, 17.4f, 10.9f); quadTo(21f, 11.1f, 21f, 14.6f); quadTo(21f, 18.5f, 16.5f, 18.5f); close() }
            "upload" -> { ln(12f, 15f, 12f, 4f); path { moveTo(7.5f, 8.5f); lineTo(12f, 4f); lineTo(16.5f, 8.5f) }; ln(5f, 19.5f, 19f, 19.5f) }
            "tv" -> { rr(2.5f, 4.5f, 21.5f, 17f, 2f); ln(8f, 20.5f, 16f, 20.5f) }
            "copies" -> { rr(8f, 8f, 20f, 20f, 2.2f); rr(4f, 4f, 16f, 16f, 2.2f) }
            "broom" -> { ln(15f, 3f, 11f, 11f); path { moveTo(6f, 11f); lineTo(16f, 13.5f); lineTo(14f, 21f); lineTo(4f, 18.5f); close() }; ln(8f, 14f, 7f, 19f); ln(11.5f, 15f, 10.5f, 20f) }
            "finger" -> { path { moveTo(6.5f, 9f); quadTo(8f, 4.5f, 12f, 4.5f); quadTo(16.5f, 4.5f, 17.5f, 9.5f) }; path { moveTo(8.5f, 19f); quadTo(7.8f, 15f, 8.3f, 12f); quadTo(9f, 8.5f, 12f, 8.5f); quadTo(15.3f, 8.5f, 15.5f, 12.5f); quadTo(15.6f, 15f, 14.8f, 17.5f) }; path { moveTo(12f, 12f); quadTo(12.3f, 16f, 11.2f, 20f) }; path { moveTo(18.2f, 12.5f); quadTo(18.3f, 15f, 17.8f, 16.5f) } }
            "dual" -> { rr(4f, 3.5f, 20f, 20.5f, 2.5f); ln(4f, 12f, 20f, 12f); path { moveTo(14f, 6.5f); lineTo(16f, 8.5f); lineTo(14f, 10.5f) }; ln(8f, 8.5f, 16f, 8.5f); path { moveTo(10f, 13.5f); lineTo(8f, 15.5f); lineTo(10f, 17.5f) }; ln(8f, 15.5f, 16f, 15.5f) }
            "remote" -> { rr(7f, 2.5f, 17f, 21.5f, 3f); circ(12f, 8f, 2.4f); circ(9.8f, 14f, 0.9f, true); circ(14.2f, 14f, 0.9f, true); circ(9.8f, 17.5f, 0.9f, true); circ(14.2f, 17.5f, 0.9f, true) }
            "record" -> { circ(12f, 12f, 9f); circ(12f, 12f, 4.5f, true) }
            "mirror" -> { rr(2.5f, 4.5f, 21.5f, 16f, 2f); ln(8f, 20f, 16f, 20f); rr(14f, 9f, 19f, 18.5f, 1.5f) }
            "power" -> { ln(12f, 3f, 12f, 11f); path { moveTo(7f, 6.5f); quadTo(4f, 9f, 4f, 13f); quadTo(4f, 21f, 12f, 21f); quadTo(20f, 21f, 20f, 13f); quadTo(20f, 9f, 17f, 6.5f) } }
            "volup", "voldown", "mute" -> {
                path { moveTo(4f, 9.5f); lineTo(7.5f, 9.5f); lineTo(11.5f, 5.5f); lineTo(11.5f, 18.5f); lineTo(7.5f, 14.5f); lineTo(4f, 14.5f); close() }
                when (name) {
                    "volup" -> { ln(17.5f, 9f, 17.5f, 15f); ln(14.5f, 12f, 20.5f, 12f) }
                    "voldown" -> ln(14.5f, 12f, 20.5f, 12f)
                    else -> { ln(15f, 9.5f, 20f, 14.5f); ln(20f, 9.5f, 15f, 14.5f) }
                }
            }
            "backspace" -> { path { moveTo(8f, 5.5f); lineTo(20f, 5.5f); quadTo(21.5f, 5.5f, 21.5f, 7f); lineTo(21.5f, 17f); quadTo(21.5f, 18.5f, 20f, 18.5f); lineTo(8f, 18.5f); lineTo(2.5f, 12f); close() }; ln(11.5f, 9.5f, 16.5f, 14.5f); ln(16.5f, 9.5f, 11.5f, 14.5f) }
            "tabs" -> { rr(3f, 7f, 21f, 20f, 2.2f); path { moveTo(3f, 9f); lineTo(3f, 5.5f); quadTo(3f, 4f, 4.5f, 4f); lineTo(9.5f, 4f); quadTo(11f, 4f, 11f, 5.5f); lineTo(11f, 7f) } }
            "scan" -> { path { moveTo(4f, 8f); lineTo(4f, 5f); quadTo(4f, 4f, 5f, 4f); lineTo(8f, 4f) }; path { moveTo(16f, 4f); lineTo(19f, 4f); quadTo(20f, 4f, 20f, 5f); lineTo(20f, 8f) }; path { moveTo(20f, 16f); lineTo(20f, 19f); quadTo(20f, 20f, 19f, 20f); lineTo(16f, 20f) }; path { moveTo(8f, 20f); lineTo(5f, 20f); quadTo(4f, 20f, 4f, 19f); lineTo(4f, 16f) }; ln(7f, 12f, 17f, 12f) }
            "qr" -> { rr(4f, 4f, 10f, 10f, 1f); rr(14f, 4f, 20f, 10f, 1f); rr(4f, 14f, 10f, 20f, 1f); rr(6.3f, 6.3f, 7.7f, 7.7f, 0.3f, true); rr(16.3f, 6.3f, 17.7f, 7.7f, 0.3f, true); rr(6.3f, 16.3f, 7.7f, 17.7f, 0.3f, true); ln(14f, 14f, 14f, 16f); ln(17f, 14f, 20f, 14f); ln(14f, 19.5f, 20f, 19.5f); ln(17f, 17f, 17f, 19.5f) }
            "shuffle" -> { path { moveTo(4f, 7f); lineTo(7f, 7f); quadTo(10f, 7f, 12f, 12f); quadTo(14f, 17f, 17f, 17f); lineTo(20f, 17f) }; path { moveTo(4f, 17f); lineTo(7f, 17f); quadTo(10f, 17f, 12f, 12f); quadTo(14f, 7f, 17f, 7f); lineTo(20f, 7f) }; path { moveTo(17.5f, 4.5f); lineTo(20f, 7f); lineTo(17.5f, 9.5f) }; path { moveTo(17.5f, 14.5f); lineTo(20f, 17f); lineTo(17.5f, 19.5f) } }
            "repeat" -> { path { moveTo(4f, 11f); lineTo(4f, 9f); quadTo(4f, 6.5f, 6.5f, 6.5f); lineTo(19f, 6.5f) }; path { moveTo(16.5f, 4f); lineTo(19f, 6.5f); lineTo(16.5f, 9f) }; path { moveTo(20f, 13f); lineTo(20f, 15f); quadTo(20f, 17.5f, 17.5f, 17.5f); lineTo(5f, 17.5f) }; path { moveTo(7.5f, 15f); lineTo(5f, 17.5f); lineTo(7.5f, 20f) } }
            "spark" -> { path { moveTo(12f, 3f); quadTo(13f, 10f, 20f, 11.5f); quadTo(13f, 13f, 12f, 20.5f); quadTo(11f, 13f, 4f, 11.5f); quadTo(11f, 10f, 12f, 3f); close() }; circ(19f, 4.5f, 1.2f, true); circ(5f, 19f, 1f, true) }
            "shrink" -> { path { moveTo(4f, 9f); lineTo(9f, 9f); lineTo(9f, 4f) }; ln(9f, 9f, 3.5f, 3.5f); path { moveTo(20f, 15f); lineTo(15f, 15f); lineTo(15f, 20f) }; ln(15f, 15f, 20.5f, 20.5f); path { moveTo(15f, 4f); lineTo(15f, 9f); lineTo(20f, 9f) }; ln(15f, 9f, 20.5f, 3.5f); path { moveTo(9f, 20f); lineTo(9f, 15f); lineTo(4f, 15f) }; ln(9f, 15f, 3.5f, 20.5f) }
            "gallery" -> { rr(6f, 3f, 21f, 16f, 2.2f); path { moveTo(3f, 7f); lineTo(3f, 19f); quadTo(3f, 21f, 5f, 21f); lineTo(17f, 21f) }; path { moveTo(7f, 14f); lineTo(11f, 10f); lineTo(14f, 13f); lineTo(16f, 11f); lineTo(20f, 15f) }; circ(16f, 7f, 1.4f) }
            "tag" -> { path { moveTo(3.5f, 11f); lineTo(3.5f, 4.5f); quadTo(3.5f, 3.5f, 4.5f, 3.5f); lineTo(11f, 3.5f); lineTo(20.5f, 13f); lineTo(13f, 20.5f); close() }; circ(8f, 8f, 1.5f) }
            "wifi" -> { path { moveTo(2.5f, 9f); quadTo(12f, 0.5f, 21.5f, 9f) }; path { moveTo(5.5f, 12.3f); quadTo(12f, 6.5f, 18.5f, 12.3f) }; path { moveTo(8.6f, 15.6f); quadTo(12f, 12.6f, 15.4f, 15.6f) }; circ(12f, 19f, 1.3f) }
            "palette" -> { path { moveTo(12f, 3.5f); quadTo(20.5f, 3.5f, 20.5f, 11f); quadTo(20.5f, 15.5f, 16f, 15.5f); lineTo(14.2f, 15.5f); quadTo(12.5f, 15.5f, 13.3f, 17.3f); quadTo(14.2f, 20.5f, 12f, 20.5f); quadTo(3.5f, 20.5f, 3.5f, 12f); quadTo(3.5f, 3.5f, 12f, 3.5f); close() }; circ(8f, 10.5f, 1.3f); circ(11.5f, 7.5f, 1.3f); circ(15.5f, 9f, 1.3f) }
            "chat" -> { path { moveTo(12f, 3.5f); quadTo(20.5f, 3.5f, 20.5f, 11.5f); quadTo(20.5f, 19.5f, 12f, 19.5f); quadTo(9.8f, 19.5f, 8f, 18.7f); lineTo(3.8f, 20.2f); lineTo(5.1f, 16.4f); quadTo(3.5f, 14.3f, 3.5f, 11.5f); quadTo(3.5f, 3.5f, 12f, 3.5f); close() }; ln(8.5f, 10f, 15.5f, 10f); ln(8.5f, 13.5f, 13f, 13.5f) }
            "calendar" -> { rr(3.5f, 5f, 20.5f, 20.5f, 2.5f); ln(3.5f, 9.5f, 20.5f, 9.5f); ln(8f, 3f, 8f, 6.5f); ln(16f, 3f, 16f, 6.5f) }
            "pin" -> { path { moveTo(12f, 21.5f); quadTo(5f, 14.5f, 5f, 9.5f); quadTo(5f, 3f, 12f, 3f); quadTo(19f, 3f, 19f, 9.5f); quadTo(19f, 14.5f, 12f, 21.5f); close() }; circ(12f, 9.5f, 2.6f) }
            "undo" -> path { moveTo(8f, 5f); lineTo(4f, 9f); lineTo(8f, 13f); moveTo(4f, 9f); lineTo(14.5f, 9f); quadTo(20f, 9f, 20f, 14f); quadTo(20f, 19f, 14.5f, 19f); lineTo(9f, 19f) }
            "redo" -> path { moveTo(16f, 5f); lineTo(20f, 9f); lineTo(16f, 13f); moveTo(20f, 9f); lineTo(9.5f, 9f); quadTo(4f, 9f, 4f, 14f); quadTo(4f, 19f, 9.5f, 19f); lineTo(15f, 19f) }
            "textsize" -> { path { moveTo(3f, 19f); lineTo(8f, 6f); lineTo(13f, 19f) }; ln(5f, 14.5f, 11f, 14.5f); path { moveTo(14f, 19f); lineTo(17.5f, 10f); lineTo(21f, 19f) }; ln(15.3f, 16f, 19.7f, 16f) }
            else -> fileShape()
        }
        canvas.restore()
    }
}
