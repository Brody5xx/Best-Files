package com.luisell.bestfiles

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class CapturasIconTest {
    @Test fun icono() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val apk = File("/tmp/prueba.apk")
        var reads = 0; var bytes = 0L
        TvIcons.testReader = { _, off, len -> reads++; bytes += len; RandomAccessFile(apk, "r").use { r -> r.seek(off); val b = ByteArray(minOf(len.toLong(), apk.length() - off).toInt()); r.readFully(b); b } }
        val info = TvIcons.fromApk(ctx, "com.prueba", apk.absolutePath, apk.length())
        info?.icon?.let { b -> println("PIXEL centro=" + Integer.toHexString(b.getPixel(72, 72)) + " borde=" + Integer.toHexString(b.getPixel(20, 72))); java.io.FileOutputStream("/tmp/icono.png").use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        println("ICONO label=[${info?.label}] icon=${info?.icon?.width} lecturas=$reads bytes=$bytes de ${apk.length()}")
    }
}
