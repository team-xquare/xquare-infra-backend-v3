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
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private object FakeProxmox {
    var taskStatuses = ArrayDeque<String>()
    var statusRequests = 0
    var config = "{}"
    var interfaces = "[]"
    val updates = mutableListOf<String>()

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
    fun `삭제 작업이 실패하면 예외를 던진다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(FAILED))

        assertFailsWith<ProxmoxException> { adapter.deleteContainer(100) }
    }

    @Test
    fun `스펙 수정은 바꾸는 값만 보낸다`() {
        adapter.updateContainerSpec(100, cpu = null, memory = ContainerMemory.GB_2, swap = null)

        assertEquals(listOf("""{"memory":2048}"""), FakeProxmox.updates)
    }

    @Test
    fun `IP 추가는 비어 있는 가장 작은 net 번호를 쓴다`() {
        FakeProxmox.config = """{"net0":"name=eth0","net2":"name=eth2"}"""

        adapter.addContainerIp(100)

        assertEquals(listOf("""{"net1":"name=eth1,bridge=vmbr0,ip=dhcp"}"""), FakeProxmox.updates)
    }

    @Test
    fun `net 번호가 모두 차 있으면 IP 를 추가하지 않는다`() {
        FakeProxmox.config = (0 until 32).joinToString(",", "{", "}") { """"net$it":"name=eth$it"""" }

        assertFailsWith<ProxmoxException.NetworkLimitExceeded> { adapter.addContainerIp(100) }
        assertEquals(emptyList(), FakeProxmox.updates)
    }

    @Test
    fun `eth0 의 IPv4 주소를 돌려준다`() {
        FakeProxmox.interfaces =
            """[{"name":"lo","ip-addresses":[{"ip-address":"127.0.0.1","ip-address-type":"inet"}]},
            {"name":"eth0","ip-addresses":[{"ip-address":"fe80::1","ip-address-type":"inet6"},
            {"ip-address":"10.0.0.5","ip-address-type":"inet"}]}]"""

        assertEquals("10.0.0.5", adapter.getContainerIp(100))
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
