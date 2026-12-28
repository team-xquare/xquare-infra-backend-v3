package app.xquare.xquareinfra.application.container.ports.inbound

import app.xquare.xquareinfra.domain.user.User

data class AddContainerIpCommand(
    val user: User,
    val containerId: Long,
)

data object AddContainerIpResult

interface AddContainerIpUseCase {
    fun addContainerIp(command: AddContainerIpCommand): AddContainerIpResult
}
