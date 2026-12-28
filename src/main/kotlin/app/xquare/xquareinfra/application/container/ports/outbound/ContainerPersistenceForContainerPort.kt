package app.xquare.xquareinfra.application.container.ports.outbound

import app.xquare.xquareinfra.domain.container.Container

interface ContainerPersistenceForContainerPort {
    fun save(container: Container): Container

    fun countByTeamId(teamId: Long): Int
}
