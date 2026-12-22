package app.xquare.xquareinfra.application.guest.ports.inbound

import app.xquare.xquareinfra.domain.user.User

data class RestoreGuestBackupCommand(
    val user: User,
    val vmid: Int,
    val backupId: String,
)

data class RestoreGuestBackupResult(
    /** 복원으로 만들어지는 새 게스트. 작업 상태도 이 VMID로 조회한다. */
    val vmid: Int,
    val taskId: String,
)

interface RestoreGuestBackupUseCase {
    /** 원본은 그대로 두고 새 게스트로 복원을 시작한다. 새 게스트는 꺼진 채로 만들어진다. */
    fun restoreBackup(command: RestoreGuestBackupCommand): RestoreGuestBackupResult
}
