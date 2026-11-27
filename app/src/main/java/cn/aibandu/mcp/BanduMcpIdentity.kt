package cn.aibandu.mcp

import android.content.Context
import android.util.AtomicFile
import cn.aibandu.data.KeyVault
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.io.File
import java.net.Inet4Address
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext

internal object BanduMcpIdentity {
    private val passwordPattern=Regex("[A-Za-z0-9._~+/-]{8,128}")

    private fun preferences(context: Context)=context.getSharedPreferences("bandu_mcp",Context.MODE_PRIVATE)
    fun hasPassword(context: Context): Boolean = preferences(context).contains("password")
    fun isValidPassword(value: String): Boolean = passwordPattern.matches(value)

    fun password(context: Context): String? {
        val encrypted=preferences(context).getString("password",null)?:return null
        return runCatching { KeyVault.decrypt(encrypted) }.getOrNull()
    }

    fun savePassword(context: Context,value: String) {
        require(isValidPassword(value))
        preferences(context).edit().putString("password",KeyVault.encrypt(value)).remove("token").apply()
    }

    fun fingerprint(ca: HeldCertificate): String =
        MessageDigest.getInstance("SHA-256").digest(ca.certificate.encoded).joinToString("") { "%02x".format(it) }

    @Synchronized fun authority(context: Context): HeldCertificate {
        val file=AtomicFile(File(context.noBackupFilesDir,"bandu-mcp-identity.pem"))
        val existing=try {
            HeldCertificate.decode(file.readFully().toString(Charsets.UTF_8))
        } catch(_:java.io.FileNotFoundException) {
            null
        }
        val now=System.currentTimeMillis()
        if(existing!=null && existing.certificate.notAfter.time>now+TimeUnit.DAYS.toMillis(2))return existing
        val ca=HeldCertificate.Builder().ecdsa256().certificateAuthority(0)
            .commonName("Bandu MCP pairing authority")
            .validityInterval(now-TimeUnit.DAYS.toMillis(1),now+TimeUnit.DAYS.toMillis(1825)).build()
        val out=file.startWrite()
        try {
            out.write((ca.certificatePem()+ca.privateKeyPkcs8Pem()).toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch(e: Exception) {
            file.failWrite(out)
            throw e
        }
        return ca
    }

    fun serverTls(ca: HeldCertificate,address: Inet4Address): SSLContext {
        val now=System.currentTimeMillis()
        val leaf=HeldCertificate.Builder().ecdsa256().commonName("Bandu MCP")
            .validityInterval(now-TimeUnit.DAYS.toMillis(1),minOf(now+TimeUnit.DAYS.toMillis(90),ca.certificate.notAfter.time))
            .addSubjectAlternativeName(checkNotNull(address.hostAddress))
            .signedBy(ca).build()
        return HandshakeCertificates.Builder().heldCertificate(leaf,ca.certificate).build().sslContext()
    }
}
