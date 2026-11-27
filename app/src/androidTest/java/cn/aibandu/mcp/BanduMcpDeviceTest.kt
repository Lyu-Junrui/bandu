package cn.aibandu.mcp

import android.test.InstrumentationTestCase
import cn.aibandu.data.Store
import cn.aibandu.data.obj
import cn.aibandu.notes.NoteContent
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

@Suppress("DEPRECATION")
class BanduMcpDeviceTest : InstrumentationTestCase() {
    fun testAndroidHttpsMcpRoundTrip() {
        val store=Store.get(instrumentation.targetContext)
        val bookId="book:mcp-test-${UUID.randomUUID()}"
        val address=InetAddress.getByName("127.0.0.1") as Inet4Address
        val ca=HeldCertificate.Builder().ecdsa256().certificateAuthority(0).commonName("MCP device test").build()
        val clientTls=HandshakeCertificates.Builder().addTrustedCertificate(ca.certificate).build()
        val token=UUID.randomUUID().toString()
        val server=BanduMcpHttp(address,0,BanduMcpIdentity.serverTls(ca,address),{token},BanduMcpProtocol(BanduMcpTools(store)::call))
        try {
            store.update(bookId) { book ->
                book.put("id",bookId).put("title","协议测试书")
                    .put("position",obj("segment" to "s0","offset" to 0))
                    .put("segments",JSONArray().put(obj("id" to "s0","text" to "可以从笔记跳回这一段原文。")))
                    .put("chapters",JSONArray().put(obj("id" to "c0","title" to "第一章","start" to 0,"end" to 1)))
                    .put("notes",JSONArray())
            }
            server.start(3000,true)
            val endpoint=URL("https://127.0.0.1:${server.listeningPort}/mcp")
            fun post(method: String,params: JSONObject=JSONObject(),key: String=token,origin: String?=null): Pair<Int,JSONObject?> {
                val conn=endpoint.openConnection() as HttpsURLConnection
                try {
                    conn.sslSocketFactory=clientTls.sslSocketFactory()
                    conn.requestMethod="POST"
                    conn.connectTimeout=3000
                    conn.readTimeout=5000
                    conn.doOutput=true
                    conn.setRequestProperty("Content-Type","application/json")
                    conn.setRequestProperty("Accept","application/json, text/event-stream")
                    conn.setRequestProperty("Authorization","Bearer $key")
                    origin?.let { conn.setRequestProperty("Origin",it) }
                    val bytes=obj("jsonrpc" to "2.0","id" to 1,"method" to method,"params" to params)
                        .toString().toByteArray(Charsets.UTF_8)
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.outputStream.use { it.write(bytes) }
                    val status=conn.responseCode
                    val body=if(status==200)JSONObject(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }) else null
                    return status to body
                } finally { conn.disconnect() }
            }
            val init=obj("protocolVersion" to "2025-11-25")
            assertEquals(401,post("initialize",init,key="invalid").first)
            assertEquals(403,post("initialize",init,origin="https://unpaired.invalid").first)
            assertEquals("2025-11-25",post("initialize",init).second!!.getJSONObject("result").getString("protocolVersion"))
            val listed=post("tools/list").second!!.getJSONObject("result").getJSONArray("tools")
            assertEquals(7,listed.length())

            fun call(name: String,args: JSONObject)=post("tools/call",obj("name" to name,"arguments" to args))
                .second!!.getJSONObject("result")
            fun result(value: JSONObject)=JSONObject(value.getJSONArray("content").getJSONObject(0).getString("text"))
            val planned=obj("book_id" to bookId,"chapter_id" to "c0")
            val reading=result(call("read_book_content",planned))
            assertEquals("可以从笔记跳回这一段原文。",reading.getJSONArray("segments").getJSONObject(0).getString("text"))
            val note=obj("book_id" to bookId,"request_id" to "same-call","title" to "测试笔记","markdown" to "出处 [[s0|跳回这一段原文]]")
            val saved=result(call("save_reading_note",note))
            val retry=result(call("save_reading_note",note))
            assertEquals(saved.getString("note_id"),retry.getString("note_id"))
            assertTrue(retry.getBoolean("already_saved"))
            note.put("request_id","invented-quote").put("markdown","[[s0|没有写在书里的句子]]")
            assertTrue(call("save_reading_note",note).getBoolean("isError"))
            val book=store.read(bookId)
            val notes=book.getJSONArray("notes")
            assertEquals(1,notes.length())
            assertEquals("跳回这一段原文",NoteContent.of(book,notes.getJSONObject(0))!!
                .citations!!.getJSONObject(0).getString("quote"))
        } finally {
            server.stop()
            store.delete(bookId)
        }
    }
}
