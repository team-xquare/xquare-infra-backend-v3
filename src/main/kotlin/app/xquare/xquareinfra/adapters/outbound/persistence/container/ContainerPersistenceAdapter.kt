package app.xquare.xquareinfra.adapters.outbound.persistence.container

import app.xquare.xquareinfra.adapters.outbound.persistence.container.mappers.toDomain
import app.xquare.xquareinfra.adapters.outbound.persistence.container.mappers.toPersistence
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerPersistenceForContainerPort
import app.xquare.xquareinfra.domain.container.Container
import app.xquare.xquareinfra.infrastructure.persistence.container.repositories.ContainerRepository
import org.springframework.stereotype.Component
import kotlin.jvm.optionals.getOrNull

@Component
class ContainerPersistenceAdapter(
    private val containerRepository: ContainerRepository,
) : ContainerPersistenceForContainerPort {
    override fun findById(containerId: Long): Container? = containerRepository.findById(containerId).getOrNull()?.toDomain()

    override fun save(container: Container): Container {
        val entity = container.toPersistence()
        val saved = containerRepository.save(entity)
        return saved.toDomain()
    }

    override fun delete(containerId: Long) = containerRepository.deleteById(containerId)

    override fun countByTeamId(teamId: Long): Int = containerRepository.countByTeamId(teamId)
}
