package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.container.ports.outbound.ContainerDomainPort

class FakeContainerDomainPort : ContainerDomainPort {
    val disconnected = mutableListOf<Long>()

    override fun connectDomain(
        subdomain: String,
        ip: String,
        port: Int,
    ): Long = 7

    override fun disconnectDomain(proxyHostId: Long) {
        disconnected += proxyHostId
    }
}
