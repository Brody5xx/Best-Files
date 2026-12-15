package com.luisell.bestfiles

import android.os.Looper
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PruebaHistorialTest {
    private fun idle() { repeat(10) { Thread.sleep(150); shadowOf(Looper.getMainLooper()).idle() } }
    private fun rel(f: File) = f.absolutePath.removePrefix(Storage.root.absolutePath + "/")
    @Test fun historial() {
        if (System.getenv("CAPTURAS") == null) return
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(ctx).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE)
        Prefs.init(ctx); Prefs.sp.edit().putBoolean("guideOffered", true).apply(); L.update()
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        // --- ordenar descargas ---
        val dl = Sorter.downloads.apply { mkdirs() }
        val names = listOf("Factura.pdf", "foto.jpg", "app.apk", "fotos.zip", "cancion.mp3", "libro.epub", "notas.txt", "pelicula.mp4", "bajando.pdf.crdownload", "raro.xyz")
        for (n in names) File(dl, n).apply { writeText("x"); setLastModified(System.currentTimeMillis() - 60_000) }
        File(dl, "recien.pdf").writeText("x")  // se está bajando ahora mismo: no se toca
        val items = Sorter.pending(false)
        println("para ordenar: " + items.map { it.first.name + " → " + it.second.dest })
        val moved = Sorter.sort(ctx, items)
        println("quedan en Download: " + (dl.listFiles()?.filter { it.isFile }?.map { it.name }?.sorted()))
        assertTrue(moved.size == 8 && File(Storage.root, "Documents/Factura.pdf").exists() && File(Storage.root, "Download/APKs/app.apk").exists() && File(dl, "bajando.pdf.crdownload").exists() && File(dl, "recien.pdf").exists())
        History.undoLast(act) {}; idle()
        println("después de deshacer: " + (dl.listFiles()?.filter { it.isFile }?.map { it.name }?.sorted()))
        assertTrue(File(dl, "Factura.pdf").exists() && File(dl, "app.apk").exists() && !File(Storage.root, "Documents/Factura.pdf").exists())
        // --- mover, renombrar, borrar ---
        val a = File(Storage.root, "Fotos").apply { mkdirs() }; val b = File(Storage.root, "Viaje").apply { mkdirs() }
        val f1 = File(a, "playa.jpg").apply { writeText("1") }
        val pairs = ArrayList<Pair<File, File>>(); Ops.move(listOf(f1), b, Job(), pairs); History.add(History.MOVE, pairs)
        val f2 = File(b, "playa.jpg"); val f3 = File(b, "playa 2026.jpg"); f2.renameTo(f3); History.add(History.RENAME, listOf(f2 to f3))
        History.addTrash(Trash.put(listOf(f3), Job()))
        println("historial: " + History.all().map { History.describe(it) + (if (History.canUndo(it)) " [se puede deshacer]" else "") })
        for (r in History.all().reversed()) { if (History.canUndo(r)) { History.undo(act, r) {}; idle() } }
        println("al deshacer todo: playa.jpg en Fotos=${File(a, "playa.jpg").exists()} | en Viaje=${b.list()?.toList()}")
        assertTrue(File(a, "playa.jpg").exists())
    }
}
