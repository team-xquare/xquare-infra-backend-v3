package app.xquare.xquareinfra.adapters.inbound.web.container.errorCode

import app.xquare.xquareinfra.infrastructure.web.ErrorCode

enum class ContainerErrorCode(
    override val value: String,
) : ErrorCode {
    NO_AVAILABLE_NODE("NO_AVAILABLE_NODE"),
    PROXMOX_TASK_FAILED("PROXMOX_TASK_FAILED"),
    PROXMOX_TASK_TIMED_OUT("PROXMOX_TASK_TIMED_OUT"),
    CONTAINER_NOT_FOUND_IN_PROXMOX("CONTAINER_NOT_FOUND_IN_PROXMOX"),
    IP_LIMIT_EXCEEDED("IP_LIMIT_EXCEEDED"),
    CONTAINER_QUOTA_EXCEEDED("CONTAINER_QUOTA_EXCEEDED"),
    CONTAINER_CREATION_IN_PROGRESS("CONTAINER_CREATION_IN_PROGRESS"),
}
