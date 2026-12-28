package app.xquare.xquareinfra.infrastructure.proxmox.dtos

enum class ProxmoxContainerOs(
    val template: String,
) {
    UBUNTU_24_04("ubuntu-24.04-standard_24.04-2_amd64.tar.zst"),
    DEBIAN_12("debian-12-standard_12.7-1_amd64.tar.zst"),
}
