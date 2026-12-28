package app.xquare.xquareinfra.application.container

import app.xquare.xquareinfra.adapters.outbound.proxmox.ProxmoxException
import app.xquare.xquareinfra.application.container.ports.inbound.ConnectContainerDomainCommand
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerCommand
import app.xquare.xquareinfra.application.container.ports.inbound.DeleteContainerCommand
import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.domain.container.ContainerOs
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.container.ContainerStorage
import app.xquare.xquareinfra.domain.container.ContainerSwap
import app.xquare.xquareinfra.domain.user.User
import app.xquare.xquareinfra.domain.user.UserRole
import app.xquare.xquareinfra.testFixtures.FakeContainerDomainPersistencePort
import app.xquare.xquareinfra.testFixtures.FakeContainerDomainPort
import app.xquare.xquareinfra.testFixtures.FakeContainerPersistencePort
import app.xquare.xquareinfra.testFixtures.FakeContainerProvisionPort
import app.xquare.xquareinfra.testFixtures.FakeTeamPersistencePort
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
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

    @Test
    fun `생성 시각은 Proxmox 에 생성을 요청하기 전 시각이다`() {
        val containerId = service.createContainer(createCommand).containerId

        assertTrue(containers.saved.getValue(containerId).createdAt <= provision.createRequestedAt)
    }

    @Test
    fun `생성 작업이 실패하면 컨테이너를 저장하지 않는다`() {
        provision.failure = ProxmoxException.TaskFailed()

        assertFailsWith<ContainerException.TaskFailed> { service.createContainer(createCommand) }
        assertTrue(containers.saved.isEmpty())
    }

    @Test
    fun `생성 작업이 시간 초과되면 컨테이너를 저장하지 않는다`() {
        provision.failure = ProxmoxException.TaskTimedOut()

        assertFailsWith<ContainerException.TaskTimedOut> { service.createContainer(createCommand) }
        assertTrue(containers.saved.isEmpty())
    }

    @Test
    fun `도메인 저장에 실패하면 등록한 프록시 호스트를 지운다`() {
        val containerId = service.createContainer(createCommand).containerId
        domains.saveFailure = IllegalStateException("duplicate subdomain")

        assertFailsWith<IllegalStateException> {
            service.connectContainerDomain(ConnectContainerDomainCommand(admin, containerId, "app", 80))
        }
        assertEquals(listOf(7L), domainPort.disconnected)
    }

    @Test
    fun `삭제 작업이 실패하면 컨테이너와 도메인 연결을 남긴다`() {
        val containerId = service.createContainer(createCommand).containerId
        domains.add(containers.saved.getValue(containerId))
        provision.failure = ProxmoxException.TaskFailed()

        assertFailsWith<ContainerException.TaskFailed> { service.deleteContainer(DeleteContainerCommand(admin, containerId)) }
        assertEquals(1, containers.saved.size)
        assertEquals(1, domains.saved.size)
        assertTrue(domainPort.disconnected.isEmpty())
    }

    @Test
    fun `삭제에 성공하면 컨테이너와 도메인 연결을 모두 지운다`() {
        val containerId = service.createContainer(createCommand).containerId
        domains.add(containers.saved.getValue(containerId))

        service.deleteContainer(DeleteContainerCommand(admin, containerId))

        assertTrue(containers.saved.isEmpty())
        assertTrue(domains.saved.isEmpty())
        assertEquals(1, domainPort.disconnected.size)
    }

    @Test
    fun `팀의 컨테이너가 세 개면 Proxmox 를 부르지 않고 거절한다`() {
        repeat(3) { service.createContainer(createCommand) }
        val requestedAt = provision.createRequestedAt

        assertFailsWith<ContainerException.QuotaExceeded> { service.createContainer(createCommand) }
        assertEquals(3, containers.saved.size)
        assertEquals(requestedAt, provision.createRequestedAt)
    }

    @Test
    fun `같은 팀의 생성이 진행 중이면 새 생성을 거절한다`() {
        var second: Throwable? = null
        provision.onCreate = {
            provision.onCreate = {}
            second = runCatching { service.createContainer(createCommand) }.exceptionOrNull()
        }

        service.createContainer(createCommand)

        assertEquals(ContainerException.CreationInProgress, second)
        assertEquals(1, containers.saved.size)
    }

    @Test
    fun `생성에 실패한 뒤에는 다시 생성할 수 있다`() {
        provision.failure = ProxmoxException.TaskFailed()
        assertFailsWith<ContainerException.TaskFailed> { service.createContainer(createCommand) }
        provision.failure = null

        service.createContainer(createCommand)

        assertEquals(1, containers.saved.size)
    }

    @Test
    fun `트랜잭션 안에서는 커밋이 끝날 때까지 같은 팀의 생성을 막는다`() {
        TransactionSynchronizationManager.initSynchronization()
        try {
            service.createContainer(createCommand)
            assertFailsWith<ContainerException.CreationInProgress> { service.createContainer(createCommand) }

            TransactionSynchronizationManager.getSynchronizations().forEach {
                it.afterCompletion(TransactionSynchronization.STATUS_COMMITTED)
            }
            TransactionSynchronizationManager.clearSynchronization()

            service.createContainer(createCommand)
            assertEquals(2, containers.saved.size)
        } finally {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.clearSynchronization()
            }
        }
    }
}
