package app.xquare.xquareinfra.infrastructure.proxmox.dtos

enum class ProxmoxContainerCpu(
    val cores: Int,
) {
    CORE_1(1),
    CORE_2(2),
    CORE_4(4),
}
