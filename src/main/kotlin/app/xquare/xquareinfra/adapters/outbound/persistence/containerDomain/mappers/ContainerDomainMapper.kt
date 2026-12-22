package app.xquare.xquareinfra.adapters.outbound.persistence.containerDomain.mappers

import app.xquare.xquareinfra.adapters.outbound.persistence.container.mappers.toDomain
import app.xquare.xquareinfra.adapters.outbound.persistence.container.mappers.toPersistence
import app.xquare.xquareinfra.domain.container.ContainerDomain
import app.xquare.xquareinfra.infrastructure.persistence.containerDomain.schema.ContainerDomainPersistenceEntity

fun ContainerDomainPersistenceEntity.toDomain(): ContainerDomain =
    ContainerDomain(
        id = this.id,
        container = this.container.toDomain(),
        subdomain = this.subdomain,
        port = this.port,
        proxyHostId = this.proxyHostId,
    )

fun ContainerDomain.toPersistence(): ContainerDomainPersistenceEntity =
    ContainerDomainPersistenceEntity(
        id = this.id,
        container = this.container.toPersistence(),
        subdomain = this.subdomain,
        port = this.port,
        proxyHostId = this.proxyHostId,
    )
