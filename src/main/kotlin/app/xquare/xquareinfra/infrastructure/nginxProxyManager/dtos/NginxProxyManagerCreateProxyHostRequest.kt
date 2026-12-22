package app.xquare.xquareinfra.infrastructure.nginxProxyManager.dtos

import com.fasterxml.jackson.annotation.JsonProperty

data class NginxProxyManagerCreateProxyHostRequest(
    @JsonProperty("domain_names")
    val domainNames: List<String>,
    @JsonProperty("forward_scheme")
    val forwardScheme: String = "http",
    @JsonProperty("forward_host")
    val forwardHost: String,
    @JsonProperty("forward_port")
    val forwardPort: Int,
    @JsonProperty("certificate_id")
    val certificateId: Long,
    @JsonProperty("ssl_forced")
    val sslForced: Boolean,
    @JsonProperty("block_exploits")
    val blockExploits: Boolean = true,
    @JsonProperty("allow_websocket_upgrade")
    val allowWebsocketUpgrade: Boolean = true,
)
