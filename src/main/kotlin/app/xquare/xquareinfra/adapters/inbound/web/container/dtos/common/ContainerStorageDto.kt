package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common

import app.xquare.xquareinfra.domain.container.ContainerStorage
import com.fasterxml.jackson.annotation.JsonValue

enum class ContainerStorageDto(
    @JsonValue val value: String,
) {
    GB_10("10gb"),
    GB_20("20gb"),
    GB_50("50gb"),
}

fun ContainerStorage.toDto(): ContainerStorageDto =
    when (this) {
        ContainerStorage.GB_10 -> ContainerStorageDto.GB_10
        ContainerStorage.GB_20 -> ContainerStorageDto.GB_20
        ContainerStorage.GB_50 -> ContainerStorageDto.GB_50
    }

fun ContainerStorageDto.toDomain(): ContainerStorage =
    when (this) {
        ContainerStorageDto.GB_10 -> ContainerStorage.GB_10
        ContainerStorageDto.GB_20 -> ContainerStorage.GB_20
        ContainerStorageDto.GB_50 -> ContainerStorage.GB_50
    }
