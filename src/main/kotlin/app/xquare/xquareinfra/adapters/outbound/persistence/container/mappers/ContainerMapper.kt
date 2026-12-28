package app.xquare.xquareinfra.adapters.outbound.persistence.container.mappers

import app.xquare.xquareinfra.adapters.outbound.persistence.team.mappers.toDomain
import app.xquare.xquareinfra.adapters.outbound.persistence.team.mappers.toPersistence
import app.xquare.xquareinfra.domain.container.Container
import app.xquare.xquareinfra.infrastructure.persistence.container.schema.ContainerPersistenceEntity

fun ContainerPersistenceEntity.toDomain(): Container =
    Container(
        id = this.id,
        team = this.team.toDomain(),
        vmid = this.vmid,
        ipAddress = this.ipAddress,
        tag = this.tag,
        status = this.status,
        createdAt = this.createdAt,
    )

fun Container.toPersistence(): ContainerPersistenceEntity =
    ContainerPersistenceEntity(
        id = this.id,
        team = this.team.toPersistence(),
        vmid = this.vmid,
        ipAddress = this.ipAddress,
        tag = this.tag,
        status = this.status,
        createdAt = this.createdAt,
    )
