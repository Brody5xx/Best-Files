package com.luisell.bestfiles

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Extras de la TV: copia de seguridad de apps, abrir apps rápido y limpiar */
object TvExtra {
    val backupRoot get() = File(Storage.root, "Best Files/TV Apps")

    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()

    /** Guarda los APK de las apps de la TV en el teléfono (las que vienen en partes se guardan como .apks) */
    fun backup(a: MainActivity, pkgs: List<String>, root: android.view.ViewGroup) {
        val dir = File(backupRoot, (Adb.device?.name?.let { safe(it) } ?: "TV") + " " + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date()))
        var ok = 0; val fails = ArrayList<String>()
        Ops.run(a, L.t("Copia de seguridad de la TV", "TV backup"), { job ->
            dir.mkdirs()
            job.total = pkgs.size.toLong()
            for (p in pkgs) {
                job.check()
                val label = try { TvIcons.get(a, p)?.label?.takeIf { it.isNotBlank() } } catch (_: Exception) { null } ?: p.substringAfterLast('.')
                job.current = label
                try {
                    val paths = Adb.sh("pm path ${Adb.q(p)}").lines().mapNotNull { it.trim().removePrefix("package:").takeIf { x -> x.endsWith(".apk") } }
                    if (paths.isEmpty()) throw Exception("sin APK")
                    if (paths.size == 1) {
                        Adb.require().pull(File(dir, safe("$label ($p).apk")), paths[0])
                    } else {
                        val tmp = File(a.cacheDir, "bk").apply { deleteRecursively(); mkdirs() }
                        val parts = paths.mapIndexed { i, rp -> File(tmp, if (i == 0) "base.apk" else rp.substringAfterLast('/')).also { Adb.require().pull(it, rp) } }
                        ZipOutputStream(File(dir, safe("$label ($p).apks")).outputStream().buffered()).use { z ->
                            for (f in parts) { z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
                        }
                        tmp.deleteRecursively()
                    }
                    ok++
                } catch (e: Exception) { if (e is Cancelled) throw e; fails.add(label) }
                job.done++
            }
        }) { err ->
            Ops.scan(a, listOf(dir))
            if (err is Cancelled) { Snack.show(root, L.t("Copia cancelada", "Backup cancelled")); return@run }
            Dlg(a).title(L.t("Copia lista", "Backup ready"))
                .message(L.t("Se guardaron $ok apps en Best Files/TV Apps.", "$ok apps were saved in Best Files/TV Apps.") +
                    (if (fails.isNotEmpty()) L.t("\n\nNo se pudieron guardar: ", "\n\nCouldn't save: ") + fails.joinToString(", ") else "") +
                    L.t("\n\nPara reinstalarlas después: Apps de la TV > ⋮ > Restaurar una copia.", "\n\nTo reinstall them later: TV apps > ⋮ > Restore a backup."))
                .btn(L.t("Ver la carpeta", "Open folder"), Pal.sub) { a.push(FilesScreen(a, Mode.Folder(dir))) }
                .btn(L.t("Listo", "Done")).show()
        }
    }

    /** Reinstala todas las apps de una copia */
    fun restore(a: MainActivity, root: android.view.ViewGroup) {
        val copies = (backupRoot.listFiles() ?: emptyArray()).filter { it.isDirectory && (it.list()?.any { n -> n.endsWith(".apk") || n.endsWith(".apks") } == true) }.sortedByDescending { it.lastModified() }
        if (copies.isEmpty()) { a.toast(L.t("Todavía no tienes copias de la TV", "You don't have TV backups yet")); return }
        val d = Dlg(a).title(L.t("Restaurar una copia", "Restore a backup"))
        for (c in copies) d.option("folder", c.name + "  ·  " + fmtItems(c.list()?.size ?: 0).lowercase()) {
            val files = (c.listFiles() ?: emptyArray()).filter { it.name.endsWith(".apk") || it.name.endsWith(".apks") }
            var errors: List<String> = emptyList()
            Ops.run(a, L.t("Instalando en la TV", "Installing on TV"), { job -> job.total = files.size.toLong(); errors = Adb.install(a, files, job) }) { err -> TvScreen.installResult(a, root, err, errors, files.size) }
        }
        d.btn(L.t("Cerrar", "Close"), Pal.sub).show()
    }

    /** Apps que se pueden abrir en la TV: paquete -> actividad */
    fun launchables(): List<Pair<String, String>> {
        val out = LinkedHashMap<String, String>()
        for (cat in listOf("android.intent.category.LEANBACK_LAUNCHER", "android.intent.category.LAUNCHER")) {
            try {
                Adb.sh("cmd package query-activities --brief -a android.intent.action.MAIN -c $cat").lines()
                    .map { it.trim() }.filter { it.contains('/') && !it.contains(' ') }
                    .forEach { c -> val p = c.substringBefore('/'); if (!out.containsKey(p)) out[p] = c }
            } catch (_: Exception) {}
        }
        if (out.isEmpty()) Adb.sh("pm list packages -3").lines().mapNotNull { it.trim().removePrefix("package:").ifEmpty { null } }.forEach { out[it] = "" }
        val skip = setOf("com.android.settings", "com.android.tv.settings", "com.amazon.tv.launcher", "com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx")
        return out.filterKeys { it !in skip }.toList()
    }

    fun open(pkg: String, comp: String) = Adb.ex.execute {
        try { if (comp.isNotEmpty()) Adb.sh("am start -n ${Adb.q(comp)}") else Adb.sh("monkey -p ${Adb.q(pkg)} -c android.intent.category.LEANBACK_LAUNCHER 1 || monkey -p ${Adb.q(pkg)} 1") } catch (_: Exception) {}
    }

    /** Fila de íconos para abrir apps (para el control remoto) */
    fun launcherRow(a: MainActivity): View {
        val wrap = a.vbox()
        wrap.addView(a.label(L.t("Abrir app", "Open app"), 14f, Pal.sub, true), lp(MATCH, WRAP).m(l = 4.dp, b = 8.dp))
        val row = a.hbox()
        val sc = HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) }
        wrap.addView(sc, lp(MATCH, WRAP))
        Thread {
            val apps = try { launchables() } catch (_: Exception) { emptyList() }
            for ((p, comp) in apps) {
                val cell = a.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(6.dp, 4.dp, 6.dp, 4.dp); background = ripple(null, 16f) }
                val box = FrameLayout(a).apply { background = round(Pal.card, 16f); elevation = 2f.dp }
                val small = ImageView(a).apply { setImageDrawable(Ic("apk", Pal.accent)) }
                val big = ImageView(a).apply { scaleType = ImageView.ScaleType.FIT_CENTER; clipToOutline = true; outlineProvider = RoundOutline(16f.dp) }
                box.addView(small, FrameLayout.LayoutParams(24.dp, 24.dp, Gravity.CENTER)); box.addView(big, FrameLayout.LayoutParams(MATCH, MATCH))
                cell.addView(box, lp(60.dp, 60.dp))
                val name = a.label(p.substringAfterLast('.').replaceFirstChar { it.uppercase() }, 11.5f, Pal.text, lines = 1).apply { gravity = Gravity.CENTER; maxWidth = 72.dp }
                cell.addView(name, lp(72.dp, WRAP).m(t = 6.dp))
                cell.setOnClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); open(p, comp); a.toast(L.t("Abriendo ", "Opening ") + name.text) }
                cell.press(0.9f)
                val q = TvIcons.quick(a, p)
                Ops.main.post {
                    row.addView(cell); cell.popIn(0, 10f)
                    q?.label?.takeIf { it.isNotBlank() }?.let { name.text = it }
                    q?.icon?.let { big.setImageBitmap(it); small.visibility = View.INVISIBLE; box.background = null }
                }
                if (q?.icon != null) continue
                val info = try { TvIcons.get(a, p) } catch (_: Exception) { null }
                Ops.main.post {
                    info?.label?.takeIf { it.isNotBlank() }?.let { name.text = it }
                    info?.icon?.let { big.setImageBitmap(it); small.visibility = View.INVISIBLE; box.background = null }
                }
            }
            if (apps.isEmpty()) Ops.main.post { wrap.visibility = View.GONE }
        }.start()
        return wrap
    }

    private fun freeBytes(): Long = try {
        Adb.sh("df -k /data").lines().drop(1).firstOrNull()?.trim()?.split(Regex("\\s+"))?.getOrNull(3)?.toLongOrNull()?.times(1024) ?: -1
    } catch (_: Exception) { -1 }

    /** Limpiar la TV: borra el caché de todas las apps y cierra las que están en segundo plano */
    fun clean(a: MainActivity, root: android.view.ViewGroup) {
        val kill = a.checkRow(L.t("Cerrar también las apps abiertas en segundo plano", "Also close apps running in the background"), true)
        Dlg(a).title(L.t("Limpiar la TV", "Clean the TV"))
            .message(L.t("Borra los archivos temporales (caché) de todas las apps para que la TV vaya más rápida y tenga más espacio. No se borran tus cuentas ni tus apps.",
                "Deletes the temporary files (cache) of all apps so the TV is faster and has more space. Your accounts and apps are not deleted."))
            .add(kill, lp(MATCH, WRAP).m(t = 6.dp))
            .btn(L.t("Cancelar", "Cancel"), Pal.sub)
            .btn(L.t("Limpiar", "Clean")) {
                var before = -1L; var after = -1L
                Ops.run(a, L.t("Limpiando la TV", "Cleaning the TV"), {
                    before = freeBytes()
                    Adb.sh("pm trim-caches 999G")
                    if (kill.isChecked) Adb.sh("am kill-all")
                    Thread.sleep(800)
                    after = freeBytes()
                }) { err ->
                    if (err != null) { Snack.show(root, L.t("Error: ", "Error: ") + (err.message ?: "")); return@run }
                    val freed = if (before >= 0 && after >= 0) after - before else -1
                    Dlg(a).title(L.t("TV limpia", "TV cleaned"))
                        .message(if (freed > 0) L.t("Se liberaron ${fmtSize(freed)}.\nAhora tiene ${fmtSize(after)} libres.", "${fmtSize(freed)} freed.\nNow ${fmtSize(after)} free.")
                            else L.t("Listo. La TV ya estaba limpia" + (if (after > 0) " (${fmtSize(after)} libres)." else "."), "Done. The TV was already clean" + (if (after > 0) " (${fmtSize(after)} free)." else ".")))
                        .btn(L.t("Listo", "Done")).show()
                }
            }.show()
    }
}

@Suppress("unused") private fun LinearLayout.n() {}
