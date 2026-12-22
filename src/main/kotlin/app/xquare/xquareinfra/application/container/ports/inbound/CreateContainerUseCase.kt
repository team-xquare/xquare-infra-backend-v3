package app.xquare.xquareinfra.application.container.ports.inbound

import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.user.User

data class CreateContainerCommand(
    val user: User,
    val teamId: Long,
    val name: String,
    val spec: ContainerSpec,
    val sshPublicKey: String,
)

data class CreateContainerResult(
    val containerId: Long,
)

interface CreateContainerUseCase {
    fun createContainer(command: CreateContainerCommand): CreateContainerResult
}
