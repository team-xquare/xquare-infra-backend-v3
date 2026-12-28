package app.xquare.xquareinfra.domain.container

data class ContainerDomain(
    val id: Long? = null,
    val container: Container,
    val subdomain: String,
    val port: Int,
    val proxyHostId: Long? = null,
)
