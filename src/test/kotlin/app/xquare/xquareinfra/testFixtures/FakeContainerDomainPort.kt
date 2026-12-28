package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.container.ports.outbound.ContainerDomainPort

class FakeContainerDomainPort : ContainerDomainPort {
    var connectFailure: Exception? = null
    var existingProxyHostId: Long? = null
    val connected = mutableListOf<Pair<String, String>>()
    val disconnected = mutableListOf<Long>()

    override fun connectDomain(
        subdomain: String,
        ip: String,
        port: Int,
    ): Long {
        connectFailure?.let { throw it }
        connected += subdomain to ip
        return 7
    }

    override fun findProxyHostId(subdomain: String): Long? = existingProxyHostId

    override fun disconnectDomain(proxyHostId: Long) {
        disconnected += proxyHostId
    }
}
