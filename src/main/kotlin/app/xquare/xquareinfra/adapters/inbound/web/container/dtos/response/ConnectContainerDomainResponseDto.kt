package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.response

import app.xquare.xquareinfra.infrastructure.web.dto.SuccessResponseDto

data class ConnectContainerDomainResponseDto(
    val containerDomainId: Long,
) : SuccessResponseDto
