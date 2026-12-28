package app.xquare.xquareinfra.infrastructure.proxmox.dtos

enum class ProxmoxContainerSwap(
    val mb: Int,
) {
    NONE(0),
    MB_512(512),
    GB_1(1024),
    GB_2(2048),
}
