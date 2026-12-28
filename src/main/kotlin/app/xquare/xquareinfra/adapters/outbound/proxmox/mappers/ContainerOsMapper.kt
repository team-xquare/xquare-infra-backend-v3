package app.xquare.xquareinfra.adapters.outbound.proxmox.mappers

import app.xquare.xquareinfra.domain.container.ContainerOs
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxContainerOs

fun ContainerOs.toProxmox(): ProxmoxContainerOs =
    when (this) {
        ContainerOs.UBUNTU_24_04 -> ProxmoxContainerOs.UBUNTU_24_04
        ContainerOs.DEBIAN_12 -> ProxmoxContainerOs.DEBIAN_12
    }
