package app.xquare.xquareinfra.application.guest.ports.inbound

import app.xquare.xquareinfra.domain.guest.GuestDisk
import app.xquare.xquareinfra.domain.user.User

data class ListGuestDisksQuery(
    val user: User,
    val vmid: Int,
)

data class ListGuestDisksResult(
    val disks: List<GuestDisk>,
)

interface ListGuestDisksUseCase {
    fun listDisks(query: ListGuestDisksQuery): ListGuestDisksResult
}
