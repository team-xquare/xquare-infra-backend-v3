package app.xquare.xquareinfra.application.guest.ports.inbound

import app.xquare.xquareinfra.domain.guest.GuestBackup
import app.xquare.xquareinfra.domain.user.User

data class ListGuestBackupsQuery(
    val user: User,
    val vmid: Int,
)

data class ListGuestBackupsResult(
    /** 최신순 */
    val backups: List<GuestBackup>,
)

interface ListGuestBackupsUseCase {
    fun listBackups(query: ListGuestBackupsQuery): ListGuestBackupsResult
}
