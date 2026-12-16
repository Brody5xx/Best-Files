package com.luisell.bestfiles

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.view.View
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Convertir archivos (todo en el teléfono, sin internet):
 *  - Fotos: a JPG, PNG o WEBP (también las HEIC del iPhone o de Samsung).
 *  - Videos: sacar el audio (canción o lo que se habla) sin perder calidad.
 * El original no se toca: se crea un archivo nuevo al lado.
 */
object Convert {
    enum class Img(val ext: String, val es: String, val en: String) {
        JPG("jpg", "JPG (el más usado)", "JPG (most common)"), PNG("png", "PNG (sin pérdida)", "PNG (lossless)"), WEBP("webp", "WEBP (pesa menos)", "WEBP (smaller)")
    }

    fun isImage(f: File) = extOf(f.name) in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif", "avif", "dng")
    fun isVideo(f: File) = kindOf(f.name, false) == Kind.VIDEO

    /** Lee la foto ya girada como se ve (y las HEIC) */
    fun decode(f: File): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) try {
            return android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(f)) { d, _, _ ->
                d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE; d.isMutableRequired = false
            }
        } catch (_: Exception) {}
        val b = BitmapFactory.decodeFile(f.absolutePath) ?: throw IOException(L.t("No se pudo leer la foto", "Couldn't read the photo"))
        val rot = try { when (android.media.ExifInterface(f.absolutePath).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f } } catch (_: Exception) { 0f }
        return if (rot == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot) }, true)
    }

    fun image(f: File, to: Img, quality: Int = 92): File {
        val bmp = decode(f)
        val out = Ops.unique(f.parentFile!!, f.nameWithoutExtension + "." + to.ext)
        val src = if (to == Img.JPG && bmp.hasAlpha()) Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888).also { c -> android.graphics.Canvas(c).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(bmp, 0f, 0f, null) } } else bmp
        val fmt = when (to) { Img.JPG -> Bitmap.CompressFormat.JPEG; Img.PNG -> Bitmap.CompressFormat.PNG; Img.WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP }
        try { out.outputStream().use { if (!src.compress(fmt, quality, it)) throw IOException("compress") } } catch (e: Exception) { out.delete(); throw e }
        // la fecha de la foto se mantiene, así sigue en su lugar en la galería
        out.setLastModified(f.lastModified())
        return out
    }

    /** Saca la pista de audio de un video (no la vuelve a codificar: queda con la misma calidad) */
    fun audio(f: File, job: Job): File {
        val ex = MediaExtractor()
        ex.setDataSource(f.absolutePath)
        try {
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw IOException(L.t("Este video no tiene sonido", "This video has no sound"))
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val (ext, mux) = when (mime) {
                MediaFormat.MIMETYPE_AUDIO_AAC -> "m4a" to MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                MediaFormat.MIMETYPE_AUDIO_OPUS, MediaFormat.MIMETYPE_AUDIO_VORBIS -> "webm" to MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
                MediaFormat.MIMETYPE_AUDIO_AMR_NB -> "3gp" to MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP
                else -> throw IOException(L.t("El sonido de este video está en un formato que no se puede sacar", "This video's sound is in a format that can't be extracted"))
            }
            val outDir = File(Storage.root, "Music/Audio de videos").apply { mkdirs() }
            val out = Ops.unique(outDir, f.nameWithoutExtension + "." + ext)
            val dur = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            job.total = dur.coerceAtLeast(1); job.current = f.name
            val m = MediaMuxer(out.absolutePath, mux)
            try {
                val t = m.addTrack(fmt); m.start()
                ex.selectTrack(track)
                val buf = ByteBuffer.allocate(if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024) else 512 * 1024)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    job.check()
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) break
                    info.set(0, n, ex.sampleTime, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    m.writeSampleData(t, buf, info)
                    job.done = ex.sampleTime.coerceAtLeast(0)
                    ex.advance()
                }
                m.stop()
            } catch (e: Throwable) { try { m.release() } catch (_: Exception) {}; out.delete(); throw e }
            m.release()
            return out
        } finally { ex.release() }
    }

    /** Menú "Convertir" para lo que está seleccionado */
    fun menu(a: MainActivity, files: List<File>, root: View, done: () -> Unit) {
        val imgs = files.filter { isImage(it) }; val vids = files.filter { isVideo(it) }
        val d = Dlg(a).title(L.t("Convertir", "Convert"))
        if (imgs.isNotEmpty()) {
            d.message(L.t("Fotos (${imgs.size}): se crea una copia en el formato nuevo, al lado de la original.", "Photos (${imgs.size}): a copy in the new format is created next to the original."))
            for (t in Img.values()) d.option("image", L.t("A ", "To ") + L.t(t.es, t.en)) { images(a, imgs, t, root, done) }
        }
        if (vids.isNotEmpty()) d.option("audio", L.t("Sacar el audio de ${if (vids.size == 1) "este video" else "${vids.size} videos"}", "Extract audio from ${if (vids.size == 1) "this video" else "${vids.size} videos"}")) { audios(a, vids, root, done) }
        if (imgs.isEmpty() && vids.isEmpty()) d.message(L.t("Por ahora se pueden convertir fotos y videos.", "For now, photos and videos can be converted."))
        d.btn(L.t("Cerrar", "Close"), Pal.sub).show()
    }

    private fun images(a: MainActivity, imgs: List<File>, t: Img, root: View, done: () -> Unit) {
        val outs = ArrayList<File>(); val bad = ArrayList<String>()
        Ops.run(a, L.t("Convirtiendo a ", "Converting to ") + t.ext.uppercase(), { job ->
            job.total = imgs.size.toLong()
            for (f in imgs) { job.check(); job.current = f.name; try { outs += image(f, t) } catch (e: Cancelled) { throw e } catch (e: Throwable) { bad += f.name }; job.done++ }
        }) { _ ->
            Ops.scan(a, outs); done()
            Snack.show(root as android.view.ViewGroup, L.t("Listo: ${outs.size} convertidas", "Done: ${outs.size} converted") + if (bad.isNotEmpty()) L.t(". No se pudo: ", ". Failed: ") + bad.joinToString(", ") else "",
                if (outs.size == 1) L.t("Abrir", "Open") else null) { outs.firstOrNull()?.let { ViewerActivity.open(a, it) } }
        }
    }

    private fun audios(a: MainActivity, vids: List<File>, root: View, done: () -> Unit) {
        val outs = ArrayList<File>(); val bad = ArrayList<String>()
        Ops.run(a, L.t("Sacando el audio", "Extracting audio"), { job ->
            for (f in vids) { job.check(); job.done = 0; try { outs += audio(f, job) } catch (e: Cancelled) { throw e } catch (e: Exception) { bad += f.name + " (" + (e.message ?: "error") + ")" } }
        }) { _ ->
            Ops.scan(a, outs); done()
            Snack.show(root as android.view.ViewGroup, (if (outs.isNotEmpty()) L.t("Audio guardado en Music/Audio de videos", "Audio saved in Music/Audio de videos") else L.t("No se pudo sacar el audio", "Couldn't extract the audio")) + if (bad.isNotEmpty()) ": " + bad.joinToString(", ") else "",
                if (outs.isNotEmpty()) L.t("Escuchar", "Play") else null) { outs.firstOrNull()?.let { ViewerActivity.open(a, it) } }
        }
    }
}
