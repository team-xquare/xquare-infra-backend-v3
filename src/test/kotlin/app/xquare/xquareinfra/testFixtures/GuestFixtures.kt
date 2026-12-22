package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.guest.GuestAccess
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestBackupPort
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestPersistenceForGuestPort
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestKind
import app.xquare.xquareinfra.domain.guest.GuestRestore
import app.xquare.xquareinfra.domain.team.Team
import app.xquare.xquareinfra.domain.team.TeamMember
import app.xquare.xquareinfra.domain.team.TeamMemberRole
import app.xquare.xquareinfra.domain.team.TeamType
import app.xquare.xquareinfra.domain.user.User
import app.xquare.xquareinfra.domain.user.UserRole
import org.mockito.Mockito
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

    /** 복원 중이 아닌 게스트만 다루는 테스트용. 작업 조회는 하지 않는다. */
    fun access(persistence: GuestPersistenceForGuestPort) = GuestAccess(persistence, Mockito.mock(GuestBackupPort::class.java))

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

    /** 다른 요청이 먼저 커밋한 기록을 끼워 넣을 때 쓴다. */
    var afterSave: () -> Unit = {}
    private var nextId = 100L

    override fun findRestoringByTeam(teamId: Long): List<Guest> = saved.filter { it.team.id == teamId && it.restore != null }

    override fun countByTeam(teamId: Long): Int = saved.count { it.team.id == teamId }

    override fun saveNew(guest: Guest): Guest? {
        if (findByVmid(guest.vmid) != null) return null
        return guest.copy(id = nextId++).also {
            saved += it
            afterSave()
        }
    }

    override fun updateRestore(
        guest: Guest,
        restore: GuestRestore?,
    ) {
        saved.replaceAll { if (it.id == guest.id) it.copy(restore = restore) else it }
    }

    override fun delete(guest: Guest) {
        saved.removeIf { it.id == guest.id }
    }
}
