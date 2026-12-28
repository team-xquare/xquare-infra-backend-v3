package app.xquare.xquareinfra.adapters.outbound.proxmox.mappers

import app.xquare.xquareinfra.domain.container.ContainerStorage
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxContainerStorage

fun ContainerStorage.toProxmox(): ProxmoxContainerStorage =
    when (this) {
        ContainerStorage.GB_10 -> ProxmoxContainerStorage.GB_10
        ContainerStorage.GB_20 -> ProxmoxContainerStorage.GB_20
        ContainerStorage.GB_50 -> ProxmoxContainerStorage.GB_50
    }
