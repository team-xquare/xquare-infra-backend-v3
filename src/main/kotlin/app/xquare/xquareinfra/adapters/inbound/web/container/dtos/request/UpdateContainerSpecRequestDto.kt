package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.request

import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerCpuDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerMemoryDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerSwapDto

data class UpdateContainerSpecRequestDto(
    val cpu: ContainerCpuDto?,
    val memory: ContainerMemoryDto?,
    val swap: ContainerSwapDto?,
)
