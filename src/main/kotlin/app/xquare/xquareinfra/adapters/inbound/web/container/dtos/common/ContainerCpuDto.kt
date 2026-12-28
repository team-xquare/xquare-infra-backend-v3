package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common

import app.xquare.xquareinfra.domain.container.ContainerCpu
import com.fasterxml.jackson.annotation.JsonValue

enum class ContainerCpuDto(
    @JsonValue val value: String,
) {
    CORE_1("1core"),
    CORE_2("2core"),
    CORE_4("4core"),
}

fun ContainerCpu.toDto(): ContainerCpuDto =
    when (this) {
        ContainerCpu.CORE_1 -> ContainerCpuDto.CORE_1
        ContainerCpu.CORE_2 -> ContainerCpuDto.CORE_2
        ContainerCpu.CORE_4 -> ContainerCpuDto.CORE_4
    }

fun ContainerCpuDto.toDomain(): ContainerCpu =
    when (this) {
        ContainerCpuDto.CORE_1 -> ContainerCpu.CORE_1
        ContainerCpuDto.CORE_2 -> ContainerCpu.CORE_2
        ContainerCpuDto.CORE_4 -> ContainerCpu.CORE_4
    }
