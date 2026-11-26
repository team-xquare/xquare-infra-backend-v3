package app.xquare.xquareinfra.application.container.ports.inbound

import app.xquare.xquareinfra.domain.container.ContainerCpu
import app.xquare.xquareinfra.domain.container.ContainerMemory
import app.xquare.xquareinfra.domain.container.ContainerSwap
import app.xquare.xquareinfra.domain.user.User

data class UpdateContainerSpecCommand(
    val user: User,
    val containerId: Long,
    val cpu: ContainerCpu?,
    val memory: ContainerMemory?,
    val swap: ContainerSwap?,
)

data object UpdateContainerSpecResult

interface UpdateContainerSpecUseCase {
    fun updateContainerSpec(command: UpdateContainerSpecCommand): UpdateContainerSpecResult
}
