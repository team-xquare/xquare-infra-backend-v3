package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.adapters.outbound.proxmox.mappers.toProxmox
import app.xquare.xquareinfra.application.container.ContainerException
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerProvisionPort
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerTask
import app.xquare.xquareinfra.application.container.ports.outbound.RemoteContainerState
import app.xquare.xquareinfra.domain.container.ContainerAllocation
import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.container.ContainerSwap
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxClient
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxProperties
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxCreateContainerRequest
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxUpdateContainerConfigRequest
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxVm
import feign.FeignException
import org.springframework.stereotype.Component

@Component
class ProxmoxContainerAdapter(
    private val proxmoxClient: ProxmoxClient,
    private val proxmoxProperties: ProxmoxProperties,
) : ContainerProvisionPort {
    companion object {
        private const val MAX_NETWORK_COUNT = 3
    }

    private val authorization: String
        get() = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}"

    override fun allocate(reserved: List<ContainerAllocation>): ContainerAllocation {
        requireConfigured()

        return translatingErrors {
            val vms = proxmoxClient.getVms(authorization).data
            val takenVmids = vms.map { it.vmid }.toSet() + reserved.map { it.vmid }
            val vmid = generateSequence(proxmoxClient.getNextVmid(authorization).data) { it + 1 }.first { it !in takenVmids }

            ContainerAllocation(vmid = vmid, ipAddress = findAvailableIp(vms, reserved.map { it.ipAddress }.toSet()))
        }
    }

    override fun createContainer(
        allocation: ContainerAllocation,
        tag: String,
        teamId: Long,
        name: String,
        spec: ContainerSpec,
        sshPublicKey: String,
    ): ContainerTask =
        translatingErrors {
            val ostemplate = "${proxmoxProperties.templateStorage}:vztmpl/${spec.os.toProxmox().template}"
            val node = findLeastUsedNode(ostemplate)
            val upid =
                proxmoxClient
                    .createContainer(
                        authorization = authorization,
                        node = node,
                        request =
                            ProxmoxCreateContainerRequest(
                                vmid = allocation.vmid,
                                hostname = name,
                                ostemplate = ostemplate,
                                cores = spec.cpu.toProxmox().cores,
                                memory = spec.memory.toProxmox().mb,
                                swap = spec.swap.toProxmox().mb,
                                rootfs = "${proxmoxProperties.diskStorage}:${spec.storage.toProxmox().gb}",
                                net0 =
                                    "name=eth0,bridge=${proxmoxProperties.bridge}," +
                                        "ip=${allocation.ipAddress}/${proxmoxProperties.subnetPrefix}," +
                                        "gw=${proxmoxProperties.gateway},firewall=1",
                                sshPublicKeys = sshPublicKey,
                                tags = "xquare;team-$teamId;$tag",
                            ),
                    ).data

            ContainerTask(node = node, upid = upid)
        }

    override fun awaitCreation(task: ContainerTask) = awaitTask(task.node, task.upid)

    override fun updateContainerSpec(
        vmid: Int,
        tag: String,
        cpu: ContainerCpu?,
        memory: ContainerMemory?,
        swap: ContainerSwap?,
    ) {
        when (inspect(vmid, tag)) {
            RemoteContainerState.ABSENT -> throw ContainerException.NotFoundInProxmox
            RemoteContainerState.BUSY -> throw ContainerException.ContainerBusy
            RemoteContainerState.PRESENT -> Unit
        }

        translatingErrors {
            proxmoxClient.updateContainerConfig(
                authorization = authorization,
                node = findNode(vmid),
                vmid = vmid,
                request =
                    ProxmoxUpdateContainerConfigRequest(
                        cores = cpu?.toProxmox()?.cores,
                        memory = memory?.toProxmox()?.mb,
                        swap = swap?.toProxmox()?.mb,
                    ),
            )
        }
    }

    override fun addContainerIp(
        vmid: Int,
        tag: String,
        reservedIps: Set<String>,
    ) {
        when (inspect(vmid, tag)) {
            RemoteContainerState.ABSENT -> throw ContainerException.NotFoundInProxmox
            RemoteContainerState.BUSY -> throw ContainerException.ContainerBusy
            RemoteContainerState.PRESENT -> Unit
        }

        translatingErrors {
            val vms = proxmoxClient.getVms(authorization).data
            val node = vms.first { it.vmid == vmid }.node
            val config = proxmoxClient.getContainerConfig(authorization, node, vmid).data
            val index =
                (0 until MAX_NETWORK_COUNT).firstOrNull { "net$it" !in config }
                    ?: throw ContainerException.IpLimitExceeded
            val ip = findAvailableIp(vms, reservedIps)
            val network =
                "name=eth$index,bridge=${proxmoxProperties.bridge}," +
                    "ip=$ip/${proxmoxProperties.subnetPrefix},firewall=1"

            proxmoxClient.addContainerNetwork(
                authorization = authorization,
                node = node,
                vmid = vmid,
                network = mapOf("net$index" to network, "digest" to config["digest"].toString()),
            )
        }
    }

    override fun deleteContainer(
        vmid: Int,
        tag: String,
    ) {
        when (inspect(vmid, tag)) {
            RemoteContainerState.ABSENT -> return
            RemoteContainerState.BUSY -> throw ContainerException.ContainerBusy
            RemoteContainerState.PRESENT -> Unit
        }

        translatingErrors {
            val node = findNode(vmid)
            awaitTask(node, proxmoxClient.deleteContainer(authorization, node, vmid).data)
        }
    }

    private fun findNode(vmid: Int): String =
        proxmoxClient
            .getVms(authorization)
            .data
            .first { it.vmid == vmid }
            .node

    private fun awaitTask(
        node: String,
        upid: String,
    ) {
        val deadline = System.currentTimeMillis() + proxmoxProperties.taskTimeoutMillis

        while (System.currentTimeMillis() < deadline) {
            val status =
                try {
                    proxmoxClient.getTaskStatus(authorization, node, upid).data
                } catch (e: FeignException) {
                    null
                }

            if (status?.status == "stopped") {
                val exitStatus = status.exitstatus.orEmpty()
                if (exitStatus == "OK" || exitStatus.startsWith("WARNINGS")) return
                throw ContainerException.TaskFailed
            }

            Thread.sleep(proxmoxProperties.taskPollIntervalMillis)
        }

        throw ContainerException.TaskTimedOut
    }

    override fun inspect(
        vmid: Int,
        tag: String,
    ): RemoteContainerState {
        requireConfigured()

        return translatingErrors {
            val vm = proxmoxClient.getVms(authorization).data.find { it.vmid == vmid }
            if (vm == null) {
                if (isVmidFree(vmid)) RemoteContainerState.ABSENT else RemoteContainerState.BUSY
            } else if (vm.type != "lxc") {
                RemoteContainerState.ABSENT
            } else {
                val config = proxmoxClient.getContainerConfig(authorization, vm.node, vmid).data
                when {
                    config["lock"] != null -> RemoteContainerState.BUSY
                    tag in config["tags"]?.toString().orEmpty().split(";", ",", " ") -> RemoteContainerState.PRESENT
                    else -> RemoteContainerState.ABSENT
                }
            }
        }
    }

    private fun isVmidFree(vmid: Int): Boolean =
        try {
            proxmoxClient.checkVmid(authorization, vmid)
            true
        } catch (e: FeignException.BadRequest) {
            false
        }

    private fun requireConfigured() {
        val required =
            with(proxmoxProperties) { listOf(tokenId, tokenSecret, gateway, ipRangeStart, ipRangeEnd) }

        if (required.any { it.isBlank() } || proxmoxProperties.subnetPrefix !in 1..32) {
            throw ContainerException.ProxmoxUnavailable
        }
    }

    private fun <T> translatingErrors(block: () -> T): T =
        try {
            block()
        } catch (e: FeignException) {
            throw if (e.status() > 0) ContainerException.ProxmoxError else ContainerException.ProxmoxUnavailable
        }

    private fun findLeastUsedNode(ostemplate: String): String =
        proxmoxClient
            .getNodes(authorization)
            .data
            .filter { it.status == "online" && it.mem != null && it.maxmem != null }
            .sortedBy { it.mem!!.toDouble() / it.maxmem!! }
            .firstOrNull { node ->
                proxmoxClient
                    .getTemplates(authorization, node.node, proxmoxProperties.templateStorage)
                    .data
                    .any { it.volid == ostemplate }
            }?.node
            ?: throw ContainerException.NoAvailableNode

    private fun findAvailableIp(
        vms: List<ProxmoxVm>,
        reservedIps: Set<String>,
    ): String {
        val usedIps = findUsedIps(vms) + reservedIps

        return (proxmoxProperties.ipRangeStart.toIpNumber()..proxmoxProperties.ipRangeEnd.toIpNumber())
            .asSequence()
            .map { it.toIpAddress() }
            .firstOrNull { it !in usedIps }
            ?: throw ContainerException.NoAvailableIp
    }

    private fun findUsedIps(vms: List<ProxmoxVm>): Set<String> =
        vms
            .filter { it.type == "lxc" }
            .flatMap { vm ->
                proxmoxClient
                    .getContainerConfig(authorization, vm.node, vm.vmid)
                    .data
                    .filterKeys { it.startsWith("net") }
                    .values
            }.mapNotNull { network ->
                network
                    .toString()
                    .split(",")
                    .find { it.startsWith("ip=") }
                    ?.removePrefix("ip=")
                    ?.substringBefore("/")
            }.toSet()

    private fun String.toIpNumber(): Long = split(".").fold(0L) { number, octet -> number * 256 + octet.toLong() }

    private fun Long.toIpAddress(): String = listOf(24, 16, 8, 0).joinToString(".") { ((this shr it) and 255).toString() }
}
