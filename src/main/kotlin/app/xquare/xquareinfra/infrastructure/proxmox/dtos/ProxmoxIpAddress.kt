package app.xquare.xquareinfra.infrastructure.proxmox.dtos

import com.fasterxml.jackson.annotation.JsonProperty

data class ProxmoxIpAddress(
    @JsonProperty("ip-address")
    val ipAddress: String,
    @JsonProperty("ip-address-type")
    val ipAddressType: String,
)
