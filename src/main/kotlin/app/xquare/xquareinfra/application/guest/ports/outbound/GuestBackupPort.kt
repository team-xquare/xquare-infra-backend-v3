package app.xquare.xquareinfra.application.guest.ports.outbound

import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestBackup
import app.xquare.xquareinfra.domain.guest.GuestTaskState

/** 조회는 ProxmoxUnavailable, 시작 요청은 ProxmoxRejected나 OutcomeUnknown으로 실패한다. 시작 요청을 자동으로 재시도하지 않는다. */
interface GuestBackupPort {
    /** 게스트가 지금 있는 노드. Proxmox에 없으면 null이다. */
    fun locate(guest: Guest): String?

    /** 같은 VMID로 만들어진 모든 백업. VMID가 재사용됐다면 이전 게스트의 백업도 들어 있다. */
    fun list(
        guest: Guest,
        node: String,
        storage: String,
    ): List<GuestBackup>

    fun isBackupRunning(
        guest: Guest,
        node: String,
    ): Boolean

    /** 시작한 작업 ID를 돌려준다. */
    fun create(
        guest: Guest,
        node: String,
        storage: String,
    ): String

    /** 복원할 때 만들어지는 디스크 크기의 합. 토큰으로 복원할 수 없는 구성이면 null이다. */
    fun restoredBytes(
        guest: Guest,
        node: String,
        backup: GuestBackup,
    ): Long?

    /** Proxmox에서 비어 있고 [excluded]에도 없는 VMID. 예약하지는 않는다. */
    fun nextFreeVmid(excluded: Set<Int>): Int?

    /** [target]의 VMID로 새 게스트를 만드는 작업을 시작하고 작업 ID를 돌려준다. 기존 게스트를 덮어쓰지 않는다. */
    fun restore(
        target: Guest,
        node: String,
        backup: GuestBackup,
        storage: String,
    ): String

    /** 이 게스트의 백업·복원 작업이 아니면 null이다. 기록보다 먼저 시작한 작업은 VMID가 재사용되기 전 게스트의 것이다. */
    fun taskState(
        guest: Guest,
        taskId: String,
    ): GuestTaskState?
}
