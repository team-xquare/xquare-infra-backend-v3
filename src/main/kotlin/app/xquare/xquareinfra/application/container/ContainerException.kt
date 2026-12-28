package app.xquare.xquareinfra.application.container

import app.xquare.xquareinfra.application.global.exception.UseCaseException

sealed class ContainerException : UseCaseException() {
    data object NoAvailableNode : ContainerException()

    data object TaskFailed : ContainerException()

    data object TaskTimedOut : ContainerException()

    data object NotFoundInProxmox : ContainerException()

    data object IpLimitExceeded : ContainerException()

    data object IpNotAssigned : ContainerException()

    data object DomainAlreadyExists : ContainerException()

    data object DomainNotFound : ContainerException()

    data object QuotaExceeded : ContainerException()

    data object CreationInProgress : ContainerException()
}
