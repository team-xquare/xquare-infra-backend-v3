package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.domain.container.ContainerOs
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.container.ContainerStorage
import app.xquare.xquareinfra.domain.container.ContainerSwap
import app.xquare.xquareinfra.infrastructure.proxmox.TestProxmoxServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.io.ClassPathResource
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.InetSocketAddress
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private object FakeProxmox {
    var taskStatuses = ArrayDeque<String>()
    var statusRequests = 0
    var config = "{}"
    var interfaces = "[]"
    val updates = mutableListOf<String>()
    val creates = mutableListOf<String>()

    val url: String by lazy { start() }

    private fun start(): String {
        val keyStore =
            KeyStore.getInstance("PKCS12").apply {
                ClassPathResource("proxmox/test-server.p12").inputStream.use { load(it, "changeit".toCharArray()) }
            }
        val keyManagerFactory =
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, "changeit".toCharArray()) }
        val sslContext = SSLContext.getInstance("TLS").apply { init(keyManagerFactory.keyManagers, null, null) }

        val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.httpsConfigurator = HttpsConfigurator(sslContext)
        server.createContext("/api2/json") { exchange ->
            val path = exchange.requestURI.path.removePrefix("/api2/json")
            if (exchange.requestMethod == "PUT") {
                updates += exchange.requestBody.readBytes().decodeToString()
            }
            if (exchange.requestMethod == "POST") {
                creates += exchange.requestBody.readBytes().decodeToString()
            }
            val data =
                when {
                    exchange.requestMethod == "PUT" -> "null"
                    path.endsWith("/config") -> config
                    path.endsWith("/interfaces") -> interfaces
                    path.endsWith("/status") -> {
                        statusRequests++
                        if (taskStatuses.size > 1) taskStatuses.removeFirst() else taskStatuses.first()
                    }
                    path == "/cluster/resources" && exchange.requestURI.query == "type=node" ->
                        """[{"node":"pve1","status":"online","mem":1,"maxmem":10}]"""
                    path == "/cluster/resources" -> """[{"vmid":100,"node":"pve1","type":"lxc"}]"""
                    path == "/cluster/nextid" -> "100"
                    else -> "\"UPID:pve1:0001:0002:0003:vzcreate:100:test@pve!test:\""
                }
            val body = """{"data":$data}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        return "https://localhost:${server.address.port}"
    }
}

private const val RUNNING = """{"status":"running"}"""
private const val OK = """{"status":"stopped","exitstatus":"OK"}"""
private const val WARNINGS = """{"status":"stopped","exitstatus":"WARNINGS: 1"}"""
private const val FAILED = """{"status":"stopped","exitstatus":"unable to create CT 100"}"""

@SpringBootTest
@ActiveProfiles("test")
class ProxmoxContainerAdapterTest {
    @Autowired
    lateinit var adapter: ProxmoxContainerAdapter

    private val spec =
        ContainerSpec(
            os = ContainerOs.DEBIAN_12,
            cpu = ContainerCpu.CORE_1,
            memory = ContainerMemory.MB_512,
            swap = ContainerSwap.NONE,
            storage = ContainerStorage.GB_10,
        )

    @BeforeTest
    fun reset() {
        FakeProxmox.statusRequests = 0
        FakeProxmox.config = "{}"
        FakeProxmox.updates.clear()
        FakeProxmox.creates.clear()
    }

    private fun create() = adapter.createContainer(1, "app", spec, "ssh-ed25519 AAAA")

    @Test
    fun `생성 작업이 끝날 때까지 기다린 뒤 vmid 를 반환한다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(RUNNING, RUNNING, OK))

        assertEquals(100, create())
        assertEquals(3, FakeProxmox.statusRequests)
    }

    @Test
    fun `경고로 끝난 생성 작업은 성공이다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(WARNINGS))

        assertEquals(100, create())
    }

    @Test
    fun `생성 작업이 실패하면 예외를 던진다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(FAILED))

        assertFailsWith<ProxmoxException> { create() }
    }

    @Test
    fun `생성 작업이 제한 시간 안에 끝나지 않으면 예외를 던진다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(RUNNING))

        assertFailsWith<ProxmoxException> { create() }
    }

    @Test
    fun `사용 중인 IP 를 건너뛰고 고정 IP 를 붙인다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(OK))
        FakeProxmox.config = """{"net0":"name=eth0,bridge=vmbr0,ip=192.0.2.100/24,gw=192.0.2.1"}"""

        create()

        assertContains(FakeProxmox.creates.single(), "ip=192.0.2.101/24,gw=192.0.2.1")
    }

    @Test
    fun `남은 IP 가 없으면 예외를 던진다`() {
        FakeProxmox.config =
            """{"net0":"name=eth0,ip=192.0.2.100/24","net1":"name=eth1,ip=192.0.2.101/24","net2":"name=eth2,ip=192.0.2.102/24"}"""

        assertFailsWith<ProxmoxException.NoAvailableIp> { create() }
        assertEquals(0, FakeProxmox.creates.size)
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("proxmox.url") { FakeProxmox.url }
            registry.add("proxmox.ca-cert") { TestProxmoxServer.caCert }
            registry.add("proxmox.task-poll-interval-millis") { "10" }
            registry.add("proxmox.task-timeout-millis") { "500" }
        }
    }
}
