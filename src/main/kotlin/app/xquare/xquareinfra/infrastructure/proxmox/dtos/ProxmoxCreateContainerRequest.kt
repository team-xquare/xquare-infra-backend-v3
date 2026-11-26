package app.xquare.xquareinfra.infrastructure.proxmox.dtos

import com.fasterxml.jackson.annotation.JsonProperty

data class ProxmoxCreateContainerRequest(
    val vmid: Int,
    val hostname: String,
    val ostemplate: String,
    val cores: Int,
    val memory: Int,
    val swap: Int,
    val rootfs: String,
    val net0: String,
    @JsonProperty("ssh-public-keys")
    val sshPublicKeys: String,
    val tags: String,
    val unprivileged: Int = 1,
    val start: Int = 1,
    val onboot: Int = 1,
)
