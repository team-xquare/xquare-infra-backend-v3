package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.container.ports.outbound.ContainerPersistenceForContainerPort
import app.xquare.xquareinfra.domain.container.Container

class FakeContainerPersistencePort : ContainerPersistenceForContainerPort {
    val saved = mutableMapOf<Long, Container>()

    override fun save(container: Container): Container {
        val withId = container.copy(id = saved.size + 1L)
        saved[withId.id!!] = withId
        return withId
    }

    override fun countByTeamId(teamId: Long): Int = saved.values.count { it.team.id == teamId }
}
