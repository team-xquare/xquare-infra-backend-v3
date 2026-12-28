package app.xquare.xquareinfra.application.container.ports.outbound

import app.xquare.xquareinfra.domain.container.ContainerAllocation
import app.xquare.xquareinfra.domain.container.ContainerSpec

data class ContainerTask(
    val node: String,
    val upid: String,
)

enum class RemoteContainerState {
    PRESENT,
    BUSY,
    ABSENT,
}

interface ContainerProvisionPort {
    fun allocate(reserved: List<ContainerAllocation>): ContainerAllocation

    fun createContainer(
        allocation: ContainerAllocation,
        tag: String,
        teamId: Long,
        name: String,
        spec: ContainerSpec,
        sshPublicKey: String,
    ): ContainerTask

    fun awaitCreation(task: ContainerTask)

    fun deleteContainer(
        vmid: Int,
        tag: String,
    )

    fun inspect(
        vmid: Int,
        tag: String,
    ): RemoteContainerState
}
