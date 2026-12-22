package app.xquare.xquareinfra.application.guest

import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestBackupPort
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestPersistenceForGuestPort
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestTaskState
import app.xquare.xquareinfra.domain.user.User
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

// @Lazy: GuestPersistenceForGuestPort 구현은 컨테이너 생성(#67)에서 들어온다. 그 전에도 앱이 뜨게 한다.

/** 팀 권한과 복원 완료를 확인한 게스트만 내준다. */
@Lazy
@Component
class GuestAccess(
    private val guestPersistencePort: GuestPersistenceForGuestPort,
    private val guestBackupPort: GuestBackupPort,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** 권한만 확인한다. Proxmox를 부르기 전에 거친다. */
    fun find(
        user: User,
        vmid: Int,
    ): Guest {
        val guest = guestPersistencePort.findByVmid(vmid) ?: throw GuestException.GuestNotFound
        if (!guest.team.isMember(user)) throw CommonException.NotTeamMember
        return guest
    }

    fun findReady(
        user: User,
        vmid: Int,
    ): Guest {
        val guest = find(user, vmid)
        return when (settleRestore(guest)) {
            null, GuestTaskState.SUCCEEDED -> guest.copy(restore = null)
            GuestTaskState.RUNNING -> throw GuestException.RestoreInProgress
            GuestTaskState.FAILED -> throw GuestException.GuestNotFound
        }
    }

    /**
     * 끝난 복원을 기록에 반영하고 그 상태를 돌려준다. 복원 중인 게스트가 아니면 null이다.
     * 실패했는데 게스트가 있으면 다른 팀의 것일 수 있으므로 기록을 남긴 채 막는다.
     */
    fun settleRestore(guest: Guest): GuestTaskState? {
        val restore = guest.restore ?: return null
        val state = restore.taskId?.let { guestBackupPort.taskState(guest, it) } ?: throw GuestException.RestoreUnconfirmed
        when (state) {
            GuestTaskState.RUNNING -> Unit
            GuestTaskState.SUCCEEDED -> guestPersistencePort.updateRestore(guest, null)
            GuestTaskState.FAILED -> {
                if (guestBackupPort.locate(guest) != null) {
                    log.error("복원이 실패했는데 VMID {}에 게스트가 있습니다. 누구의 것인지 확인해야 합니다.", guest.vmid)
                    throw GuestException.RestoreUnconfirmed
                }
                guestPersistencePort.delete(guest)
            }
        }
        return state
    }
}
