package app.xquare.xquareinfra.adapters.outbound.persistence.containerDomain

import app.xquare.xquareinfra.adapters.outbound.persistence.containerDomain.mappers.toDomain
import app.xquare.xquareinfra.adapters.outbound.persistence.containerDomain.mappers.toPersistence
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerDomainPersistenceForContainerPort
import app.xquare.xquareinfra.domain.container.ContainerDomain
import app.xquare.xquareinfra.infrastructure.persistence.containerDomain.repositories.ContainerDomainRepository
import org.springframework.stereotype.Component
import kotlin.jvm.optionals.getOrNull

@Component
class ContainerDomainPersistenceAdapter(
    private val containerDomainRepository: ContainerDomainRepository,
) : ContainerDomainPersistenceForContainerPort {
    override fun findById(containerDomainId: Long): ContainerDomain? =
        containerDomainRepository.findById(containerDomainId).getOrNull()?.toDomain()

    override fun findAllByContainerId(containerId: Long): List<ContainerDomain> =
        containerDomainRepository.findAllByContainerId(containerId).map { it.toDomain() }

    override fun existsBySubdomain(subdomain: String): Boolean = containerDomainRepository.existsBySubdomain(subdomain)

    override fun save(containerDomain: ContainerDomain): ContainerDomain {
        val entity = containerDomain.toPersistence()
        val saved = containerDomainRepository.save(entity)
        return saved.toDomain()
    }

    override fun delete(containerDomainId: Long) = containerDomainRepository.deleteById(containerDomainId)
}
