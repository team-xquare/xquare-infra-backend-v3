package app.xquare.xquareinfra.adapters.inbound.web.container.dtos.request

import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

data class ConnectContainerDomainRequestDto(
    @field:Size(min = 1, max = 63)
    @field:Pattern(regexp = "^[a-z0-9]([a-z0-9-]*[a-z0-9])?$")
    val subdomain: String,
    @field:Min(1)
    @field:Max(65535)
    val port: Int,
)
