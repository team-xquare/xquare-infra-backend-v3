package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.adapters.outbound.proxmox.mappers.toProxmox
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerProvisionPort
import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.container.ContainerSwap
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxClient
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxProperties
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxCreateContainerRequest
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxUpdateContainerConfigRequest
import org.springframework.stereotype.Component

@Component
class ProxmoxContainerAdapter(
    private val proxmoxClient: ProxmoxClient,
    private val proxmoxProperties: ProxmoxProperties,
) : ContainerProvisionPort {
    companion object {
        private const val MAX_NETWORK_COUNT = 32
    }

    override fun createContainer(
        teamId: Long,
        name: String,
        spec: ContainerSpec,
        sshPublicKey: String,
    ): Int {
        val node = findLeastUsedNode()
        val vmid =
            proxmoxClient
                .getNextVmid(
                    authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
                ).data

        val upid =
            proxmoxClient
                .createContainer(
                    authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
                    node = node,
                    request =
                        ProxmoxCreateContainerRequest(
                            vmid = vmid,
                            hostname = name,
                            ostemplate = "${proxmoxProperties.templateStorage}:vztmpl/${spec.os.toProxmox().template}",
                            cores = spec.cpu.toProxmox().cores,
                            memory = spec.memory.toProxmox().mb,
                            swap = spec.swap.toProxmox().mb,
                            rootfs = "${proxmoxProperties.diskStorage}:${spec.storage.toProxmox().gb}",
                            net0 = "name=eth0,bridge=${proxmoxProperties.bridge},ip=dhcp",
                            sshPublicKeys = sshPublicKey,
                            tags = "xquare;team-$teamId",
                        ),
                ).data

        awaitTask(node, upid)

        return vmid
    }

    override fun getContainerIp(vmid: Int): String? {
        val node = findNode(vmid) ?: throw ProxmoxException.ContainerNotFound()

        return proxmoxClient
            .getContainerInterfaces(
                authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
                node = node,
                vmid = vmid,
            ).data
            ?.find { it.name == "eth0" }
            ?.ipAddresses
            ?.find { it.ipAddressType == "inet" }
            ?.ipAddress
    }

    override fun updateContainerSpec(
        vmid: Int,
        cpu: ContainerCpu?,
        memory: ContainerMemory?,
        swap: ContainerSwap?,
    ) {
        val node = findNode(vmid) ?: throw ProxmoxException.ContainerNotFound()

        proxmoxClient.updateContainerConfig(
            authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
            node = node,
            vmid = vmid,
            request =
                ProxmoxUpdateContainerConfigRequest(
                    cores = cpu?.toProxmox()?.cores,
                    memory = memory?.toProxmox()?.mb,
                    swap = swap?.toProxmox()?.mb,
                ),
        )
    }

    override fun addContainerIp(vmid: Int) {
        val node = findNode(vmid) ?: throw ProxmoxException.ContainerNotFound()
        val config =
            proxmoxClient
                .getContainerConfig(
                    authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
                    node = node,
                    vmid = vmid,
                ).data
        val index =
            (0 until MAX_NETWORK_COUNT).firstOrNull { "net$it" !in config }
                ?: throw ProxmoxException.NetworkLimitExceeded()

        proxmoxClient.addContainerNetwork(
            authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
            node = node,
            vmid = vmid,
            network = mapOf("net$index" to "name=eth$index,bridge=${proxmoxProperties.bridge},ip=dhcp"),
        )
    }

    override fun deleteContainer(vmid: Int) {
        val node = findNode(vmid) ?: return

        val upid =
            proxmoxClient
                .deleteContainer(
                    authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
                    node = node,
                    vmid = vmid,
                ).data

        awaitTask(node, upid)
    }

    private fun awaitTask(
        node: String,
        upid: String,
    ) {
        val deadline = System.currentTimeMillis() + proxmoxProperties.taskTimeoutMillis

        while (System.currentTimeMillis() < deadline) {
            val task =
                proxmoxClient
                    .getTaskStatus(
                        authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
                        node = node,
                        upid = upid,
                    ).data

            if (task.status == "stopped") {
                val exitStatus = task.exitstatus.orEmpty()
                if (exitStatus == "OK" || exitStatus.startsWith("WARNINGS")) return
                throw ProxmoxException.TaskFailed()
            }

            Thread.sleep(proxmoxProperties.taskPollIntervalMillis)
        }

        throw ProxmoxException.TaskTimedOut()
    }

    private fun findLeastUsedNode(): String =
        proxmoxClient
            .getNodes(
                authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
            ).data
            .filter { it.status == "online" && it.mem != null && it.maxmem != null }
            .minByOrNull { it.mem!!.toDouble() / it.maxmem!! }
            ?.node
            ?: throw ProxmoxException.NoAvailableNode()

    private fun findNode(vmid: Int): String? =
        proxmoxClient
            .getVms(
                authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
            ).data
            .find { it.type == "lxc" && it.vmid == vmid }
            ?.node
}
