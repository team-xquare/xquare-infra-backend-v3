package app.xquare.xquareinfra.adapters.outbound.proxmox

sealed class ProxmoxException : Exception() {
    class NoAvailableNode : ProxmoxException()

    class TaskFailed : ProxmoxException()

    class TaskTimedOut : ProxmoxException()

    class ContainerNotFound : ProxmoxException()

    class NetworkLimitExceeded : ProxmoxException()
}
