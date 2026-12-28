package app.xquare.xquareinfra.infrastructure.proxmox.dtos

data class ProxmoxTaskStatus(
    val status: String,
    val exitstatus: String?,
)
