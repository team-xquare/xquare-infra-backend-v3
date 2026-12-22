package app.xquare.xquareinfra.domain.guest

import app.xquare.xquareinfra.domain.team.Team
import java.time.Instant

/** 팀이 소유한 Proxmox 게스트. 노드는 옮겨질 수 있으므로 저장하지 않고 VMID로 조회한다. */
data class Guest(
    val id: Long? = null,
    val vmid: Int,
    val kind: GuestKind,
    val team: Team,
    /** 이 VMID를 우리가 쓰기 시작한 시각. 그 전의 백업은 VMID가 재사용되기 전 다른 게스트의 것이다. */
    val createdAt: Instant,
    /** 복원이 끝났는지 확인하기 전까지 남는 표시. 있는 동안에는 이 VMID에 다른 팀의 게스트가 있을 수 있다. */
    val restore: GuestRestore? = null,
)

data class GuestRestore(
    /** 시작한 작업 ID. 시작했는지 확인하지 못했으면 null이고 운영자가 확인해야 한다. */
    val taskId: String?,
)

enum class GuestKind(
    val rootSlot: String,
    /** 팀이 추가·삭제할 수 있는 슬롯. 루트 디스크 슬롯은 넣지 않는다. */
    val dataSlots: List<String>,
) {
    LXC("rootfs", (0..255).map { "mp$it" }),
    QEMU("scsi0", (1..30).map { "scsi$it" }),
}
