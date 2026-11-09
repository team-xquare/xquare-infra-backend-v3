package app.xquare.xquareinfra.adapters.inbound.web.container.errorCode

import app.xquare.xquareinfra.application.container.ContainerException
import app.xquare.xquareinfra.infrastructure.web.toWrappedDto
import org.springframework.http.ResponseEntity

object ContainerExceptionMapper {
    fun toResponseEntity(ex: ContainerException): ResponseEntity<Any> =
        when (ex) {
            is ContainerException.NoAvailableNode ->
                ResponseEntity.internalServerError().body(ContainerErrorCode.NO_AVAILABLE_NODE.toWrappedDto())
        }
}
