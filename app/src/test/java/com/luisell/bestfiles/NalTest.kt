package com.luisell.bestfiles

import org.junit.Test
import java.io.File
import java.io.InputStream

class CapturasNalTest {
    @Test fun nal() {
        if (System.getenv("CAPTURAS") == null) return
        val data = File("/tmp/t.h264").readBytes()
        // leer en pedazos pequeños y raros para probar los bordes
        val slow = object : InputStream() {
            var p = 0
            override fun read() = if (p < data.size) data[p++].toInt() and 0xff else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int { if (p >= data.size) return -1; val n = minOf(len, 7 + p % 13, data.size - p); System.arraycopy(data, p, b, off, n); p += n; return n }
        }
        val r = NalReader(slow)
        val types = HashMap<Int, Int>(); var total = 0; var bytes = 0L
        while (true) { val n = r.next() ?: break; types[n[0].toInt() and 0x1f] = (types[n[0].toInt() and 0x1f] ?: 0) + 1; total++; bytes += n.size }
        println("NAL $total ${types.toSortedMap()} bytes=$bytes de ${data.size}")
        check(total == 93 && types[1] == 89)
    }
}
