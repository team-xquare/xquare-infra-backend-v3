package app.xquare.xquareinfra.infrastructure.proxmox.dtos

data class ProxmoxVm(
    val vmid: Int,
    val node: String,
    val type: String,
)
