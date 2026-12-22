package app.xquare.xquareinfra.application.container.ports.inbound

import app.xquare.xquareinfra.domain.user.User

data class ConnectContainerDomainCommand(
    val user: User,
    val containerId: Long,
    val subdomain: String,
    val port: Int,
)

data class ConnectContainerDomainResult(
    val containerDomainId: Long,
)

interface ConnectContainerDomainUseCase {
    fun connectContainerDomain(command: ConnectContainerDomainCommand): ConnectContainerDomainResult
}
