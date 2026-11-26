package app.xquare.xquareinfra.application.container.ports.outbound

import app.xquare.xquareinfra.domain.container.ContainerSpec

interface ContainerProvisionPort {
    fun createContainer(
        teamId: Long,
        name: String,
        spec: ContainerSpec,
        sshPublicKey: String,
    ): Int

    fun deleteContainer(vmid: Int)
}
