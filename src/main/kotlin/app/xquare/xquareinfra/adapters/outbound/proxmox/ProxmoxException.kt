package app.xquare.xquareinfra.adapters.outbound.proxmox

sealed class ProxmoxException : Exception() {
    class NoAvailableNode : ProxmoxException()
}
