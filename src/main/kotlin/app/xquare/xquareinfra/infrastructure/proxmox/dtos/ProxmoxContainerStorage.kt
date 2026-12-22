package app.xquare.xquareinfra.infrastructure.proxmox.dtos

enum class ProxmoxContainerStorage(
    val gb: Int,
) {
    GB_10(10),
    GB_20(20),
    GB_50(50),
}
