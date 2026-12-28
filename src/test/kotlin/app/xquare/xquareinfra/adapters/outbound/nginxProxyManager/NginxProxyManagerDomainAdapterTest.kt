package app.xquare.xquareinfra.adapters.outbound.nginxProxyManager

import app.xquare.xquareinfra.application.container.ContainerException
import app.xquare.xquareinfra.infrastructure.nginxProxyManager.NginxProxyManagerClient
import app.xquare.xquareinfra.infrastructure.nginxProxyManager.NginxProxyManagerProperties
import com.sun.net.httpserver.HttpServer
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
    var createStatus = 201
    var tokenStatus = 200

    val url: String by lazy { start() }

    private fun start(): String {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api") { exchange ->
            val request = exchange.requestBody.readBytes().decodeToString()
            val (status, body) =
                when {
                    exchange.requestURI.path == "/api/tokens" -> tokenStatus to """{"token":"t"}"""
                    exchange.requestMethod == "GET" -> 200 to """[{"id":5,"domain_names":["app.test.local"]}]"""
                    exchange.requestMethod == "DELETE" -> deleteStatus to "true"
                    else -> {
                        createdHost = request
                        createStatus to if (createStatus == 201) """{"id":7}""" else """{"error":{"message":"app.test.local is already in use"}}"""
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

    @Autowired
    lateinit var client: NginxProxyManagerClient

    @BeforeTest
    fun reset() {
        FakeNginxProxyManager.deleteStatus = 200
        FakeNginxProxyManager.createStatus = 201
        FakeNginxProxyManager.tokenStatus = 200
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

        assertFailsWith<ContainerException.DomainError> { adapter.disconnectDomain(7) }
    }

    @Test
    fun `토큰 발급이 404 면 해제를 성공으로 보지 않는다`() {
        FakeNginxProxyManager.tokenStatus = 404

        assertFailsWith<ContainerException.DomainError> { adapter.disconnectDomain(7) }
    }

    @Test
    fun `이미 쓰는 도메인이면 DomainAlreadyExists 를 던진다`() {
        FakeNginxProxyManager.createStatus = 400

        assertFailsWith<ContainerException.DomainAlreadyExists> { adapter.connectDomain("app", "10.0.0.5", 3000) }
    }

    @Test
    fun `도메인 이름으로 프록시 호스트를 찾는다`() {
        assertEquals(5, adapter.findProxyHostId("app"))
        assertEquals(null, adapter.findProxyHostId("other"))
    }

    @Test
    fun `인증서가 설정되지 않으면 연결하지 않는다`() {
        val unconfigured =
            NginxProxyManagerDomainAdapter(
                client,
                NginxProxyManagerProperties(url = "", identity = "a", secret = "b", baseDomain = "test.local"),
            )

        assertFailsWith<ContainerException.DomainUnavailable> { unconfigured.connectDomain("app", "10.0.0.5", 3000) }
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("nginx-proxy-manager.url") { FakeNginxProxyManager.url }
        }
    }
}
