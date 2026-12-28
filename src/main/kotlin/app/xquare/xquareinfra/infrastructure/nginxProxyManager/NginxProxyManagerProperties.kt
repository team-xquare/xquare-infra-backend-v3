package app.xquare.xquareinfra.infrastructure.nginxProxyManager

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "nginx-proxy-manager")
data class NginxProxyManagerProperties(
    val url: String,
    val identity: String = "",
    val secret: String = "",
    val baseDomain: String = "",
    val certificateId: Long = 0,
)
