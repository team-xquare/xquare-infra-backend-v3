package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.infrastructure.proxmox.PlacementTestTls
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxProperties
import com.fasterxml.jackson.databind.ObjectMapper
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList

/** 루프백 HTTPS로 응답하는 모의 Proxmox. 등록하지 않은 경로는 501이다. */
class FakeProxmoxServer : AutoCloseable {
    data class Call(
        val method: String,
        val path: String,
        val params: Map<String, String>,
    ) {
        override fun toString() = "$method $path $params"
    }

    /** data가 null이면 `{"data":null}`이다. [drop]이면 처리한 뒤 응답 없이 연결을 끊는다. */
    data class Reply(
        val data: Any?,
        val status: Int = 200,
        val drop: Boolean = false,
    )

    val calls = CopyOnWriteArrayList<Call>()
    val writes get() = calls.filter { it.method != "GET" }
    val authorizations = CopyOnWriteArrayList<String?>()
    private val routes = mutableMapOf<String, (Call) -> Reply>()
    private val mapper = ObjectMapper()
    private val server =
        HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            httpsConfigurator = HttpsConfigurator(PlacementTestTls.context)
        }

    val properties
        get() = ProxmoxProperties("https://127.0.0.1:${server.address.port}", "fixture", "sample", PlacementTestTls.certificate)

    init {
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            val params = parse(exchange.requestURI.rawQuery.orEmpty()) + parse(body)
            val call = Call(exchange.requestMethod, exchange.requestURI.path.removePrefix("/api2/json/"), params)
            calls += call
            authorizations += exchange.requestHeaders.getFirst("Authorization")
            val reply = routes["${call.method} ${call.path}"]?.invoke(call) ?: Reply(null, 501)
            if (!reply.drop) {
                val bytes = mapper.writeValueAsBytes(mapOf("data" to reply.data))
                exchange.sendResponseHeaders(reply.status, bytes.size.toLong())
                exchange.responseBody.write(bytes)
            }
            exchange.close()
        }
        server.start()
    }

    fun on(
        method: String,
        path: String,
        handler: (Call) -> Reply,
    ) {
        routes["$method $path"] = handler
    }

    fun get(
        path: String,
        data: () -> Any?,
    ) = on("GET", path) { Reply(data()) }

    private fun parse(encoded: String): Map<String, String> =
        encoded.split('&').filter { it.isNotEmpty() }.associate {
            decode(it.substringBefore('=')) to decode(it.substringAfter('=', ""))
        }

    private fun decode(text: String) = URLDecoder.decode(text, Charsets.UTF_8)

    override fun close() = server.stop(0)
}
