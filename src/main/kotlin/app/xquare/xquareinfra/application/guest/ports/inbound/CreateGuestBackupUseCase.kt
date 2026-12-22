package app.xquare.xquareinfra.application.guest.ports.inbound

import app.xquare.xquareinfra.domain.user.User

data class CreateGuestBackupCommand(
    val user: User,
    val vmid: Int,
)

data class CreateGuestBackupResult(
    val taskId: String,
)

interface CreateGuestBackupUseCase {
    /** 백업을 시작만 한다. 끝났는지는 GetGuestTaskUseCase로 확인한다. */
    fun createBackup(command: CreateGuestBackupCommand): CreateGuestBackupResult
}
