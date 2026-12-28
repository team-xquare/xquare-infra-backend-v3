package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.response

import app.xquare.xquareinfra.infrastructure.web.dto.SuccessResponseDto

data class CreateContainerResponseDto(
    val containerId: Long,
) : SuccessResponseDto
