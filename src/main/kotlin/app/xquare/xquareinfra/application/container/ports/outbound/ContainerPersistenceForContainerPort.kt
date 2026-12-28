package app.xquare.xquareinfra.application.container.ports.outbound

import app.xquare.xquareinfra.domain.container.Container

interface ContainerPersistenceForContainerPort {
    fun findById(containerId: Long): Container?

    fun save(container: Container): Container

    fun delete(containerId: Long)

    fun countByTeamId(teamId: Long): Int
}
