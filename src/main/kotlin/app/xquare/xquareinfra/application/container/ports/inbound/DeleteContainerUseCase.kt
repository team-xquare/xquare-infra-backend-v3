package app.xquare.xquareinfra.application.container.ports.inbound

import app.xquare.xquareinfra.domain.user.User

data class DeleteContainerCommand(
    val user: User,
    val containerId: Long,
)

data object DeleteContainerResult

interface DeleteContainerUseCase {
    fun deleteContainer(command: DeleteContainerCommand): DeleteContainerResult
}
