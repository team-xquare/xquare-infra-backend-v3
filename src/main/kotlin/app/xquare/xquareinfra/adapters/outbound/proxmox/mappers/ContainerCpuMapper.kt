package app.xquare.xquareinfra.adapters.outbound.proxmox.mappers

import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxContainerCpu

fun ContainerCpu.toProxmox(): ProxmoxContainerCpu =
    when (this) {
        ContainerCpu.CORE_1 -> ProxmoxContainerCpu.CORE_1
        ContainerCpu.CORE_2 -> ProxmoxContainerCpu.CORE_2
        ContainerCpu.CORE_4 -> ProxmoxContainerCpu.CORE_4
    }
