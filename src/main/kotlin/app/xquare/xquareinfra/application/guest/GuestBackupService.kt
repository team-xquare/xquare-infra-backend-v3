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
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import java.time.Instant

// @Lazy: GuestDiskService와 같은 이유. @Transactional을 붙이지 않는다. 기록은 Proxmox를 부르기 전에 커밋돼야 한다.
@Lazy
@Service
class GuestBackupService(
    private val guestPersistencePort: GuestPersistenceForGuestPort,
    private val guestBackupPort: GuestBackupPort,
    private val guestDiskPort: GuestDiskPort,
    private val properties: GuestBackupProperties,
) : ListGuestBackupsUseCase,
    CreateGuestBackupUseCase,
    RestoreGuestBackupUseCase,
    GetGuestTaskUseCase {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun listBackups(query: ListGuestBackupsQuery): ListGuestBackupsResult {
        val guest = guestPersistencePort.findAuthorized(query.user, query.vmid)
        val storage = backupStorage()
        return ListGuestBackupsResult(ownBackups(guest, locate(guest), storage))
    }

    override fun createBackup(command: CreateGuestBackupCommand): CreateGuestBackupResult {
        val guest = guestPersistencePort.findAuthorized(command.user, command.vmid)
        val storage = backupStorage()
        val node = locate(guest)
        if (guestBackupPort.isBackupRunning(guest, node)) throw GuestException.BackupInProgress
        return CreateGuestBackupResult(guestBackupPort.create(guest, node, storage))
    }

    override fun restoreBackup(command: RestoreGuestBackupCommand): RestoreGuestBackupResult {
        val source = guestPersistencePort.findAuthorized(command.user, command.vmid)
        val storage = backupStorage()
        val state = guestDiskPort.read(source) ?: throw GuestException.GuestNotFound
        val backup =
            ownBackups(source, state.node, storage).find { it.id == command.backupId }
                ?: throw GuestException.BackupNotFound
        val required = guestBackupPort.restoredBytes(source, state.node, backup) ?: throw GuestException.UnsupportedBackup
        val available = guestDiskPort.availableBytes(source, state) ?: throw GuestException.InsufficientStorage
        if (required > available) throw GuestException.InsufficientStorage

        val target = reserveVmid(source)
        val taskId =
            try {
                guestBackupPort.restore(target, state.node, backup, state.rootStorage)
            } catch (e: GuestException) {
                // 시작을 확인하지 못한 VMID는 나중에 다른 게스트가 받을 수 있으므로 팀 소유로 남기지 않는다.
                guestPersistencePort.deleteByVmid(target.vmid)
                if (e is GuestException.OutcomeUnknown) {
                    log.error("복원 시작 여부를 확인하지 못했습니다. VMID {}가 생겼는지 확인해야 합니다. 원본 VMID {}", target.vmid, source.vmid)
                }
                throw e
            }
        return RestoreGuestBackupResult(target.vmid, taskId)
    }

    override fun getTask(query: GetGuestTaskQuery): GetGuestTaskResult {
        val guest = guestPersistencePort.findAuthorized(query.user, query.vmid)
        return GetGuestTaskResult(guestBackupPort.taskState(guest, query.taskId) ?: throw GuestException.TaskNotFound)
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
            val target = Guest(vmid = vmid, kind = source.kind, team = source.team, createdAt = Instant.now())
            if (guestPersistencePort.saveNew(target)) return target
            taken += vmid
        }
        throw GuestException.NoFreeVmid
    }

    private companion object {
        const val MAX_VMID_ATTEMPTS = 20
    }
}
