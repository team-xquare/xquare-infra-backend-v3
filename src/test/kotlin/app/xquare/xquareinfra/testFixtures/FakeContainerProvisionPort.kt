package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.container.ports.outbound.ContainerProvisionPort
import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.container.ContainerSwap
import java.time.Instant

class FakeContainerProvisionPort : ContainerProvisionPort {
    var failure: Exception? = null
    lateinit var createRequestedAt: Instant
    var onCreate: () -> Unit = {}

    override fun createContainer(
        teamId: Long,
        name: String,
        spec: ContainerSpec,
        sshPublicKey: String,
    ): Int {
        createRequestedAt = Instant.now()
        Thread.sleep(5)
        onCreate()
        failure?.let { throw it }
        return 100
    }

    override fun getContainerIp(vmid: Int): String? = "10.0.0.2"

    override fun updateContainerSpec(
        vmid: Int,
        cpu: ContainerCpu?,
        memory: ContainerMemory?,
        swap: ContainerSwap?,
    ) = Unit

    override fun addContainerIp(vmid: Int) = Unit

    override fun deleteContainer(vmid: Int) {
        failure?.let { throw it }
    }
}
