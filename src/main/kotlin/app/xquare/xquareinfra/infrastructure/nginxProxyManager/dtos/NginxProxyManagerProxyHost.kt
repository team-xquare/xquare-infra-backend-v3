package app.xquare.xquareinfra.infrastructure.nginxProxyManager.dtos

import com.fasterxml.jackson.annotation.JsonProperty

data class NginxProxyManagerProxyHost(
    val id: Long,
    @JsonProperty("domain_names")
    val domainNames: List<String> = emptyList(),
)
