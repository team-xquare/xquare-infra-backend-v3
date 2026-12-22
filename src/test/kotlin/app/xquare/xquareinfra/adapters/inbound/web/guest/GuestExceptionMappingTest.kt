package app.xquare.xquareinfra.adapters.inbound.web.guest

import app.xquare.xquareinfra.application.guest.GuestException
import app.xquare.xquareinfra.infrastructure.web.exception.GlobalExceptionHandler
import com.fasterxml.jackson.databind.ObjectMapper
import kotlin.test.Test
import kotlin.test.assertEquals

class GuestExceptionMappingTest {
    @Test
    fun `전역 핸들러가 게스트 예외를 상태와 코드로 바꾼다`() {
        val expected =
            mapOf(
                GuestException.GuestNotFound to (404 to "GUEST_NOT_FOUND"),
                GuestException.InvalidMountPath to (400 to "GUEST_INVALID_MOUNT_PATH"),
                GuestException.DiskQuotaExceeded to (409 to "GUEST_DISK_QUOTA_EXCEEDED"),
                GuestException.GuestQuotaExceeded to (409 to "GUEST_QUOTA_EXCEEDED"),
                GuestException.RestoreInProgress to (409 to "GUEST_RESTORE_IN_PROGRESS"),
                GuestException.RestoreUnconfirmed to (409 to "GUEST_RESTORE_UNCONFIRMED"),
                GuestException.GuestRunning to (409 to "GUEST_RUNNING"),
                GuestException.ProxmoxRejected to (409 to "GUEST_PROXMOX_REJECTED"),
                GuestException.ProxmoxUnavailable to (503 to "GUEST_PROXMOX_UNAVAILABLE"),
                GuestException.OutcomeUnknown to (503 to "GUEST_OUTCOME_UNKNOWN"),
                GuestException.BackupNotFound to (404 to "GUEST_BACKUP_NOT_FOUND"),
                GuestException.BackupInProgress to (409 to "GUEST_BACKUP_IN_PROGRESS"),
                GuestException.BackupNotConfigured to (503 to "GUEST_BACKUP_NOT_CONFIGURED"),
            )
        for ((exception, answer) in expected) {
            val response = GlobalExceptionHandler().handleUseCaseException(exception)
            assertEquals(answer.first, response.statusCode.value())
            assertEquals(true, answer.second in ObjectMapper().writeValueAsString(response.body))
        }
    }
}
