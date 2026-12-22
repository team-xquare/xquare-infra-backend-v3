package app.xquare.xquareinfra.application.guest.ports.outbound

import app.xquare.xquareinfra.domain.guest.Guest

/** VMID는 기록 전체에서 유일해야 한다. 게스트를 지우면 기록도 지워야 재사용된 VMID가 이전 팀에 열리지 않는다. */
interface GuestPersistenceForGuestPort {
    fun findByVmid(vmid: Int): Guest?
}
