package cn.aibandu.mcp

import fi.iki.elonen.NanoHTTPD
import java.io.DataInputStream
import java.net.Inet4Address
import java.security.MessageDigest
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext

internal class BanduMcpHttp(
    address: Inet4Address,
    port: Int,
    tls: SSLContext,
    private val credential: ()->String?,
    private val protocol: BanduMcpProtocol
) : NanoHTTPD(address.hostAddress,port) {
    private val host=address.hostAddress

    init {
        val versions=tls.supportedSSLParameters.protocols.filter { it=="TLSv1.2" || it=="TLSv1.3" }
        makeSecure(tls.serverSocketFactory,versions.toTypedArray())
        setAsyncRunner(BoundedRunner())
    }

    override fun serve(session: IHTTPSession): Response {
        val headers=session.headers
        if(headers["host"]!="$host:$listeningPort" || headers.containsKey("origin"))return reply(403)
        if(session.uri!="/mcp" || session.queryParameterString!=null)return reply(404)
        val token=credential()?:return reply(503)
        val expected="Bearer $token".toByteArray(Charsets.UTF_8)
        val provided=headers["authorization"]?.toByteArray(Charsets.UTF_8)?:byteArrayOf()
        if(!MessageDigest.isEqual(expected,provided))return reply(401).apply { addHeader("WWW-Authenticate","Bearer realm=\"Bandu\"") }
        if(session.method!=Method.POST)return reply(405).apply { addHeader("Allow","POST") }
        if(headers["content-type"]?.substringBefore(';')?.trim()?.equals("application/json",true)!=true)return reply(415)
        val size=headers["content-length"]?.toIntOrNull()
        if(size==null || size<1 || headers.containsKey("transfer-encoding"))return reply(400)
        if(size>65536)return reply(413)
        val data=ByteArray(size)
        try {
            DataInputStream(session.inputStream).readFully(data)
        } catch(_:java.io.IOException) {
            return reply(400)
        }
        val result=protocol.respond(String(data,Charsets.UTF_8),headers["mcp-protocol-version"])
        return reply(result.status,result.body?.toString().orEmpty())
    }

    private fun reply(code: Int,body: String=""): Response {
        val status=Response.Status.entries.firstOrNull { it.requestStatus==code }
            ?:Response.Status.INTERNAL_ERROR
        return newFixedLengthResponse(status,if(body.isEmpty())MIME_PLAINTEXT else "application/json; charset=utf-8",body).apply {
            addHeader("Cache-Control","no-store")
            closeConnection(true)
        }
    }

    private class BoundedRunner : AsyncRunner {
        private val executor=ThreadPoolExecutor(0,4,20,TimeUnit.SECONDS,SynchronousQueue()) { task ->
            Thread(task,"Bandu-MCP-request").apply { isDaemon=true }
        }
        private val active=mutableSetOf<ClientHandler>()

        @Synchronized override fun exec(client: ClientHandler) {
            active.add(client)
            try {
                executor.execute(client)
            } catch(_: RejectedExecutionException) {
                active.remove(client)
                client.close()
            }
        }

        @Synchronized override fun closed(client: ClientHandler) {
            active.remove(client)
        }

        @Synchronized override fun closeAll() {
            executor.shutdownNow()
            active.toList().forEach(ClientHandler::close)
            active.clear()
        }
    }
}
