package app.xquare.xquareinfra.infrastructure.proxmox.dtos

data class ProxmoxNode(
    val node: String,
    val status: String,
    val mem: Long?,
    val maxmem: Long?,
)
