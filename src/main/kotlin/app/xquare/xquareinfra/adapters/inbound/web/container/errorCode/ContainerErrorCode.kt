package app.xquare.xquareinfra.adapters.inbound.web.container.errorCode

import app.xquare.xquareinfra.infrastructure.web.ErrorCode

enum class ContainerErrorCode(
    override val value: String,
) : ErrorCode {
    NO_AVAILABLE_NODE("NO_AVAILABLE_NODE"),
}
