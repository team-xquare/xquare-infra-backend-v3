package app.xquare.xquareinfra.application.guest.ports.outbound

import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestDisk

data class GuestDiskState(
    val node: String,
    /** 이 상태를 읽은 뒤 설정이 바뀌었으면 변경 요청이 거절되도록 함께 보낸다. */
    val digest: String,
    val rootStorage: String,
    /** 이 게스트가 소유한 볼륨만 담는다. 호스트 경로 마운트는 노출하지 않는다. */
    val disks: List<GuestDisk>,
    val occupiedSlots: Set<String>,
    val bootSlots: Set<String>,
    /** 노출하지 않는 호스트 경로 마운트까지 포함한, 이미 쓰는 LXC 마운트 경로 */
    val mountPaths: Set<String>,
)

/** 조회는 ProxmoxUnavailable, 변경은 ProxmoxRejected나 OutcomeUnknown으로 실패한다. 변경을 자동으로 재시도하지 않는다. */
interface GuestDiskPort {
    /** Proxmox에 게스트가 없거나 종류가 기록과 다르면 null이다. */
    fun read(guest: Guest): GuestDiskState?

    /** 루트 디스크가 있는 스토리지의 여유. 디스크를 만들 수 없는 스토리지면 null이다. */
    fun availableBytes(
        guest: Guest,
        state: GuestDiskState,
    ): Long?

    fun isRunning(
        guest: Guest,
        state: GuestDiskState,
    ): Boolean

    fun hasSnapshots(
        guest: Guest,
        state: GuestDiskState,
    ): Boolean

    fun add(
        guest: Guest,
        state: GuestDiskState,
        slot: String,
        sizeGib: Int,
        mountPath: String?,
    )

    /** 볼륨까지 지운다. 떼어 낸 뒤 게스트가 켜졌으면 볼륨을 남기고 OutcomeUnknown으로 끝낸다. */
    fun delete(
        guest: Guest,
        state: GuestDiskState,
        slot: String,
    )
}
