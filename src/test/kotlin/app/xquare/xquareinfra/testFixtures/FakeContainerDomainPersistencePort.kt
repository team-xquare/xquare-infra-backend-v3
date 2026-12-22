package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.container.ports.outbound.ContainerDomainPersistenceForContainerPort
import app.xquare.xquareinfra.domain.container.Container
import app.xquare.xquareinfra.domain.container.ContainerDomain

class FakeContainerDomainPersistencePort : ContainerDomainPersistenceForContainerPort {
    val saved = mutableMapOf<Long, ContainerDomain>()

    var saveFailure: Exception? = null

    fun add(container: Container) {
        save(ContainerDomain(container = container, subdomain = "app", port = 80, proxyHostId = 7))
    }

    override fun findById(containerDomainId: Long): ContainerDomain? = saved[containerDomainId]

    override fun findAllByContainerId(containerId: Long): List<ContainerDomain> = saved.values.filter { it.container.id == containerId }

    override fun existsBySubdomain(subdomain: String): Boolean = saved.values.any { it.subdomain == subdomain }

    override fun save(containerDomain: ContainerDomain): ContainerDomain {
        saveFailure?.let { throw it }
        val withId = containerDomain.copy(id = saved.size + 1L)
        saved[withId.id!!] = withId
        return withId
    }

    override fun delete(containerDomainId: Long) {
        saved.remove(containerDomainId)
    }
}
