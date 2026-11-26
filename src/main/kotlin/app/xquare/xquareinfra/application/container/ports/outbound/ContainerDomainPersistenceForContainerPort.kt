package app.xquare.xquareinfra.application.container.ports.outbound

import app.xquare.xquareinfra.domain.container.ContainerDomain

interface ContainerDomainPersistenceForContainerPort {
    fun findById(containerDomainId: Long): ContainerDomain?

    fun findAllByContainerId(containerId: Long): List<ContainerDomain>

    fun existsBySubdomain(subdomain: String): Boolean

    fun save(containerDomain: ContainerDomain): ContainerDomain

    fun delete(containerDomainId: Long)
}
