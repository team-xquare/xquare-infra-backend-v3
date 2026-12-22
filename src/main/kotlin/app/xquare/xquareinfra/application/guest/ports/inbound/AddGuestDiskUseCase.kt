package app.xquare.xquareinfra.application.guest.ports.inbound

import app.xquare.xquareinfra.domain.guest.GuestDisk
import app.xquare.xquareinfra.domain.user.User

data class AddGuestDiskCommand(
    val user: User,
    val vmid: Int,
    val sizeGib: Int,
    /** LXC는 필수, QEMU는 게스트 안에서 직접 마운트하므로 null이어야 한다. */
    val mountPath: String?,
)

data class AddGuestDiskResult(
    val disk: GuestDisk,
)

interface AddGuestDiskUseCase {
    fun addDisk(command: AddGuestDiskCommand): AddGuestDiskResult
}
