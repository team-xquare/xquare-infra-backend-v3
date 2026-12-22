package app.xquare.xquareinfra.domain.guest

import app.xquare.xquareinfra.domain.team.Team

/** 팀이 소유한 Proxmox 게스트. 노드는 옮겨질 수 있으므로 저장하지 않고 VMID로 조회한다. */
data class Guest(
    val id: Long? = null,
    val vmid: Int,
    val kind: GuestKind,
    val team: Team,
)

enum class GuestKind(
    val rootSlot: String,
    /** 팀이 추가·삭제할 수 있는 슬롯. 루트 디스크 슬롯은 넣지 않는다. */
    val dataSlots: List<String>,
) {
    LXC("rootfs", (0..255).map { "mp$it" }),
    QEMU("scsi0", (1..30).map { "scsi$it" }),
}
