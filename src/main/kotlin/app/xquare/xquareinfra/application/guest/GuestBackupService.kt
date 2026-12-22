package app.xquare.xquareinfra.application.guest

import app.xquare.xquareinfra.application.guest.ports.inbound.CreateGuestBackupCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.CreateGuestBackupResult
import app.xquare.xquareinfra.application.guest.ports.inbound.CreateGuestBackupUseCase
import app.xquare.xquareinfra.application.guest.ports.inbound.GetGuestTaskQuery
import app.xquare.xquareinfra.application.guest.ports.inbound.GetGuestTaskResult
import app.xquare.xquareinfra.application.guest.ports.inbound.GetGuestTaskUseCase
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestBackupsQuery
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestBackupsResult
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestBackupsUseCase
import app.xquare.xquareinfra.application.guest.ports.inbound.RestoreGuestBackupCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.RestoreGuestBackupResult
import app.xquare.xquareinfra.application.guest.ports.inbound.RestoreGuestBackupUseCase
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestBackupPort
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestDiskPort
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestPersistenceForGuestPort
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestBackup
import app.xquare.xquareinfra.domain.guest.GuestRestore
import app.xquare.xquareinfra.domain.guest.GuestTaskState
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

// @Lazy: GuestAccess와 같은 이유. @Transactional을 붙이지 않는다. 기록은 Proxmox를 부르기 전에 커밋돼야 한다.
@Lazy
@Service
class GuestBackupService(
    private val guestAccess: GuestAccess,
    private val guestPersistencePort: GuestPersistenceForGuestPort,
    private val guestBackupPort: GuestBackupPort,
    private val guestDiskPort: GuestDiskPort,
    private val properties: GuestBackupProperties,
    private val guestProperties: GuestProperties,
) : ListGuestBackupsUseCase,
    CreateGuestBackupUseCase,
    RestoreGuestBackupUseCase,
    GetGuestTaskUseCase {
    private val log = LoggerFactory.getLogger(javaClass)
    private val startingBackups = ConcurrentHashMap.newKeySet<Int>()

    override fun listBackups(query: ListGuestBackupsQuery): ListGuestBackupsResult {
        val guest = guestAccess.findReady(query.user, query.vmid)
        val storage = backupStorage()
        return ListGuestBackupsResult(ownBackups(guest, locate(guest), storage))
    }

    override fun createBackup(command: CreateGuestBackupCommand): CreateGuestBackupResult {
        val guest = guestAccess.findReady(command.user, command.vmid)
        val storage = backupStorage()
        // 동시에 온 요청이 둘 다 "진행 중 아님"을 보고 시작하지 않게 한다. 서버를 여러 대로 늘리면 공유 잠금이 필요하다.
        if (!startingBackups.add(guest.vmid)) throw GuestException.BackupInProgress
        try {
            val node = locate(guest)
            if (guestBackupPort.isBackupRunning(guest, node)) throw GuestException.BackupInProgress
            return CreateGuestBackupResult(guestBackupPort.create(guest, node, storage))
        } finally {
            startingBackups.remove(guest.vmid)
        }
    }

    override fun restoreBackup(command: RestoreGuestBackupCommand): RestoreGuestBackupResult {
        val source = guestAccess.findReady(command.user, command.vmid)
        val storage = backupStorage()
        val teamId = source.team.id ?: throw GuestException.GuestNotFound
        if (guestPersistencePort.findRestoringByTeam(teamId).any { guestAccess.settleRestore(it) == GuestTaskState.RUNNING }) {
            throw GuestException.RestoreInProgress
        }
        // 실패한 복원의 기록은 위에서 지워졌으므로 그 뒤에 센다.
        if (guestPersistencePort.countByTeam(teamId) >= guestProperties.maxPerTeamWithRestore) throw GuestException.GuestQuotaExceeded
        val state = guestDiskPort.read(source) ?: throw GuestException.GuestNotFound
        val backup =
            ownBackups(source, state.node, storage).find { it.id == command.backupId }
                ?: throw GuestException.BackupNotFound
        val required = guestBackupPort.restoredBytes(source, state.node, backup) ?: throw GuestException.UnsupportedBackup
        val available = guestDiskPort.availableBytes(source, state) ?: throw GuestException.InsufficientStorage
        if (required > available) throw GuestException.InsufficientStorage

        val target = reserveVmid(source)
        // 앞의 여유 공간과 게스트 수 검사는 예약이 아니다. 동시에 온 요청은 기록을 잡은 뒤 서로를 보고 물러난다.
        if (guestPersistencePort.findRestoringByTeam(teamId).any { it.id != target.id }) {
            guestPersistencePort.delete(target)
            throw GuestException.RestoreInProgress
        }
        if (guestPersistencePort.countByTeam(teamId) > guestProperties.maxPerTeamWithRestore) {
            guestPersistencePort.delete(target)
            throw GuestException.GuestQuotaExceeded
        }
        val taskId =
            try {
                guestBackupPort.restore(target, state.node, backup, state.rootStorage)
            } catch (e: GuestException) {
                if (e is GuestException.OutcomeUnknown) {
                    // 복원이 진행 중일 수 있으므로 기록을 남긴다. 작업 ID가 없는 기록은 아무도 쓸 수 없다.
                    log.error("복원 시작 여부를 확인하지 못했습니다. VMID {}가 생겼는지 확인해야 합니다. 원본 VMID {}", target.vmid, source.vmid)
                } else {
                    guestPersistencePort.delete(target)
                }
                throw e
            }
        guestPersistencePort.updateRestore(target, GuestRestore(taskId))
        return RestoreGuestBackupResult(target.vmid, taskId)
    }

    override fun getTask(query: GetGuestTaskQuery): GetGuestTaskResult {
        val guest = guestAccess.find(query.user, query.vmid)
        val restore = guest.restore
        val state =
            when {
                restore == null -> guestBackupPort.taskState(guest, query.taskId)
                restore.taskId == query.taskId -> guestAccess.settleRestore(guest)
                else -> null
            }
        return GetGuestTaskResult(state ?: throw GuestException.TaskNotFound)
    }

    private fun backupStorage(): String = properties.storage.ifBlank { throw GuestException.BackupNotConfigured }

    private fun locate(guest: Guest): String = guestBackupPort.locate(guest) ?: throw GuestException.GuestNotFound

    /** Proxmox는 지운 게스트의 VMID를 다시 쓰고 백업은 남긴다. 기록보다 오래된 백업은 다른 팀의 것일 수 있다. */
    private fun ownBackups(
        guest: Guest,
        node: String,
        storage: String,
    ): List<GuestBackup> =
        guestBackupPort
            .list(guest, node, storage)
            .filter { it.createdAt > guest.createdAt }
            .sortedByDescending { it.createdAt }

    private fun reserveVmid(source: Guest): Guest {
        val taken = mutableSetOf<Int>()
        repeat(MAX_VMID_ATTEMPTS) {
            val vmid = guestBackupPort.nextFreeVmid(taken) ?: throw GuestException.NoFreeVmid
            val target =
                Guest(vmid = vmid, kind = source.kind, team = source.team, createdAt = Instant.now(), restore = GuestRestore(taskId = null))
            guestPersistencePort.saveNew(target)?.let { return it }
            taken += vmid
        }
        throw GuestException.NoFreeVmid
    }

    private companion object {
        const val MAX_VMID_ATTEMPTS = 20
    }
}
