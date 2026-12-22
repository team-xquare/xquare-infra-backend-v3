package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common

import app.xquare.xquareinfra.domain.container.ContainerOs
import com.fasterxml.jackson.annotation.JsonValue

enum class ContainerOsDto(
    @JsonValue val value: String,
) {
    UBUNTU_24_04("ubuntu-24.04"),
    DEBIAN_12("debian-12"),
}

fun ContainerOs.toDto(): ContainerOsDto =
    when (this) {
        ContainerOs.UBUNTU_24_04 -> ContainerOsDto.UBUNTU_24_04
        ContainerOs.DEBIAN_12 -> ContainerOsDto.DEBIAN_12
    }

fun ContainerOsDto.toDomain(): ContainerOs =
    when (this) {
        ContainerOsDto.UBUNTU_24_04 -> ContainerOs.UBUNTU_24_04
        ContainerOsDto.DEBIAN_12 -> ContainerOs.DEBIAN_12
    }
