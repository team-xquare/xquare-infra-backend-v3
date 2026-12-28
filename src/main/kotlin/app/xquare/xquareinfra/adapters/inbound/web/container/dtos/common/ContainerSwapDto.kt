package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common

import app.xquare.xquareinfra.domain.container.ContainerSwap
import com.fasterxml.jackson.annotation.JsonValue

enum class ContainerSwapDto(
    @JsonValue val value: String,
) {
    NONE("none"),
    MB_512("512mb"),
    GB_1("1gb"),
    GB_2("2gb"),
}

fun ContainerSwap.toDto(): ContainerSwapDto =
    when (this) {
        ContainerSwap.NONE -> ContainerSwapDto.NONE
        ContainerSwap.MB_512 -> ContainerSwapDto.MB_512
        ContainerSwap.GB_1 -> ContainerSwapDto.GB_1
        ContainerSwap.GB_2 -> ContainerSwapDto.GB_2
    }

fun ContainerSwapDto.toDomain(): ContainerSwap =
    when (this) {
        ContainerSwapDto.NONE -> ContainerSwap.NONE
        ContainerSwapDto.MB_512 -> ContainerSwap.MB_512
        ContainerSwapDto.GB_1 -> ContainerSwap.GB_1
        ContainerSwapDto.GB_2 -> ContainerSwap.GB_2
    }
