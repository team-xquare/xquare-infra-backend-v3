package app.xquare.xquareinfra.application.container

import app.xquare.xquareinfra.application.global.exception.UseCaseException

sealed class ContainerException : UseCaseException() {
    data object NoAvailableNode : ContainerException()

    data object NoAvailableIp : ContainerException()

    data object TaskFailed : ContainerException()

    data object TaskTimedOut : ContainerException()

    data object ContainerBusy : ContainerException()

    data object DomainAlreadyExists : ContainerException()

    data object DomainNotFound : ContainerException()

    data object DomainLimitExceeded : ContainerException()

    data object DomainError : ContainerException()

    data object DomainUnavailable : ContainerException()

    data object IpLimitExceeded : ContainerException()

    data object NotFoundInProxmox : ContainerException()

    data object ProxmoxError : ContainerException()

    data object ProxmoxUnavailable : ContainerException()

    data object QuotaExceeded : ContainerException()

    data object CreationInProgress : ContainerException()
}
