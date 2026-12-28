package app.xquare.xquareinfra.infrastructure.proxmox.dtos

enum class ProxmoxContainerMemory(
    val mb: Int,
) {
    MB_512(512),
    GB_1(1024),
    GB_2(2048),
    GB_4(4096),
    GB_8(8192),
}
