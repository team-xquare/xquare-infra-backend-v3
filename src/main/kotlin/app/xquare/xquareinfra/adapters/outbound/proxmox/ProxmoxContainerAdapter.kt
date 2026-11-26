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

        proxmoxClient.createContainer(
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
        )

        return vmid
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
}
