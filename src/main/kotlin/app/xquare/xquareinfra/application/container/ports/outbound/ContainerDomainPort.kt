package app.xquare.xquareinfra.application.container.ports.outbound

interface ContainerDomainPort {
    fun connectDomain(
        subdomain: String,
        ip: String,
        port: Int,
    ): Long

    fun findProxyHostId(subdomain: String): Long?

    fun disconnectDomain(proxyHostId: Long)
}
