package app.xquare.xquareinfra.infrastructure.proxmox.dtos

import com.fasterxml.jackson.annotation.JsonProperty

data class ProxmoxContainerInterface(
    val name: String,
    @JsonProperty("ip-addresses")
    val ipAddresses: List<ProxmoxIpAddress> = emptyList(),
)
