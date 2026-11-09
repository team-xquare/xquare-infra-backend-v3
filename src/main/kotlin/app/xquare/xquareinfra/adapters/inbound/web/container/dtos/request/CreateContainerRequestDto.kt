package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.request

import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerCpuDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerMemoryDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerOsDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerStorageDto
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

data class CreateContainerRequestDto(
    val teamId: Long,
    @field:Size(min = 3, max = 45)
    @field:Pattern(regexp = "^[a-z0-9]([a-z0-9-]*[a-z0-9])?$")
    val name: String,
    val os: ContainerOsDto,
    val cpu: ContainerCpuDto,
    val memory: ContainerMemoryDto,
    val storage: ContainerStorageDto,
    @field:NotBlank
    val sshPublicKey: String,
)
