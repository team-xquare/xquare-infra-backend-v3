package app.xquare.xquareinfra.application.guest

import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.application.guest.ports.inbound.AddGuestDiskCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.AddGuestDiskResult
import app.xquare.xquareinfra.application.guest.ports.inbound.AddGuestDiskUseCase
import app.xquare.xquareinfra.application.guest.ports.inbound.DeleteGuestDiskCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.DeleteGuestDiskResult
import app.xquare.xquareinfra.application.guest.ports.inbound.DeleteGuestDiskUseCase
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestDisksQuery
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestDisksResult
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestDisksUseCase
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestDiskPort
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestDiskState
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestPersistenceForGuestPort
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestKind
import app.xquare.xquareinfra.domain.user.User
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service

// @Lazy: GuestPersistenceForGuestPort 구현은 컨테이너 생성(#67)에서 들어온다. 그 전에도 앱이 뜨게 한다.
@Lazy
@Service
class GuestDiskService(
    private val guestPersistencePort: GuestPersistenceForGuestPort,
    private val guestDiskPort: GuestDiskPort,
    private val properties: GuestDiskProperties,
) : ListGuestDisksUseCase,
    AddGuestDiskUseCase,
    DeleteGuestDiskUseCase {
    override fun listDisks(query: ListGuestDisksQuery): ListGuestDisksResult =
        ListGuestDisksResult(read(findGuest(query.user, query.vmid)).disks)

    override fun addDisk(command: AddGuestDiskCommand): AddGuestDiskResult {
        val guest = findGuest(command.user, command.vmid)
        if (command.sizeGib !in 1..properties.maxGib) throw GuestException.InvalidDiskSize
        if (!isMountPathAllowed(guest.kind, command.mountPath)) throw GuestException.InvalidMountPath

        val state = read(guest)
        if (command.mountPath in state.mountPaths) throw GuestException.MountPathInUse
        val slot =
            guest.kind.dataSlots.firstOrNull { it !in state.occupiedSlots }
                ?: throw GuestException.NoFreeDiskSlot
        val requested = command.sizeGib * BYTES_PER_GIB
        if (requested > properties.maxTotalGib * BYTES_PER_GIB - addedBytes(guest, state)) throw GuestException.DiskQuotaExceeded
        val available = guestDiskPort.availableBytes(guest, state) ?: throw GuestException.InsufficientStorage
        if (requested > available) throw GuestException.InsufficientStorage

        guestDiskPort.add(guest, state, slot, command.sizeGib, command.mountPath)
        val added = readAfterChange(guest).disks.find { it.slot == slot } ?: throw GuestException.OutcomeUnknown
        return AddGuestDiskResult(added)
    }

    override fun deleteDisk(command: DeleteGuestDiskCommand): DeleteGuestDiskResult {
        val guest = findGuest(command.user, command.vmid)
        val state = read(guest)
        val disk = state.disks.find { it.id == command.diskId } ?: throw GuestException.DiskNotFound
        if (disk.slot in state.bootSlots || (disk.slot !in guest.kind.dataSlots && !disk.detached)) {
            throw GuestException.DiskNotDeletable
        }
        if (disk.pending) throw GuestException.DiskChangePending
        // 실행 중인 LXC의 삭제는 재시작까지 미뤄지고, 스냅샷이 참조하는 볼륨은 설정에서만 빠지고 남는다.
        if (guestDiskPort.isRunning(guest, state)) throw GuestException.GuestRunning
        if (guestDiskPort.hasSnapshots(guest, state)) throw GuestException.GuestHasSnapshots

        guestDiskPort.delete(guest, state, disk.slot)
        if (readAfterChange(guest).disks.any { it.slot == disk.slot || it.id == disk.id }) throw GuestException.OutcomeUnknown
        return DeleteGuestDiskResult
    }

    private fun findGuest(
        user: User,
        vmid: Int,
    ): Guest {
        val guest = guestPersistencePort.findByVmid(vmid) ?: throw GuestException.GuestNotFound
        if (!guest.team.isMember(user)) throw CommonException.NotTeamMember
        return guest
    }

    /** 떼어 내기만 한 디스크도 자리를 차지하므로 포함한다. 크기를 모르면 한 개의 최대 크기로 센다. */
    private fun addedBytes(
        guest: Guest,
        state: GuestDiskState,
    ): Long =
        state.disks
            .filter { it.slot != guest.kind.rootSlot }
            .sumOf { it.sizeBytes ?: (properties.maxGib * BYTES_PER_GIB) }

    private fun read(guest: Guest): GuestDiskState = guestDiskPort.read(guest) ?: throw GuestException.GuestNotFound

    private fun readAfterChange(guest: Guest): GuestDiskState =
        try {
            read(guest)
        } catch (_: GuestException) {
            throw GuestException.OutcomeUnknown
        }

    private companion object {
        const val BYTES_PER_GIB = 1024L * 1024 * 1024
        const val MAX_MOUNT_PATH_LENGTH = 255

        // 쉼표나 등호가 들어가면 Proxmox 디스크 옵션으로 해석되므로 허용 문자만 받는다.
        val mountPathPattern = Regex("(?:/[A-Za-z0-9_][A-Za-z0-9._-]*)+")

        // 빈 디스크로 가리면 컨테이너가 부팅하지 못하는 경로
        val systemDirectories = setOf("bin", "boot", "dev", "etc", "lib", "lib64", "proc", "run", "sbin", "sys", "usr")

        fun isMountPathAllowed(
            kind: GuestKind,
            path: String?,
        ): Boolean =
            when (kind) {
                GuestKind.QEMU -> path == null
                GuestKind.LXC ->
                    path != null &&
                        path.length <= MAX_MOUNT_PATH_LENGTH &&
                        mountPathPattern.matches(path) &&
                        path.split('/')[1] !in systemDirectories
            }
    }
}
