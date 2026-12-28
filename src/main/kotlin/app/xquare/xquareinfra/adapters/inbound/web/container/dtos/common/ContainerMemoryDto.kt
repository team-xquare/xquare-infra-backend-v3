package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common

import app.xquare.xquareinfra.domain.container.ContainerMemory
import com.fasterxml.jackson.annotation.JsonValue

enum class ContainerMemoryDto(
    @JsonValue val value: String,
) {
    MB_512("512mb"),
    GB_1("1gb"),
    GB_2("2gb"),
    GB_4("4gb"),
    GB_8("8gb"),
}

fun ContainerMemory.toDto(): ContainerMemoryDto =
    when (this) {
        ContainerMemory.MB_512 -> ContainerMemoryDto.MB_512
        ContainerMemory.GB_1 -> ContainerMemoryDto.GB_1
        ContainerMemory.GB_2 -> ContainerMemoryDto.GB_2
        ContainerMemory.GB_4 -> ContainerMemoryDto.GB_4
        ContainerMemory.GB_8 -> ContainerMemoryDto.GB_8
    }

fun ContainerMemoryDto.toDomain(): ContainerMemory =
    when (this) {
        ContainerMemoryDto.MB_512 -> ContainerMemory.MB_512
        ContainerMemoryDto.GB_1 -> ContainerMemory.GB_1
        ContainerMemoryDto.GB_2 -> ContainerMemory.GB_2
        ContainerMemoryDto.GB_4 -> ContainerMemory.GB_4
        ContainerMemoryDto.GB_8 -> ContainerMemory.GB_8
    }
