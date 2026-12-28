package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.container.ports.outbound.ContainerProvisionPort
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerTask
import app.xquare.xquareinfra.application.container.ports.outbound.RemoteContainerState
import app.xquare.xquareinfra.domain.container.ContainerAllocation
import app.xquare.xquareinfra.domain.container.ContainerSpec

class FakeContainerProvisionPort : ContainerProvisionPort {
    var createFailure: Exception? = null
    var awaitFailure: Exception? = null
    var remoteState = RemoteContainerState.ABSENT
    var onCreate: () -> Unit = {}
    var reserved: List<ContainerAllocation> = emptyList()
    val tags = mutableListOf<String>()
    val deleted = mutableListOf<Pair<Int, String>>()
    var deleteFailure: Exception? = null
    var onDelete: () -> Unit = {}
    private var sequence = 100

    override fun allocate(reserved: List<ContainerAllocation>): ContainerAllocation {
        this.reserved = reserved
        val vmid = sequence++
        return ContainerAllocation(vmid = vmid, ipAddress = "192.0.2.$vmid")
    }

    override fun createContainer(
        allocation: ContainerAllocation,
        tag: String,
        teamId: Long,
        name: String,
        spec: ContainerSpec,
        sshPublicKey: String,
    ): ContainerTask {
        tags += tag
        onCreate()
        createFailure?.let { throw it }
        return ContainerTask(node = "pve1", upid = "UPID:${allocation.vmid}")
    }

    override fun awaitCreation(task: ContainerTask) {
        awaitFailure?.let { throw it }
    }

    override fun deleteContainer(
        vmid: Int,
        tag: String,
    ) {
        onDelete()
        deleteFailure?.let { throw it }
        deleted += vmid to tag
    }

    override fun inspect(
        vmid: Int,
        tag: String,
    ): RemoteContainerState = remoteState
}
