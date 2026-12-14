package com.luisell.bestfiles

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import okio.BufferedSink
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit

/** Conexión nueva de Android 11+ ("Depuración inalámbrica" con código de emparejamiento) */
class TlsManager(c: Context) : AbsAdbConnectionManager() {
    private val key: PrivateKey
    private val cert: Certificate

    init {
        api = Build.VERSION.SDK_INT
        setTimeout(12, TimeUnit.SECONDS)
        val kf = File(c.filesDir, "tls.key"); val cf = File(c.filesDir, "tls.crt")
        if (!kf.exists() || !cf.exists()) {
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val name = X500Name("CN=BestFiles")
            val now = System.currentTimeMillis()
            val b = JcaX509v3CertificateBuilder(name, BigInteger.valueOf(now), Date(now - 86_400_000L), Date(now + 30L * 365 * 86_400_000L), name, kp.public)
            val crt = JcaX509CertificateConverter().getCertificate(b.build(JcaContentSignerBuilder("SHA256withRSA").build(kp.private)))
            kf.writeBytes(kp.private.encoded); cf.writeBytes(crt.encoded)
        }
        key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
        cert = CertificateFactory.getInstance("X.509").generateCertificate(cf.inputStream())
    }

    override fun getPrivateKey() = key
    override fun getCertificate() = cert
    override fun getDeviceName() = "BestFiles"
}

/** Hace que la conexión nueva funcione con todas las herramientas de TV que ya existen */
class TlsDadb(private val m: TlsManager) : dadb.Dadb {
    override fun open(destination: String): dadb.AdbStream {
        val s = m.openStream(destination)
        val src = s.openInputStream().source().buffer()
        val snk = s.openOutputStream().sink().buffer()
        return object : dadb.AdbStream {
            override val source: BufferedSource get() = src
            override val sink: BufferedSink get() = snk
            override fun close() { try { s.close() } catch (_: Exception) {} }
        }
    }
    override fun supportsFeature(feature: String) = feature == "shell_v2" || feature == "cmd"
    override fun close() { try { m.close() } catch (_: Exception) {} }
}
