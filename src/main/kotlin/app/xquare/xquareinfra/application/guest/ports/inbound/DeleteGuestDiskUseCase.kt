package app.xquare.xquareinfra.application.guest.ports.inbound

import app.xquare.xquareinfra.domain.user.User

data class DeleteGuestDiskCommand(
    val user: User,
    val vmid: Int,
    /** 목록에서 받은 [app.xquare.xquareinfra.domain.guest.GuestDisk.id] */
    val diskId: String,
)

object DeleteGuestDiskResult

interface DeleteGuestDiskUseCase {
    /** 볼륨까지 지운다. 되돌릴 수 없다. */
    fun deleteDisk(command: DeleteGuestDiskCommand): DeleteGuestDiskResult
}
