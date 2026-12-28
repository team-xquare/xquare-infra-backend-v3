package app.xquare.xquareinfra.application.container

import app.xquare.xquareinfra.application.container.ports.inbound.AddContainerIpCommand
import app.xquare.xquareinfra.application.container.ports.inbound.ConnectContainerDomainCommand
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerCommand
import app.xquare.xquareinfra.application.container.ports.inbound.DeleteContainerCommand
import app.xquare.xquareinfra.application.container.ports.inbound.UpdateContainerSpecCommand
import app.xquare.xquareinfra.application.container.ports.outbound.RemoteContainerState
import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.domain.container.ContainerOs
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.container.ContainerStatus
import app.xquare.xquareinfra.domain.container.ContainerStorage
import app.xquare.xquareinfra.domain.container.ContainerSwap
import app.xquare.xquareinfra.domain.user.User
import app.xquare.xquareinfra.domain.user.UserRole
import app.xquare.xquareinfra.testFixtures.FakeContainerDomainPersistencePort
import app.xquare.xquareinfra.testFixtures.FakeContainerDomainPort
import app.xquare.xquareinfra.testFixtures.FakeContainerPersistencePort
import app.xquare.xquareinfra.testFixtures.FakeContainerProvisionPort
import app.xquare.xquareinfra.testFixtures.FakeTeamPersistencePort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ContainerServiceTest {
    private val admin =
        User(id = 1, username = "admin", password = "pw", role = UserRole.ADMIN, studentNumber = 1101, name = "관리자", email = "a@test.com")
    private val containers = FakeContainerPersistencePort()
    private val provision = FakeContainerProvisionPort()
    private val domains = FakeContainerDomainPersistencePort()
    private val domainPort = FakeContainerDomainPort()
    private val service = ContainerService(FakeTeamPersistencePort(), containers, provision, domains, domainPort)

    private val createCommand =
        CreateContainerCommand(
            user = admin,
            teamId = 1,
            name = "app",
            spec =
                ContainerSpec(
                    os = ContainerOs.DEBIAN_12,
                    cpu = ContainerCpu.CORE_1,
                    memory = ContainerMemory.MB_512,
                    swap = ContainerSwap.NONE,
                    storage = ContainerStorage.GB_10,
                ),
            sshPublicKey = "ssh-ed25519 AAAA",
        )

    private fun create() = service.createContainer(createCommand).containerId

    @Test
    fun `Proxmox 에 요청하기 전에 생성 중 상태로 기록한다`() {
        var recorded: List<ContainerStatus> = emptyList()
        provision.onCreate = { recorded = containers.saved.values.map { it.status } }

        val containerId = create()

        assertEquals(listOf(ContainerStatus.CREATING), recorded)
        assertEquals(ContainerStatus.RUNNING, containers.saved.getValue(containerId).status)
        assertEquals(containers.saved.getValue(containerId).tag, provision.tags.single())
    }

    @Test
    fun `팀 멤버가 아니면 Proxmox 를 부르지 않고 거절한다`() {
        val outsider = admin.copy(id = 99, role = UserRole.MEMBER)

        assertFailsWith<CommonException.NotTeamMember> { service.createContainer(createCommand.copy(user = outsider)) }
        assertTrue(provision.tags.isEmpty())
        assertTrue(containers.saved.isEmpty())
    }

    @Test
    fun `Proxmox 가 요청을 거절하면 기록을 지운다`() {
        provision.createFailure = ContainerException.ProxmoxError

        assertFailsWith<ContainerException.ProxmoxError> { create() }
        assertTrue(containers.saved.isEmpty())
    }

    @Test
    fun `만들 노드가 없으면 기록을 지운다`() {
        provision.createFailure = ContainerException.NoAvailableNode

        assertFailsWith<ContainerException.NoAvailableNode> { create() }
        assertTrue(containers.saved.isEmpty())
    }

    @Test
    fun `요청의 응답을 못 받으면 기록을 남긴다`() {
        provision.createFailure = ContainerException.ProxmoxUnavailable

        assertFailsWith<ContainerException.ProxmoxUnavailable> { create() }
        assertEquals(
            ContainerStatus.CREATING,
            containers.saved.values
                .single()
                .status,
        )
    }

    @Test
    fun `생성 작업이 실패하면 기록을 지운다`() {
        provision.awaitFailure = ContainerException.TaskFailed

        assertFailsWith<ContainerException.TaskFailed> { create() }
        assertTrue(containers.saved.isEmpty())
    }

    @Test
    fun `생성 작업이 시간 초과되면 생성 중으로 남긴다`() {
        provision.awaitFailure = ContainerException.TaskTimedOut

        assertFailsWith<ContainerException.TaskTimedOut> { create() }
        assertEquals(
            ContainerStatus.CREATING,
            containers.saved.values
                .single()
                .status,
        )
    }

    @Test
    fun `남아 있는 생성 중 기록도 개수 제한에 포함한다`() {
        provision.awaitFailure = ContainerException.TaskTimedOut
        provision.remoteState = RemoteContainerState.BUSY
        repeat(3) { assertFailsWith<ContainerException.TaskTimedOut> { create() } }

        assertFailsWith<ContainerException.QuotaExceeded> { create() }
        assertEquals(3, provision.tags.size)
    }

    @Test
    fun `Proxmox 에 없는 생성 중 기록은 다음 생성 때 지운다`() {
        provision.awaitFailure = ContainerException.TaskTimedOut
        assertFailsWith<ContainerException.TaskTimedOut> { create() }
        provision.awaitFailure = null
        provision.remoteState = RemoteContainerState.ABSENT

        val containerId = create()

        assertEquals(setOf(containerId), containers.saved.keys)
    }

    @Test
    fun `Proxmox 에 만들어진 생성 중 기록은 다음 생성 때 사용 중으로 바꾼다`() {
        provision.awaitFailure = ContainerException.TaskTimedOut
        assertFailsWith<ContainerException.TaskTimedOut> { create() }
        provision.awaitFailure = null
        provision.remoteState = RemoteContainerState.PRESENT

        create()

        assertEquals(List(2) { ContainerStatus.RUNNING }, containers.saved.values.map { it.status })
    }

    @Test
    fun `이미 기록한 VMID 와 IP 는 할당에서 제외하도록 넘긴다`() {
        create()
        create()

        assertEquals(
            containers.saved.values
                .first()
                .vmid,
            provision.reserved.single().vmid,
        )
        assertEquals(
            containers.saved.values
                .first()
                .ipAddress,
            provision.reserved.single().ipAddress,
        )
    }

    private fun delete(
        containerId: Long,
        user: User = admin,
    ) = service.deleteContainer(DeleteContainerCommand(user, containerId))

    @Test
    fun `삭제는 기록한 VMID 와 태그로 요청한다`() {
        val containerId = create()
        val container = containers.saved.getValue(containerId)

        delete(containerId)

        assertEquals(listOf(container.vmid to container.tag), provision.deleted)
        assertTrue(containers.saved.isEmpty())
    }

    @Test
    fun `삭제 작업이 실패하면 컨테이너를 남긴다`() {
        val containerId = create()
        provision.deleteFailure = ContainerException.TaskFailed

        assertFailsWith<ContainerException.TaskFailed> { delete(containerId) }
        assertEquals(1, containers.saved.size)
    }

    @Test
    fun `팀 멤버가 아니면 삭제를 요청하지 않는다`() {
        val containerId = create()

        assertFailsWith<CommonException.NotTeamMember> { delete(containerId, admin.copy(id = 99, role = UserRole.MEMBER)) }
        assertTrue(provision.deleted.isEmpty())
    }

    @Test
    fun `삭제 중인 컨테이너의 삭제를 다시 요청하면 거절한다`() {
        val containerId = create()
        var second: Throwable? = null
        provision.onDelete = {
            provision.onDelete = {}
            second = runCatching { delete(containerId) }.exceptionOrNull()
        }

        delete(containerId)

        assertEquals(ContainerException.ContainerBusy, second)
        assertEquals(1, provision.deleted.size)
    }

    @Test
    fun `생성 요청이 진행 중인 컨테이너는 삭제할 수 없다`() {
        var deletion: Throwable? = null
        provision.onCreate = {
            deletion = runCatching { delete(containers.saved.keys.single()) }.exceptionOrNull()
        }

        create()

        assertEquals(ContainerException.ContainerBusy, deletion)
        assertTrue(provision.deleted.isEmpty())
    }

    private fun update(
        containerId: Long,
        user: User = admin,
        memory: ContainerMemory? = ContainerMemory.GB_2,
    ) = service.updateContainerSpec(UpdateContainerSpecCommand(user, containerId, cpu = null, memory = memory, swap = null))

    @Test
    fun `사양 수정은 기록한 VMID 와 태그로 요청한다`() {
        val containerId = create()
        val container = containers.saved.getValue(containerId)

        update(containerId)

        assertEquals(listOf(container.vmid to container.tag), provision.updated)
    }

    @Test
    fun `바꿀 값이 없으면 Proxmox 를 부르지 않는다`() {
        update(create(), memory = null)

        assertTrue(provision.updated.isEmpty())
    }

    @Test
    fun `팀 멤버가 아니면 사양 수정을 요청하지 않는다`() {
        val containerId = create()

        assertFailsWith<CommonException.NotTeamMember> { update(containerId, admin.copy(id = 99, role = UserRole.MEMBER)) }
        assertTrue(provision.updated.isEmpty())
    }

    @Test
    fun `IP 추가는 태그와 DB 에 기록한 IP 를 함께 넘긴다`() {
        val containerId = create()
        val container = containers.saved.getValue(containerId)

        service.addContainerIp(AddContainerIpCommand(admin, containerId))

        assertEquals(listOf(container.vmid to container.tag), provision.ipAdded)
        assertEquals(setOf(container.ipAddress), provision.ipReservations.single())
    }

    @Test
    fun `팀 멤버가 아니면 IP 를 추가하지 않는다`() {
        val containerId = create()
        val outsider = admin.copy(id = 99, role = UserRole.MEMBER)

        assertFailsWith<CommonException.NotTeamMember> { service.addContainerIp(AddContainerIpCommand(outsider, containerId)) }
        assertTrue(provision.ipAdded.isEmpty())
    }

    private fun connect(
        containerId: Long,
        subdomain: String = "app",
    ) = service.connectContainerDomain(ConnectContainerDomainCommand(admin, containerId, subdomain, 80))

    @Test
    fun `도메인은 DB 에 기록한 IP 로 연결한다`() {
        val containerId = create()

        val domainId = connect(containerId).containerDomainId

        assertEquals(listOf("app" to containers.saved.getValue(containerId).ipAddress), domainPort.connected)
        assertEquals(7, domains.saved.getValue(domainId).proxyHostId)
    }

    @Test
    fun `프록시 매니저가 거절하면 도메인 기록을 지운다`() {
        val containerId = create()
        domainPort.connectFailure = ContainerException.DomainError

        assertFailsWith<ContainerException.DomainError> { connect(containerId) }
        assertTrue(domains.saved.isEmpty())
    }

    @Test
    fun `응답을 못 받은 연결은 기록을 남기고 다시 연결할 때 정리한다`() {
        val containerId = create()
        domainPort.connectFailure = ContainerException.DomainUnavailable
        assertFailsWith<ContainerException.DomainUnavailable> { connect(containerId) }
        val unfinished = domains.saved.values.single()
        assertEquals(null, unfinished.proxyHostId)
        domainPort.connectFailure = null
        domainPort.existingProxyHostId = 5

        connect(containerId)

        assertEquals(listOf(5L), domainPort.disconnected)
        val finished = domains.saved.values.single()
        assertEquals(7, finished.proxyHostId)
    }

    @Test
    fun `이미 연결된 서브도메인은 거절한다`() {
        val containerId = create()
        connect(containerId)

        assertFailsWith<ContainerException.DomainAlreadyExists> { connect(containerId) }
    }

    @Test
    fun `도메인은 컨테이너당 세 개까지다`() {
        val containerId = create()
        repeat(3) { connect(containerId, "app$it") }

        assertFailsWith<ContainerException.DomainLimitExceeded> { connect(containerId, "app3") }
        assertEquals(3, domainPort.connected.size)
    }

    @Test
    fun `삭제에 성공하면 도메인 연결도 지운다`() {
        val containerId = create()
        connect(containerId)

        delete(containerId)

        assertTrue(domains.saved.isEmpty())
        assertEquals(listOf(7L), domainPort.disconnected)
    }

    @Test
    fun `삭제 작업이 실패하면 도메인 연결을 남긴다`() {
        val containerId = create()
        connect(containerId)
        provision.deleteFailure = ContainerException.TaskFailed

        assertFailsWith<ContainerException.TaskFailed> { delete(containerId) }
        assertEquals(1, domains.saved.size)
        assertTrue(domainPort.disconnected.isEmpty())
    }

    @Test
    fun `팀의 컨테이너가 세 개면 Proxmox 를 부르지 않고 거절한다`() {
        repeat(3) { create() }

        assertFailsWith<ContainerException.QuotaExceeded> { create() }
        assertEquals(3, containers.saved.size)
        assertEquals(3, provision.tags.size)
    }

    @Test
    fun `같은 팀의 생성이 진행 중이면 새 생성을 거절한다`() {
        var second: Throwable? = null
        provision.onCreate = {
            provision.onCreate = {}
            second = runCatching { create() }.exceptionOrNull()
        }

        create()

        assertEquals(ContainerException.CreationInProgress, second)
        assertEquals(1, containers.saved.size)
    }

    @Test
    fun `생성에 실패한 뒤에는 다시 생성할 수 있다`() {
        provision.awaitFailure = ContainerException.TaskFailed
        assertFailsWith<ContainerException.TaskFailed> { create() }
        provision.awaitFailure = null

        create()

        assertEquals(1, containers.saved.size)
    }
}
