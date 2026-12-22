package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.adapters.outbound.proxmox.mappers.toProxmox
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerProvisionPort
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxClient
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxProperties
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxCreateContainerRequest
import org.springframework.stereotype.Component

@Component
class ProxmoxContainerAdapter(
    private val proxmoxClient: ProxmoxClient,
    private val proxmoxProperties: ProxmoxProperties,
) : ContainerProvisionPort {
    private val networkLock = Any()

    override fun createContainer(
        teamId: Long,
        name: String,
        spec: ContainerSpec,
        sshPublicKey: String,
    ): Int {
        val node = findLeastUsedNode()

        synchronized(networkLock) {
            val vmid =
                proxmoxClient
                    .getNextVmid(
                        authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
                    ).data
            val ip = findAvailableIp()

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
                                net0 =
                                    "name=eth0,bridge=${proxmoxProperties.bridge},ip=$ip/${proxmoxProperties.subnetPrefix}," +
                                        "gw=${proxmoxProperties.gateway}",
                                sshPublicKeys = sshPublicKey,
                                tags = "xquare;team-$teamId",
                            ),
                    ).data

            awaitTask(node, upid)

            return vmid
        }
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

    private fun findAvailableIp(): String {
        val usedIps = findUsedIps()

        return (proxmoxProperties.ipRangeStart.toIpNumber()..proxmoxProperties.ipRangeEnd.toIpNumber())
            .asSequence()
            .map { it.toIpAddress() }
            .firstOrNull { it !in usedIps }
            ?: throw ProxmoxException.NoAvailableIp()
    }

    private fun findUsedIps(): Set<String> =
        proxmoxClient
            .getVms(
                authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
            ).data
            .filter { it.type == "lxc" }
            .flatMap { vm ->
                proxmoxClient
                    .getContainerConfig(
                        authorization = "PVEAPIToken=${proxmoxProperties.tokenId}=${proxmoxProperties.tokenSecret}",
                        node = vm.node,
                        vmid = vm.vmid,
                    ).data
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
