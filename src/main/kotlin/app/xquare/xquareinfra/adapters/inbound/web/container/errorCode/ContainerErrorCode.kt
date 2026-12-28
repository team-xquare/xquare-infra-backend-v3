package app.xquare.xquareinfra.adapters.inbound.web.container.errorCode

import app.xquare.xquareinfra.infrastructure.web.ErrorCode

enum class ContainerErrorCode(
    override val value: String,
) : ErrorCode {
    NO_AVAILABLE_NODE("NO_AVAILABLE_NODE"),
    NO_AVAILABLE_IP("NO_AVAILABLE_IP"),
    PROXMOX_TASK_FAILED("PROXMOX_TASK_FAILED"),
    PROXMOX_TASK_TIMED_OUT("PROXMOX_TASK_TIMED_OUT"),
    CONTAINER_BUSY("CONTAINER_BUSY"),
    PROXMOX_ERROR("PROXMOX_ERROR"),
    PROXMOX_UNAVAILABLE("PROXMOX_UNAVAILABLE"),
    CONTAINER_QUOTA_EXCEEDED("CONTAINER_QUOTA_EXCEEDED"),
    CONTAINER_CREATION_IN_PROGRESS("CONTAINER_CREATION_IN_PROGRESS"),
}
