package app.xquare.xquareinfra.application.guest.ports.outbound

import app.xquare.xquareinfra.domain.guest.Guest

/** VMID는 기록 전체에서 유일해야 한다. 게스트를 지우면 기록도 지워야 재사용된 VMID가 이전 팀에 열리지 않는다. */
interface GuestPersistenceForGuestPort {
    fun findByVmid(vmid: Int): Guest?

    /**
     * 새 기록을 만들고 바로 커밋한다. 같은 VMID의 기록이 이미 있으면 아무것도 바꾸지 않고 false를 돌려준다.
     * 조회 후 저장이 아니라 유일 제약으로 판정해야 동시에 온 복원이 같은 VMID를 잡지 않는다.
     */
    fun saveNew(guest: Guest): Boolean

    fun deleteByVmid(vmid: Int)
}
