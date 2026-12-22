package app.xquare.xquareinfra.adapters.inbound.web.guest.errorCode

import app.xquare.xquareinfra.application.guest.GuestException
import app.xquare.xquareinfra.infrastructure.web.toWrappedDto
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity

object GuestExceptionMapper {
    fun toResponseEntity(ex: GuestException): ResponseEntity<Any> {
        val (status, code) =
            when (ex) {
                is GuestException.GuestNotFound -> HttpStatus.NOT_FOUND to GuestErrorCode.GUEST_NOT_FOUND
                is GuestException.DiskNotFound -> HttpStatus.NOT_FOUND to GuestErrorCode.DISK_NOT_FOUND
                is GuestException.BackupNotFound -> HttpStatus.NOT_FOUND to GuestErrorCode.BACKUP_NOT_FOUND
                is GuestException.TaskNotFound -> HttpStatus.NOT_FOUND to GuestErrorCode.TASK_NOT_FOUND
                is GuestException.InvalidDiskSize -> HttpStatus.BAD_REQUEST to GuestErrorCode.INVALID_DISK_SIZE
                is GuestException.InvalidMountPath -> HttpStatus.BAD_REQUEST to GuestErrorCode.INVALID_MOUNT_PATH
                is GuestException.UnsupportedGuest -> HttpStatus.CONFLICT to GuestErrorCode.UNSUPPORTED_GUEST
                is GuestException.GuestRunning -> HttpStatus.CONFLICT to GuestErrorCode.GUEST_RUNNING
                is GuestException.GuestHasSnapshots -> HttpStatus.CONFLICT to GuestErrorCode.GUEST_HAS_SNAPSHOTS
                is GuestException.GuestQuotaExceeded -> HttpStatus.CONFLICT to GuestErrorCode.GUEST_QUOTA_EXCEEDED
                is GuestException.MountPathInUse -> HttpStatus.CONFLICT to GuestErrorCode.MOUNT_PATH_IN_USE
                is GuestException.NoFreeDiskSlot -> HttpStatus.CONFLICT to GuestErrorCode.NO_FREE_DISK_SLOT
                is GuestException.InsufficientStorage -> HttpStatus.CONFLICT to GuestErrorCode.INSUFFICIENT_STORAGE
                is GuestException.DiskQuotaExceeded -> HttpStatus.CONFLICT to GuestErrorCode.DISK_QUOTA_EXCEEDED
                is GuestException.DiskNotDeletable -> HttpStatus.CONFLICT to GuestErrorCode.DISK_NOT_DELETABLE
                is GuestException.DiskChangePending -> HttpStatus.CONFLICT to GuestErrorCode.DISK_CHANGE_PENDING
                is GuestException.BackupInProgress -> HttpStatus.CONFLICT to GuestErrorCode.BACKUP_IN_PROGRESS
                is GuestException.UnsupportedBackup -> HttpStatus.CONFLICT to GuestErrorCode.UNSUPPORTED_BACKUP
                is GuestException.RestoreInProgress -> HttpStatus.CONFLICT to GuestErrorCode.RESTORE_IN_PROGRESS
                is GuestException.RestoreUnconfirmed -> HttpStatus.CONFLICT to GuestErrorCode.RESTORE_UNCONFIRMED
                is GuestException.NoFreeVmid -> HttpStatus.CONFLICT to GuestErrorCode.NO_FREE_VMID
                is GuestException.BackupNotConfigured -> HttpStatus.SERVICE_UNAVAILABLE to GuestErrorCode.BACKUP_NOT_CONFIGURED
                is GuestException.ProxmoxRejected -> HttpStatus.CONFLICT to GuestErrorCode.PROXMOX_REJECTED
                is GuestException.ProxmoxUnavailable -> HttpStatus.SERVICE_UNAVAILABLE to GuestErrorCode.PROXMOX_UNAVAILABLE
                is GuestException.OutcomeUnknown -> HttpStatus.SERVICE_UNAVAILABLE to GuestErrorCode.OUTCOME_UNKNOWN
            }
        return ResponseEntity.status(status).body(code.toWrappedDto())
    }
}
