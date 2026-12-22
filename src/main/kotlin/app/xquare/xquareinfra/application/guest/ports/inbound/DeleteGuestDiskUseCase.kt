package app.xquare.xquareinfra.application.guest.ports.inbound

import app.xquare.xquareinfra.domain.user.User

data class DeleteGuestDiskCommand(
    val user: User,
    val vmid: Int,
    val slot: String,
)

object DeleteGuestDiskResult

interface DeleteGuestDiskUseCase {
    /** 볼륨까지 지운다. 되돌릴 수 없다. */
    fun deleteDisk(command: DeleteGuestDiskCommand): DeleteGuestDiskResult
}
