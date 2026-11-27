package cn.aibandu

import android.content.Context
import cn.aibandu.data.obj
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.*

/** Test-only TLS endpoint; trust is limited to this fixture's self-signed certificate. */
class SpeechHttpsFixture(context:Context):AutoCloseable {
    data class Call(val path:String,val authorization:String,val body:String)
    val calls=CopyOnWriteArrayList<Call>()
    @Volatile var delay=0L
    @Volatile var reject=false
    @Volatile var chatReply:String?=null
    @Volatile var chatDelay=0L
    @Volatile var dripDelay=0L
    private val pool=Executors.newCachedThreadPool()
    private val oldFactory=HttpsURLConnection.getDefaultSSLSocketFactory()
    private val server:SSLServerSocket
    val endpoint:String get()="https://localhost:${server.localPort}/synthesis"
    init {
        val keys=KeyStore.getInstance("PKCS12")
        context.assets.open("tts-fixture.p12").use{keys.load(it,"fixture-pass".toCharArray())}
        val km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply{init(keys,"fixture-pass".toCharArray())}
        val trust=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply{init(keys)}
        val ssl=SSLContext.getInstance("TLS").apply{init(km.keyManagers,trust.trustManagers,null)}
        HttpsURLConnection.setDefaultSSLSocketFactory(ssl.socketFactory)
        server=ssl.serverSocketFactory.createServerSocket(0) as SSLServerSocket
        pool.execute{while(!server.isClosed){try{val client=server.accept();pool.execute{handle(client)}}catch(_:Exception){}}}
    }
    private fun handle(socket:Socket) {
        try{socket.use{s->
            val input=s.getInputStream().buffered()
            fun line():String {val bytes=ByteArrayOutputStream();while(true){val b=input.read();if(b<0 || b==10)break;if(b!=13)bytes.write(b)};return bytes.toString("UTF-8")}
            val first=line();val path=first.split(" ")[1];var auth="";var length=0
            while(true){val line=line();if(line.isEmpty())break
                if(line.startsWith("Authorization:",true))auth=line.substringAfter(':').trim()
                if(line.startsWith("Content-Length:",true))length=line.substringAfter(':').trim().toInt()
            }
            val body=ByteArray(length);var read=0;while(read<length){val n=input.read(body,read,length-read);if(n<0)break;read+=n}
            calls.add(Call(path,auth,String(body,0,read,Charsets.UTF_8)))
            if(path=="/synthesis" && delay>0)Thread.sleep(delay)
            val chat=path.endsWith("/chat/completions") && chatReply!=null
            if(chat && chatDelay>0)Thread.sleep(chatDelay)
            val bytes=if(path=="/audio.wav")wave()else if(reject)"{}".toByteArray()else if(chat)
                obj("choices" to org.json.JSONArray().put(obj("message" to obj("content" to chatReply),"finish_reason" to "stop"))).toString().toByteArray()
                else obj("output" to obj("audio" to obj("url" to "https://localhost:${server.localPort}/audio.wav"))).toString().toByteArray()
            val status=if(reject && (path=="/synthesis" || chat))401 else 200
            val header="HTTP/1.1 $status OK\r\nContent-Type: ${if(path=="/audio.wav")"audio/wav" else "application/json"}\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            val output=s.getOutputStream();output.write(header.toByteArray())
            if(path=="/synthesis" && dripDelay>0){for(b in bytes){output.write(b.toInt());output.flush();Thread.sleep(dripDelay)}}else output.write(bytes)
            output.flush()
        }}catch(_:Exception){}
    }
    private fun wave():ByteArray {
        val out=ByteArrayOutputStream();val samples=24000*4
        fun word(n:Int){out.write(n and 255);out.write((n ushr 8) and 255)}
        fun integer(n:Int){word(n);word(n ushr 16)}
        out.write("RIFF".toByteArray());integer(36+samples*2);out.write("WAVEfmt ".toByteArray());integer(16);word(1);word(1);integer(24000);integer(48000);word(2);word(16);out.write("data".toByteArray());integer(samples*2)
        for(i in 0 until samples)word((kotlin.math.sin(i*2*Math.PI*220/24000)*800).toInt())
        return out.toByteArray()
    }
    override fun close(){server.close();pool.shutdownNow();HttpsURLConnection.setDefaultSSLSocketFactory(oldFactory)}
}
