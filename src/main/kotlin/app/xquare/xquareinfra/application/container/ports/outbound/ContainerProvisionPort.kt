package app.xquare.xquareinfra.application.container.ports.outbound

import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.container.ContainerSwap

interface ContainerProvisionPort {
    fun createContainer(
        teamId: Long,
        name: String,
        spec: ContainerSpec,
        sshPublicKey: String,
    ): Int

    fun getContainerIp(vmid: Int): String?

    fun updateContainerSpec(
        vmid: Int,
        cpu: ContainerCpu?,
        memory: ContainerMemory?,
        swap: ContainerSwap?,
    )

    fun addContainerIp(vmid: Int)

    fun deleteContainer(vmid: Int)
}
