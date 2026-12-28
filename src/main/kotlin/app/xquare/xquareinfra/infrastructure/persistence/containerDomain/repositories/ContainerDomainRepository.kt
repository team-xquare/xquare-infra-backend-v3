package app.xquare.xquareinfra.infrastructure.persistence.containerDomain.repositories

import app.xquare.xquareinfra.infrastructure.persistence.containerDomain.schema.ContainerDomainPersistenceEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface ContainerDomainRepository : JpaRepository<ContainerDomainPersistenceEntity, Long> {
    fun findAllByContainerId(containerId: Long): List<ContainerDomainPersistenceEntity>

    fun findBySubdomain(subdomain: String): ContainerDomainPersistenceEntity?
}
