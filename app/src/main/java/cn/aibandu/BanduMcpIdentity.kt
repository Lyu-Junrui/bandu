package cn.aibandu

import android.content.Context
import android.util.AtomicFile
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.io.File
import java.net.Inet4Address
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext

internal object BanduMcpIdentity {
    const val CERTIFICATE_FILE="bandu-mcp-ca.pem"
    private val random=SecureRandom()

    @Synchronized fun token(context: Context): String {
        return context.getSharedPreferences("bandu_mcp",Context.MODE_PRIVATE).getString("token",null)?:rotate(context)
    }

    @Synchronized fun rotate(context: Context): String {
        val bytes=ByteArray(32).also(random::nextBytes)
        val token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        context.getSharedPreferences("bandu_mcp",Context.MODE_PRIVATE).edit().putString("token",token).apply()
        return token
    }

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
