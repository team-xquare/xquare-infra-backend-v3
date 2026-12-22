package app.xquare.xquareinfra.application.container.ports.inbound

import app.xquare.xquareinfra.domain.user.User

data class DisconnectContainerDomainCommand(
    val user: User,
    val containerId: Long,
    val containerDomainId: Long,
)

data object DisconnectContainerDomainResult

interface DisconnectContainerDomainUseCase {
    fun disconnectContainerDomain(command: DisconnectContainerDomainCommand): DisconnectContainerDomainResult
}
