package app.xquare.xquareinfra.application.guest.ports.outbound

import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestRestore

/**
 * VMID는 기록 전체에서 유일해야 한다. 게스트를 지우면 기록도 지워야 재사용된 VMID가 이전 팀에 열리지 않는다.
 * 모든 변경은 바로 커밋한다. 변경할 기록은 VMID가 아니라 id로 찾는다. 그 사이 VMID가 새 기록에 다시 쓰였을 수 있다.
 */
interface GuestPersistenceForGuestPort {
    fun findByVmid(vmid: Int): Guest?

    /** [Guest.restore]가 남아 있는 팀의 기록 */
    fun findRestoringByTeam(teamId: Long): List<Guest>

    /** 복원 중인 기록까지 센 팀의 게스트 수 */
    fun countByTeam(teamId: Long): Int

    /**
     * 새 기록을 만들고 id가 채워진 결과를 돌려준다. 같은 VMID의 기록이 이미 있으면 아무것도 바꾸지 않고 null을 돌려준다.
     * 조회 후 저장이 아니라 유일 제약으로 판정해야 동시에 온 복원이 같은 VMID를 잡지 않는다.
     */
    fun saveNew(guest: Guest): Guest?

    fun updateRestore(
        guest: Guest,
        restore: GuestRestore?,
    )

    /** 이미 지워졌으면 아무것도 하지 않는다. */
    fun delete(guest: Guest)
}
