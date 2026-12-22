package app.xquare.xquareinfra.application.container

import app.xquare.xquareinfra.adapters.outbound.proxmox.ProxmoxException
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
    private val service = ContainerService(FakeTeamPersistencePort(), containers, provision)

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
    fun `삭제 작업이 실패하면 컨테이너를 남긴다`() {
        val containerId = service.createContainer(createCommand).containerId
        provision.failure = ProxmoxException.TaskFailed()

        assertFailsWith<ContainerException.TaskFailed> { service.deleteContainer(DeleteContainerCommand(admin, containerId)) }
        assertEquals(1, containers.saved.size)
    }
}
