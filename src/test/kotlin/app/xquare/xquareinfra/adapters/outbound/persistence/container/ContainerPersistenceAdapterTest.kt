package app.xquare.xquareinfra.adapters.outbound.persistence.container

import app.xquare.xquareinfra.adapters.outbound.persistence.containerDomain.ContainerDomainPersistenceAdapter
import app.xquare.xquareinfra.application.container.ContainerException
import app.xquare.xquareinfra.application.team.TeamException
import app.xquare.xquareinfra.application.team.ports.inbound.DeleteTeamCommand
import app.xquare.xquareinfra.application.team.ports.inbound.DeleteTeamUseCase
import app.xquare.xquareinfra.domain.container.Container
import app.xquare.xquareinfra.domain.container.ContainerDomain
import app.xquare.xquareinfra.domain.container.ContainerStatus
import app.xquare.xquareinfra.domain.team.Team
import app.xquare.xquareinfra.domain.team.TeamType
import app.xquare.xquareinfra.domain.user.User
import app.xquare.xquareinfra.domain.user.UserRole
import app.xquare.xquareinfra.infrastructure.persistence.team.repositories.TeamRepository
import app.xquare.xquareinfra.infrastructure.persistence.team.schema.TeamPersistenceEntity
import app.xquare.xquareinfra.infrastructure.persistence.team.schema.TeamPersistenceType
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@SpringBootTest
@ActiveProfiles("test")
class ContainerPersistenceAdapterTest {
    @Autowired
    lateinit var adapter: ContainerPersistenceAdapter

    @Autowired
    lateinit var domainAdapter: ContainerDomainPersistenceAdapter

    @Autowired
    lateinit var teamRepository: TeamRepository

    @Autowired
    lateinit var deleteTeamUseCase: DeleteTeamUseCase

    private fun newTeamId(name: String): Long =
        teamRepository.save(TeamPersistenceEntity(name = name, type = TeamPersistenceType.entries.first())).id!!

    private fun save(
        teamId: Long,
        vmid: Int,
    ): Container =
        adapter.save(
            Container(
                team = Team(id = teamId, name = "team", type = TeamType.entries.first(), members = emptyList()),
                vmid = vmid,
                ipAddress = "192.0.2.$vmid",
                tag = "cid-$vmid",
                status = ContainerStatus.CREATING,
                createdAt = Instant.now(),
            ),
        )

    @Test
    fun `트랜잭션 밖에서 저장, 상태 변경, 조회, 삭제가 된다`() {
        val teamId = newTeamId("persistence-team")
        val containerId = save(teamId, 200).id!!

        adapter.markRunning(containerId)

        assertEquals(ContainerStatus.RUNNING, adapter.findByTeamId(teamId).single().status)
        assertEquals("192.0.2.200", adapter.findAllocations().single { it.vmid == 200 }.ipAddress)

        adapter.delete(containerId)

        assertEquals(0, adapter.countByTeamId(teamId))
    }

    @Test
    fun `도메인은 프록시 호스트 없이 먼저 저장하고 나중에 채운다`() {
        val container = save(newTeamId("domain-team"), 202)
        val saved = domainAdapter.save(ContainerDomain(container = container, subdomain = "persist", port = 80))

        domainAdapter.save(saved.copy(proxyHostId = 7))

        assertEquals(7, domainAdapter.findBySubdomain("persist")?.proxyHostId)
        assertEquals(1, domainAdapter.findAllByContainerId(container.id!!).size)
        assertFailsWith<ContainerException.DomainAlreadyExists> {
            domainAdapter.save(ContainerDomain(container = container, subdomain = "persist", port = 81))
        }

        domainAdapter.delete(saved.id!!)
        adapter.delete(container.id!!)
    }

    @Test
    fun `컨테이너가 있는 팀은 삭제할 수 없다`() {
        val teamId = newTeamId("team-with-container")
        val containerId = save(teamId, 201).id!!
        val admin =
            User(
                id = 1,
                username = "admin",
                password = "pw",
                role = UserRole.ADMIN,
                studentNumber = 1101,
                name = "관리자",
                email = "a@test.com",
            )

        assertFailsWith<TeamException.TeamHasContainers> { deleteTeamUseCase.deleteTeam(DeleteTeamCommand(admin, teamId)) }

        adapter.delete(containerId)
    }
}
