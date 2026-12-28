package app.xquare.xquareinfra.infrastructure.proxmox.dtos

import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ProxmoxUpdateContainerConfigRequest(
    val cores: Int? = null,
    val memory: Int? = null,
    val swap: Int? = null,
)
