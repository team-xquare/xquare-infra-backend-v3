package app.xquare.xquareinfra.application.guest

import app.xquare.xquareinfra.application.global.exception.UseCaseException

sealed class GuestException : UseCaseException() {
    data object GuestNotFound : GuestException()

    data object UnsupportedGuest : GuestException()

    data object GuestRunning : GuestException()

    data object GuestHasSnapshots : GuestException()

    /** 팀이 가질 수 있는 게스트 수를 다 썼다. */
    data object GuestQuotaExceeded : GuestException()

    data object InvalidDiskSize : GuestException()

    data object InvalidMountPath : GuestException()

    data object MountPathInUse : GuestException()

    data object NoFreeDiskSlot : GuestException()

    data object InsufficientStorage : GuestException()

    data object DiskQuotaExceeded : GuestException()

    data object DiskNotFound : GuestException()

    data object DiskNotDeletable : GuestException()

    data object DiskChangePending : GuestException()

    data object BackupNotConfigured : GuestException()

    data object BackupNotFound : GuestException()

    data object BackupInProgress : GuestException()

    data object UnsupportedBackup : GuestException()

    data object NoFreeVmid : GuestException()

    /** 복원이 끝나지 않았다. 팀마다 한 번에 하나만 복원한다. */
    data object RestoreInProgress : GuestException()

    /** 복원이 시작됐는지, 또는 이 VMID의 게스트가 누구 것인지 알 수 없다. 운영자가 확인할 때까지 막는다. */
    data object RestoreUnconfirmed : GuestException()

    data object TaskNotFound : GuestException()

    /** 조회에 실패했다. 아무것도 바꾸지 않았다. */
    data object ProxmoxUnavailable : GuestException()

    /** Proxmox가 변경을 거절했고 설정이 그대로인 것까지 확인했다. */
    data object ProxmoxRejected : GuestException()

    /** 변경이 적용됐는지 알 수 없다. 다시 보내지 말고 현재 상태를 조회해야 한다. */
    data object OutcomeUnknown : GuestException()
}
