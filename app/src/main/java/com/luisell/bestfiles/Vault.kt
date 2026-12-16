package com.luisell.bestfiles

import android.content.Context
import android.os.Build
import android.os.CancellationSignal
import android.text.InputType
import android.util.Base64
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Bóveda: carpeta secreta con PIN (y huella), oculta de la galería y de las búsquedas */
object Vault {
    const val NAME = ".BestFilesVault"
    private var privateRoot: File? = null
    fun init(c: Context) { privateRoot = File(c.filesDir, "vault") }

    /** Protección fuerte: la bóveda vive dentro del espacio privado de Best Files (ninguna otra app ni la PC por cable la ve) */
    val strong: Boolean get() = privateRoot != null && Prefs.sp.getBoolean("vaultStrong", false)
    private val shared: File get() = File(Storage.root, NAME)
    private val current: File get() = if (strong) privateRoot!! else shared
    val dir: File get() = current.apply { if (!exists()) { mkdirs(); File(this, ".nomedia").createNewFile() } }
    val path: String get() = current.absolutePath

    /** Cambia entre bóveda normal y protección fuerte, moviendo todo lo que hay */
    fun setStrong(a: MainActivity, on: Boolean, done: () -> Unit) = unlock(a) {
        val from = dir
        val to = (if (on) privateRoot else shared)?.apply { mkdirs(); File(this, ".nomedia").createNewFile() } ?: return@unlock
        val items = (from.listFiles() ?: emptyArray()).filter { it.name != ".nomedia" }
        Ops.run(a, L.t("Moviendo la bóveda", "Moving the vault"), { job -> Ops.move(items, to, job) }) { err ->
            if (err == null) Prefs.sp.edit().putBoolean("vaultStrong", on).apply()
            else a.toast(L.t("No se pudo mover todo: ", "Couldn't move everything: ") + (err.message ?: ""))
            done()
        }
    }

    /** La primera vez crea carpetas listas para documentos */
    private fun starterFolders() {
        if (Prefs.sp.getBoolean("vaultFolders", false)) return
        Prefs.sp.edit().putBoolean("vaultFolders", true).apply()
        if ((dir.listFiles() ?: emptyArray()).any { it.isDirectory }) return
        for (n in listOf(L.t("Documentos de identidad", "ID documents"), L.t("Recibos y facturas", "Receipts and bills"), L.t("Contratos", "Contracts"), L.t("Fotos privadas", "Private photos")))
            File(dir, n).mkdirs()
    }
    @Volatile var unlocked = false

    fun hasPin() = Prefs.sp.getString("vaultPin", null) != null
    var useFinger: Boolean
        get() = Prefs.sp.getBoolean("vaultFinger", true); set(v) = Prefs.sp.edit().putBoolean("vaultFinger", v).apply()

    private fun hash(pin: String, salt: ByteArray) = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 40000, 256)).encoded

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        Prefs.sp.edit().putString("vaultPin", Base64.encodeToString(salt, Base64.NO_WRAP) + ":" + Base64.encodeToString(hash(pin, salt), Base64.NO_WRAP)).apply()
    }

    fun check(pin: String): Boolean {
        val s = Prefs.sp.getString("vaultPin", null) ?: return false
        val (a, b) = s.split(':').let { it[0] to it[1] }
        return MessageDigest.isEqual(hash(pin, Base64.decode(a, Base64.NO_WRAP)), Base64.decode(b, Base64.NO_WRAP))
    }

    fun canFinger(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try { (c.getSystemService(android.hardware.biometrics.BiometricManager::class.java))?.canAuthenticate() == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS } catch (_: Exception) { false }
    }

    fun finger(a: android.app.Activity, ok: () -> Unit) {
        if (Build.VERSION.SDK_INT < 29) return
        try {
            val ex = a.mainExecutor
            android.hardware.biometrics.BiometricPrompt.Builder(a)
                .setTitle(L.t("Abrir la bóveda", "Open the vault"))
                .setNegativeButton(L.t("Usar PIN", "Use PIN"), ex) { _, _ -> }
                .build()
                .authenticate(CancellationSignal(), ex, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(r: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { ok() }
                })
        } catch (_: Exception) {}
    }

    private fun pinField(c: Context, hint: String) = c.inputField("", hint).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        textSize = 22f; gravity = android.view.Gravity.CENTER; letterSpacing = 0.3f
    }

    /** Pide el PIN (o lo crea la primera vez) y luego hace "then" */
    fun unlock(a: MainActivity, then: () -> Unit) {
        if (unlocked) { then(); return }
        if (!hasPin()) {
            val p1 = pinField(a, L.t("PIN nuevo (4 a 8 números)", "New PIN (4 to 8 digits)"))
            val p2 = pinField(a, L.t("Repite el PIN", "Repeat the PIN"))
            val d = Dlg(a).title(L.t("Crea el PIN de tu bóveda", "Create your vault PIN"))
                .message(L.t("Lo que guardes en la bóveda no aparece en la galería ni en las búsquedas. No olvides el PIN.",
                    "What you keep in the vault won't show in the gallery or searches. Don't forget the PIN."))
                .add(p1, lp(MATCH, WRAP).m(t = 8.dp)).add(p2, lp(MATCH, WRAP).m(t = 10.dp))
            d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
            d.btn(L.t("Crear", "Create"), close = false) {
                val p = p1.text.toString()
                if (p.length !in 4..8) { p1.error = L.t("De 4 a 8 números", "4 to 8 digits"); return@btn }
                if (p != p2.text.toString()) { p2.error = L.t("No coinciden", "They don't match"); return@btn }
                setPin(p); unlocked = true; d.dismiss(); then()
            }
            d.show(); p1.requestFocus()
            return
        }
        val p = pinField(a, "PIN")
        val d = Dlg(a).title(L.t("Bóveda", "Vault")).add(p, lp(MATCH, WRAP).m(t = 4.dp))
        val fingerOk = useFinger && canFinger(a)
        if (fingerOk) d.option("finger", L.t("Usar huella", "Use fingerprint")) { finger(a) { unlocked = true; then() } }
        d.btn(L.t("Cancelar", "Cancel"), Pal.sub)
        d.btn(L.t("Abrir", "Open"), close = false) {
            if (check(p.text.toString())) { unlocked = true; d.dismiss(); then() }
            else { p.error = L.t("PIN incorrecto", "Wrong PIN"); p.setText(""); p.animate().translationX(12f.dp).setDuration(60).withEndAction { p.animate().translationX(0f).setDuration(120).start() }.start() }
        }
        d.show(); p.requestFocus()
        if (fingerOk) p.postDelayed({ finger(a) { d.dismiss(); unlocked = true; then() } }, 350)
    }

    fun open(a: MainActivity) = if (GuestMode.block(a)) Unit else unlock(a) { starterFolders(); a.push(FilesScreen(a, Mode.Folder(dir, L.t("Bóveda", "Vault")))) }

    fun changePin(a: MainActivity) = unlock(a) {
        Prefs.sp.edit().remove("vaultPin").apply(); unlocked = false
        unlock(a) { a.toast(L.t("PIN cambiado", "PIN changed")) }
    }

    /** Mueve archivos a la bóveda */
    fun moveIn(a: MainActivity, files: List<File>, done: (Throwable?) -> Unit) = unlock(a) {
        var old: List<File> = emptyList()
        Ops.run(a, L.t("Guardando en la bóveda", "Moving to vault"), { job -> old = Ops.filePaths(files); Ops.move(files, dir, job) }) { err -> Ops.scan(a, old); done(err) }
    }
}
