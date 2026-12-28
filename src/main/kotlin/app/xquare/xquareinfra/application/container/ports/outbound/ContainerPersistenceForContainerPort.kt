package app.xquare.xquareinfra.application.container.ports.outbound

import app.xquare.xquareinfra.domain.container.Container
import app.xquare.xquareinfra.domain.container.ContainerAllocation

interface ContainerPersistenceForContainerPort {
    fun findById(containerId: Long): Container?

    fun save(container: Container): Container

    fun countByTeamId(teamId: Long): Int

    fun findByTeamId(teamId: Long): List<Container>

    fun findAllocations(): List<ContainerAllocation>

    fun markRunning(containerId: Long)

    fun delete(containerId: Long)
}
