package app.xquare.xquareinfra.adapters.outbound.proxmox.mappers

import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxContainerMemory

fun ContainerMemory.toProxmox(): ProxmoxContainerMemory =
    when (this) {
        ContainerMemory.MB_512 -> ProxmoxContainerMemory.MB_512
        ContainerMemory.GB_1 -> ProxmoxContainerMemory.GB_1
        ContainerMemory.GB_2 -> ProxmoxContainerMemory.GB_2
        ContainerMemory.GB_4 -> ProxmoxContainerMemory.GB_4
        ContainerMemory.GB_8 -> ProxmoxContainerMemory.GB_8
    }
