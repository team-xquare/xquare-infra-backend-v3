package app.xquare.xquareinfra.adapters.outbound.persistence.container

import app.xquare.xquareinfra.adapters.outbound.persistence.container.mappers.toDomain
import app.xquare.xquareinfra.adapters.outbound.persistence.container.mappers.toPersistence
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerPersistenceForContainerPort
import app.xquare.xquareinfra.application.team.ports.outbound.ContainerPersistenceForTeamPort
import app.xquare.xquareinfra.domain.container.Container
import app.xquare.xquareinfra.domain.container.ContainerAllocation
import app.xquare.xquareinfra.domain.container.ContainerStatus
import app.xquare.xquareinfra.infrastructure.persistence.container.repositories.ContainerRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import kotlin.jvm.optionals.getOrNull

@Component
@Transactional
class ContainerPersistenceAdapter(
    private val containerRepository: ContainerRepository,
) : ContainerPersistenceForContainerPort,
    ContainerPersistenceForTeamPort {
    override fun findById(containerId: Long): Container? = containerRepository.findById(containerId).getOrNull()?.toDomain()

    override fun save(container: Container): Container {
        val entity = container.toPersistence()
        val saved = containerRepository.save(entity)
        return saved.toDomain()
    }

    override fun countByTeamId(teamId: Long): Int = containerRepository.countByTeamId(teamId)

    override fun findByTeamId(teamId: Long): List<Container> = containerRepository.findByTeamId(teamId).map { it.toDomain() }

    override fun findAllocations(): List<ContainerAllocation> =
        containerRepository.findAll().map { ContainerAllocation(vmid = it.vmid, ipAddress = it.ipAddress) }

    override fun markRunning(containerId: Long) {
        val entity = containerRepository.findById(containerId).orElse(null) ?: return
        containerRepository.save(entity.copy(status = ContainerStatus.RUNNING))
    }

    override fun delete(containerId: Long) {
        containerRepository.deleteById(containerId)
    }
}
