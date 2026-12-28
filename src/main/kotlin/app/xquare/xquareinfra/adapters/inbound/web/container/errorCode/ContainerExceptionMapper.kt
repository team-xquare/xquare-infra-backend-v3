package app.xquare.xquareinfra.adapters.inbound.web.container.errorCode

import app.xquare.xquareinfra.application.container.ContainerException
import app.xquare.xquareinfra.infrastructure.web.toWrappedDto
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity

object ContainerExceptionMapper {
    fun toResponseEntity(ex: ContainerException): ResponseEntity<Any> =
        when (ex) {
            is ContainerException.NoAvailableNode ->
                ResponseEntity.internalServerError().body(ContainerErrorCode.NO_AVAILABLE_NODE.toWrappedDto())
            is ContainerException.NoAvailableIp ->
                ResponseEntity.internalServerError().body(ContainerErrorCode.NO_AVAILABLE_IP.toWrappedDto())
            is ContainerException.TaskFailed ->
                ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(ContainerErrorCode.PROXMOX_TASK_FAILED.toWrappedDto())
            is ContainerException.TaskTimedOut ->
                ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(ContainerErrorCode.PROXMOX_TASK_TIMED_OUT.toWrappedDto())
            is ContainerException.NotFoundInProxmox ->
                ResponseEntity.status(HttpStatus.NOT_FOUND).body(ContainerErrorCode.CONTAINER_NOT_FOUND_IN_PROXMOX.toWrappedDto())
            is ContainerException.IpLimitExceeded ->
                ResponseEntity.badRequest().body(ContainerErrorCode.IP_LIMIT_EXCEEDED.toWrappedDto())
            is ContainerException.DomainAlreadyExists ->
                ResponseEntity.badRequest().body(ContainerErrorCode.DOMAIN_ALREADY_EXISTS.toWrappedDto())
            is ContainerException.DomainNotFound ->
                ResponseEntity.status(HttpStatus.NOT_FOUND).body(ContainerErrorCode.DOMAIN_NOT_FOUND.toWrappedDto())
            is ContainerException.DomainLimitExceeded ->
                ResponseEntity.badRequest().body(ContainerErrorCode.DOMAIN_LIMIT_EXCEEDED.toWrappedDto())
            is ContainerException.DomainError ->
                ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(ContainerErrorCode.DOMAIN_ERROR.toWrappedDto())
            is ContainerException.DomainUnavailable ->
                ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ContainerErrorCode.DOMAIN_UNAVAILABLE.toWrappedDto())
            is ContainerException.ContainerBusy ->
                ResponseEntity.status(HttpStatus.CONFLICT).body(ContainerErrorCode.CONTAINER_BUSY.toWrappedDto())
            is ContainerException.ProxmoxError ->
                ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(ContainerErrorCode.PROXMOX_ERROR.toWrappedDto())
            is ContainerException.ProxmoxUnavailable ->
                ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ContainerErrorCode.PROXMOX_UNAVAILABLE.toWrappedDto())
            is ContainerException.QuotaExceeded ->
                ResponseEntity.status(HttpStatus.CONFLICT).body(ContainerErrorCode.CONTAINER_QUOTA_EXCEEDED.toWrappedDto())
            is ContainerException.CreationInProgress ->
                ResponseEntity.status(HttpStatus.CONFLICT).body(ContainerErrorCode.CONTAINER_CREATION_IN_PROGRESS.toWrappedDto())
        }
}
