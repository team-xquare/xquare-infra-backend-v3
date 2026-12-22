package app.xquare.xquareinfra.application.guest

import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestPersistenceForGuestPort
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.user.User

/** 팀 권한을 확인한 게스트만 돌려준다. Proxmox를 부르기 전에 거친다. */
internal fun GuestPersistenceForGuestPort.findAuthorized(
    user: User,
    vmid: Int,
): Guest {
    val guest = findByVmid(vmid) ?: throw GuestException.GuestNotFound
    if (!guest.team.isMember(user)) throw CommonException.NotTeamMember
    return guest
}
