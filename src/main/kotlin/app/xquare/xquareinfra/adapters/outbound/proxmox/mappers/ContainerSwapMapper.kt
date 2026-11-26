package app.xquare.xquareinfra.adapters.outbound.proxmox.mappers

import app.xquare.xquareinfra.domain.container.ContainerSwap
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxContainerSwap

fun ContainerSwap.toProxmox(): ProxmoxContainerSwap =
    when (this) {
        ContainerSwap.NONE -> ProxmoxContainerSwap.NONE
        ContainerSwap.MB_512 -> ProxmoxContainerSwap.MB_512
        ContainerSwap.GB_1 -> ProxmoxContainerSwap.GB_1
        ContainerSwap.GB_2 -> ProxmoxContainerSwap.GB_2
    }
