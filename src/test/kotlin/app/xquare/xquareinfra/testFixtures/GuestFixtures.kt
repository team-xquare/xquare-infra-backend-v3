package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.guest.ports.outbound.GuestPersistenceForGuestPort
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestKind
import app.xquare.xquareinfra.domain.team.Team
import app.xquare.xquareinfra.domain.team.TeamMember
import app.xquare.xquareinfra.domain.team.TeamMemberRole
import app.xquare.xquareinfra.domain.team.TeamType
import app.xquare.xquareinfra.domain.user.User
import app.xquare.xquareinfra.domain.user.UserRole
import java.time.Instant

object GuestFixtures {
    const val VMID = 105
    const val GIB = 1024L * 1024 * 1024
    val createdAt: Instant = Instant.parse("2026-12-01T00:00:00Z")
    val member = user(1)
    val outsider = user(2)
    val team =
        Team(id = 10, name = "team", type = TeamType.entries.first(), members = listOf(TeamMember(member, TeamMemberRole.CONTRIBUTOR)))

    fun guest(kind: GuestKind) = Guest(id = 1, vmid = VMID, kind = kind, team = team, createdAt = createdAt)

    private fun user(id: Long) =
        User(
            id = id,
            username = "user$id",
            password = "x",
            role = UserRole.MEMBER,
            studentNumber = 1100 + id.toInt(),
            name = "사용자$id",
            email = "user$id@test.com",
        )
}

class FakeGuestPersistencePort(
    vararg guests: Guest,
) : GuestPersistenceForGuestPort {
    val saved = guests.toMutableList()

    override fun findByVmid(vmid: Int): Guest? = saved.find { it.vmid == vmid }

    override fun saveNew(guest: Guest): Boolean = findByVmid(guest.vmid) == null && saved.add(guest)

    override fun deleteByVmid(vmid: Int) {
        saved.removeIf { it.vmid == vmid }
    }
}
