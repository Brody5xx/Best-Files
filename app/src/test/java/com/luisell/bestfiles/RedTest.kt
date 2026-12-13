package com.luisell.bestfiles

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Prueba FTP y WebDAV contra servidores locales (solo aquí; no en GitHub). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class CapturasRedTest {
    private fun run(fs: RemoteFs, start: String, sub: String, expectName: String, expectText: String) {
        val top = fs.list(start)
        println("LISTA $start -> " + top.map { it.name + (if (it.isDir) "/" else "") })
        val d = top.first { it.name == sub && it.isDir }
        val inner = fs.list(d.path)
        val f = inner.first { it.name == expectName }
        check(fs.read(f.path).use { it.readBytes() }.toString(Charsets.UTF_8).trim() == expectText) { "lectura mala" }
        val data = ByteArray(200_000) { (it % 97).toByte() }
        fs.write(d.path, "subido.bin", data.size.toLong(), data.inputStream(), Job())
        val up = fs.list(d.path).first { it.name == "subido.bin" }
        check(up.size == data.size.toLong()) { "tamaño subido ${up.size}" }
        fs.rename(up, "renombrado.bin")
        val ren = fs.list(d.path).first { it.name == "renombrado.bin" }
        fs.mkdir(d.path, "nueva carpeta")
        val nc = fs.list(d.path).first { it.name == "nueva carpeta" && it.isDir }
        fs.write(nc.path, "x.txt", 2, "hi".byteInputStream(), Job())
        fs.delete(ren); fs.delete(nc)
        val end = fs.list(d.path).map { it.name }
        check("renombrado.bin" !in end && "nueva carpeta" !in end) { "no borró: $end" }
        fs.close()
    }

    @Test fun ftpYDav() {
        if (System.getenv("CAPTURAS") == null) return
        Prefs.init(org.robolectric.RuntimeEnvironment.getApplication())
        run(FtpFs(Conn("1", "ftp", "t", "127.0.0.1", 2121, "yo", "clave", "/", "")), "/", "docs", "a.txt", "hola ftp")
        println("FTP OK")
        run(DavFs(Conn("2", "webdav", "t", "http://127.0.0.1:8099/dav/", 0, "yo", "clave", "/", "")), "/", "fotos", "mi foto.txt", "hola dav")
        println("WEBDAV OK")
    }
}
