package app.xquare.xquareinfra.infrastructure.nginxProxyManager.dtos

data class NginxProxyManagerTokenRequest(
    val identity: String,
    val secret: String,
)
