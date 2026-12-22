package app.xquare.xquareinfra.adapters.outbound.nginxProxyManager

import com.sun.net.httpserver.HttpServer
import feign.FeignException
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.InetSocketAddress
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private object FakeNginxProxyManager {
    var deleteStatus = 200
    var createdHost = ""

    val url: String by lazy { start() }

    private fun start(): String {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api") { exchange ->
            val request = exchange.requestBody.readBytes().decodeToString()
            val (status, body) =
                when {
                    exchange.requestURI.path == "/api/tokens" -> 200 to """{"token":"t"}"""
                    exchange.requestMethod == "DELETE" -> deleteStatus to "true"
                    else -> {
                        createdHost = request
                        201 to """{"id":7}"""
                    }
                }
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        return "http://localhost:${server.address.port}"
    }
}

@SpringBootTest
@ActiveProfiles("test")
class NginxProxyManagerDomainAdapterTest {
    @Autowired
    lateinit var adapter: NginxProxyManagerDomainAdapter

    @BeforeTest
    fun reset() {
        FakeNginxProxyManager.deleteStatus = 200
    }

    @Test
    fun `기본 도메인을 붙여 프록시 호스트를 만든다`() {
        assertEquals(7, adapter.connectDomain("app", "10.0.0.5", 3000))

        val request = FakeNginxProxyManager.createdHost
        assert(""""domain_names":["app.test.local"]""" in request) { request }
        assert(""""forward_host":"10.0.0.5"""" in request) { request }
        assert(""""forward_port":3000""" in request) { request }
    }

    @Test
    fun `이미 지워진 프록시 호스트의 해제는 성공으로 처리한다`() {
        FakeNginxProxyManager.deleteStatus = 404

        adapter.disconnectDomain(7)
    }

    @Test
    fun `그 밖의 해제 실패는 예외를 던진다`() {
        FakeNginxProxyManager.deleteStatus = 500

        assertFailsWith<FeignException> { adapter.disconnectDomain(7) }
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("nginx-proxy-manager.url") { FakeNginxProxyManager.url }
        }
    }
}
