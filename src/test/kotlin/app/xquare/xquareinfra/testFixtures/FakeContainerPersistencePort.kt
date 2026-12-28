package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.container.ports.outbound.ContainerPersistenceForContainerPort
import app.xquare.xquareinfra.domain.container.Container
import app.xquare.xquareinfra.domain.container.ContainerAllocation
import app.xquare.xquareinfra.domain.container.ContainerStatus

class FakeContainerPersistencePort : ContainerPersistenceForContainerPort {
    val saved = mutableMapOf<Long, Container>()
    private var sequence = 1L

    override fun findById(containerId: Long): Container? = saved[containerId]

    override fun save(container: Container): Container {
        val withId = container.copy(id = sequence++)
        saved[withId.id!!] = withId
        return withId
    }

    override fun countByTeamId(teamId: Long): Int = findByTeamId(teamId).size

    override fun findByTeamId(teamId: Long): List<Container> = saved.values.filter { it.team.id == teamId }

    override fun findAllocations(): List<ContainerAllocation> =
        saved.values.map { ContainerAllocation(vmid = it.vmid, ipAddress = it.ipAddress) }

    override fun markRunning(containerId: Long) {
        saved[containerId] = saved.getValue(containerId).copy(status = ContainerStatus.RUNNING)
    }

    override fun delete(containerId: Long) {
        saved.remove(containerId)
    }
}
