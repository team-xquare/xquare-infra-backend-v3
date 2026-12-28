package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.application.container.ContainerException
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerTask
import app.xquare.xquareinfra.application.container.ports.outbound.RemoteContainerState
import app.xquare.xquareinfra.domain.container.ContainerAllocation
import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.domain.container.ContainerOs
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.container.ContainerStorage
import app.xquare.xquareinfra.domain.container.ContainerSwap
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxClient
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxProperties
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
import kotlin.test.assertTrue

private object FakeProxmox {
    var taskStatuses = ArrayDeque<String>()
    var statusRequests = 0
    var statusFailures = 0
    var createStatus = 200
    var nodes = ""
    var vms = ""
    var config = ""
    var templates = mapOf<String, String>()
    var takenVmids = setOf<Int>()
    val updates = mutableListOf<String>()
    val creates = mutableListOf<String>()
    val deletes = mutableListOf<String>()

    val url: String by lazy { start() }

    fun reset() {
        statusRequests = 0
        statusFailures = 0
        createStatus = 200
        nodes = """[{"node":"pve1","status":"online","mem":1,"maxmem":10}]"""
        vms = """[{"vmid":100,"node":"pve1","type":"lxc"}]"""
        config = "{}"
        templates = mapOf("pve1" to TEMPLATES, "pve2" to TEMPLATES, "pve3" to TEMPLATES)
        takenVmids = emptySet()
        creates.clear()
        updates.clear()
        deletes.clear()
    }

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
            val query = exchange.requestURI.query.orEmpty()
            var status = 200
            val data =
                when {
                    exchange.requestMethod == "POST" -> {
                        creates += exchange.requestBody.readBytes().decodeToString()
                        status = createStatus
                        "\"UPID:pve1:0001:0002:0003:vzcreate:101:test@pve!test:\""
                    }
                    exchange.requestMethod == "PUT" -> {
                        updates += exchange.requestBody.readBytes().decodeToString()
                        "null"
                    }
                    exchange.requestMethod == "DELETE" -> {
                        deletes += exchange.requestURI.toString()
                        "\"UPID:pve1:0001:0002:0003:vzdestroy:100:test@pve!test:\""
                    }
                    path.endsWith("/config") -> config
                    path.endsWith("/content") -> templates[path.split("/")[2]] ?: "[]"
                    path.endsWith("/status") -> {
                        statusRequests++
                        if (statusFailures > 0) {
                            statusFailures--
                            status = 500
                            "null"
                        } else {
                            if (taskStatuses.size > 1) taskStatuses.removeFirst() else taskStatuses.first()
                        }
                    }
                    path == "/cluster/resources" && query == "type=node" -> nodes
                    path == "/cluster/resources" -> vms
                    path == "/cluster/nextid" && query.isEmpty() -> "101"
                    path == "/cluster/nextid" -> {
                        if (query.removePrefix("vmid=").toInt() in takenVmids) status = 400
                        "\"101\""
                    }
                    else -> "null"
                }
            val body = """{"data":$data}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, body.size.toLong())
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

private const val TEMPLATES =
    """[{"volid":"local:vztmpl/debian-12-standard_12.7-1_amd64.tar.zst"}]"""

@SpringBootTest
@ActiveProfiles("test")
class ProxmoxContainerAdapterTest {
    @Autowired
    lateinit var adapter: ProxmoxContainerAdapter

    @Autowired
    lateinit var proxmoxClient: ProxmoxClient

    private val spec =
        ContainerSpec(
            os = ContainerOs.DEBIAN_12,
            cpu = ContainerCpu.CORE_1,
            memory = ContainerMemory.MB_512,
            swap = ContainerSwap.NONE,
            storage = ContainerStorage.GB_10,
        )

    @BeforeTest
    fun reset() = FakeProxmox.reset()

    private fun start(reserved: List<ContainerAllocation> = emptyList()): ContainerTask =
        adapter.createContainer(adapter.allocate(reserved), "cid-abc", 1, "app", spec, "ssh-ed25519 AAAA")

    private fun create() = adapter.awaitCreation(start())

    @Test
    fun `생성 요청에 VMID, 고정 IP, 방화벽, 태그를 담는다`() {
        start()

        val body = FakeProxmox.creates.single()
        assertContains(body, "\"vmid\":101")
        assertContains(body, "ip=192.0.2.100/24,gw=192.0.2.1,firewall=1")
        assertContains(body, "xquare;team-1;cid-abc")
    }

    @Test
    fun `Proxmox 와 DB 에서 사용 중인 IP 와 VMID 를 건너뛴다`() {
        FakeProxmox.config = """{"net0":"name=eth0,bridge=vmbr0,ip=192.0.2.100/24,gw=192.0.2.1"}"""

        val allocation = adapter.allocate(listOf(ContainerAllocation(vmid = 101, ipAddress = "192.0.2.101")))

        assertEquals(ContainerAllocation(vmid = 102, ipAddress = "192.0.2.102"), allocation)
    }

    @Test
    fun `남은 IP 가 없으면 예외를 던진다`() {
        FakeProxmox.config =
            """{"net0":"name=eth0,ip=192.0.2.100/24","net1":"name=eth1,ip=192.0.2.101/24","net2":"name=eth2,ip=192.0.2.102/24"}"""

        assertFailsWith<ContainerException.NoAvailableIp> { adapter.allocate(emptyList()) }
    }

    @Test
    fun `템플릿이 있는 온라인 노드 중 가장 한가한 곳에 만든다`() {
        FakeProxmox.nodes =
            """[{"node":"pve1","status":"online","mem":5,"maxmem":10},{"node":"pve2","status":"online","mem":1,"maxmem":10},""" +
            """{"node":"pve3","status":"offline","mem":null,"maxmem":null}]"""

        assertEquals("pve2", start().node)

        FakeProxmox.templates = mapOf("pve1" to TEMPLATES)

        assertEquals("pve1", start().node)
    }

    @Test
    fun `템플릿이 있는 노드가 없으면 예외를 던진다`() {
        FakeProxmox.templates = emptyMap()

        assertFailsWith<ContainerException.NoAvailableNode> { start() }
        assertTrue(FakeProxmox.creates.isEmpty())
    }

    @Test
    fun `Proxmox 가 생성 요청을 거절하면 ProxmoxError 를 던진다`() {
        FakeProxmox.createStatus = 500

        assertFailsWith<ContainerException.ProxmoxError> { start() }
    }

    @Test
    fun `생성 작업이 끝날 때까지 기다린다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(RUNNING, RUNNING, OK))

        create()

        assertEquals(3, FakeProxmox.statusRequests)
    }

    @Test
    fun `상태 조회가 잠깐 실패해도 계속 기다린다`() {
        FakeProxmox.statusFailures = 1
        FakeProxmox.taskStatuses = ArrayDeque(listOf(OK))

        create()

        assertEquals(2, FakeProxmox.statusRequests)
    }

    @Test
    fun `경고로 끝난 생성 작업은 성공이다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(WARNINGS))

        create()
    }

    @Test
    fun `생성 작업이 실패하면 TaskFailed 를 던진다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(FAILED))

        assertFailsWith<ContainerException.TaskFailed> { create() }
    }

    @Test
    fun `생성 작업이 제한 시간 안에 끝나지 않으면 TaskTimedOut 을 던진다`() {
        FakeProxmox.taskStatuses = ArrayDeque(listOf(RUNNING))

        assertFailsWith<ContainerException.TaskTimedOut> { create() }
    }

    @Test
    fun `태그가 일치하는 컨테이너만 있는 것으로 본다`() {
        FakeProxmox.config = """{"tags":"cid-abc;team-1;xquare"}"""
        assertEquals(RemoteContainerState.PRESENT, adapter.inspect(100, "cid-abc"))
        assertEquals(RemoteContainerState.ABSENT, adapter.inspect(100, "cid-other"))

        FakeProxmox.config = """{"lock":"create"}"""
        assertEquals(RemoteContainerState.BUSY, adapter.inspect(100, "cid-abc"))
    }

    @Test
    fun `목록에 없어도 VMID 가 사용 중이면 없는 것으로 보지 않는다`() {
        assertEquals(RemoteContainerState.ABSENT, adapter.inspect(200, "cid-abc"))

        FakeProxmox.takenVmids = setOf(200)

        assertEquals(RemoteContainerState.BUSY, adapter.inspect(200, "cid-abc"))
    }

    @Test
    fun `태그가 일치하는 컨테이너를 purge, force 로 삭제한다`() {
        FakeProxmox.config = """{"tags":"cid-abc;team-1;xquare"}"""
        FakeProxmox.taskStatuses = ArrayDeque(listOf(OK))

        adapter.deleteContainer(100, "cid-abc")

        assertContains(FakeProxmox.deletes.single(), "/nodes/pve1/lxc/100?purge=1&force=1")
    }

    @Test
    fun `VMID 가 다른 컨테이너에 재사용됐으면 삭제하지 않는다`() {
        FakeProxmox.config = """{"tags":"cid-other;team-2;xquare"}"""

        adapter.deleteContainer(100, "cid-abc")

        assertTrue(FakeProxmox.deletes.isEmpty())
    }

    @Test
    fun `조회되지 않지만 사용 중인 VMID 는 삭제된 것으로 처리하지 않는다`() {
        FakeProxmox.takenVmids = setOf(200)

        assertFailsWith<ContainerException.ContainerBusy> { adapter.deleteContainer(200, "cid-abc") }
        assertTrue(FakeProxmox.deletes.isEmpty())
    }

    @Test
    fun `삭제 작업이 실패하면 예외를 던진다`() {
        FakeProxmox.config = """{"tags":"cid-abc"}"""
        FakeProxmox.taskStatuses = ArrayDeque(listOf(FAILED))

        assertFailsWith<ContainerException.TaskFailed> { adapter.deleteContainer(100, "cid-abc") }
    }

    @Test
    fun `사양 수정은 태그가 일치할 때 바꾸는 값만 보낸다`() {
        FakeProxmox.config = """{"tags":"cid-abc"}"""

        adapter.updateContainerSpec(100, "cid-abc", cpu = null, memory = ContainerMemory.GB_2, swap = null)

        assertEquals(listOf("""{"memory":2048}"""), FakeProxmox.updates)
    }

    @Test
    fun `VMID 가 재사용됐으면 사양을 수정하지 않는다`() {
        FakeProxmox.config = """{"tags":"cid-other"}"""

        assertFailsWith<ContainerException.NotFoundInProxmox> {
            adapter.updateContainerSpec(100, "cid-abc", cpu = null, memory = ContainerMemory.GB_2, swap = null)
        }
        assertTrue(FakeProxmox.updates.isEmpty())
    }

    @Test
    fun `추가 IP 는 비어 있는 net 번호에 고정 IP 와 digest 를 보낸다`() {
        FakeProxmox.config = """{"tags":"cid-abc","digest":"d1","net0":"name=eth0,ip=192.0.2.100/24"}"""

        adapter.addContainerIp(100, "cid-abc", reservedIps = setOf("192.0.2.101"))

        assertEquals(
            listOf("""{"net1":"name=eth1,bridge=vmbr0,ip=192.0.2.102/24,firewall=1","digest":"d1"}"""),
            FakeProxmox.updates,
        )
    }

    @Test
    fun `추가 IP 는 두 개까지다`() {
        FakeProxmox.config = """{"tags":"cid-abc","net0":"name=eth0","net1":"name=eth1","net2":"name=eth2"}"""

        assertFailsWith<ContainerException.IpLimitExceeded> { adapter.addContainerIp(100, "cid-abc", emptySet()) }
        assertTrue(FakeProxmox.updates.isEmpty())
    }

    @Test
    fun `Proxmox 설정이 비어 있으면 ProxmoxUnavailable 을 던진다`() {
        val unconfigured =
            ProxmoxContainerAdapter(proxmoxClient, ProxmoxProperties(url = "https://proxmox.invalid", tokenId = "", tokenSecret = ""))

        assertFailsWith<ContainerException.ProxmoxUnavailable> { unconfigured.allocate(emptyList()) }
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
