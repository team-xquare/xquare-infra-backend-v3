package app.xquare.xquareinfra.infrastructure.proxmox

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "proxmox")
data class ProxmoxProperties(
    val url: String,
    val tokenId: String,
    val tokenSecret: String,
    val caCert: String = "",
    val templateStorage: String = "local",
    val diskStorage: String = "local-lvm",
    val bridge: String = "vmbr0",
    val gateway: String = "",
    val subnetPrefix: Int = 0,
    val ipRangeStart: String = "",
    val ipRangeEnd: String = "",
    val taskPollIntervalMillis: Long = 1_000,
    val taskTimeoutMillis: Long = 60_000,
)
