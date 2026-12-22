package app.xquare.xquareinfra.application.guest

import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.application.global.exception.UseCaseException
import app.xquare.xquareinfra.application.guest.ports.inbound.AddGuestDiskCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.DeleteGuestDiskCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestDisksQuery
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestDiskPort
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestDiskState
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestDisk
import app.xquare.xquareinfra.domain.guest.GuestKind
import app.xquare.xquareinfra.domain.guest.GuestRestore
import app.xquare.xquareinfra.testFixtures.FakeGuestPersistencePort
import app.xquare.xquareinfra.testFixtures.GuestFixtures
import app.xquare.xquareinfra.testFixtures.GuestFixtures.GIB
import app.xquare.xquareinfra.testFixtures.GuestFixtures.VMID
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals

class GuestDiskServiceTest {
    @Test
    fun `디스크를 비어 있는 첫 슬롯에 추가하고 다시 읽은 결과를 돌려준다`() {
        val port = FakeDiskPort(GuestKind.LXC, "rootfs", "mp0", "mp2")

        val added = add(port, GuestKind.LXC, sizeGib = 8, mountPath = "/data")

        assertEquals("mp1", added.slot)
        assertEquals(listOf("add mp1 8 /data"), port.changes)
    }

    @Test
    fun `QEMU는 루트 디스크 다음 슬롯부터 쓴다`() {
        val port = FakeDiskPort(GuestKind.QEMU, "scsi0")

        assertEquals("scsi1", add(port, GuestKind.QEMU, sizeGib = 8, mountPath = null).slot)
    }

    @Test
    fun `크기는 1GiB부터 설정한 최대값까지만 받는다`() {
        for (size in listOf(1, 100)) {
            val port = FakeDiskPort(GuestKind.LXC, "rootfs", available = 100 * GIB)
            add(port, GuestKind.LXC, sizeGib = size)
            assertEquals(listOf("add mp0 $size /data"), port.changes)
        }
        for (size in listOf(Int.MIN_VALUE, -1, 0, 101, Int.MAX_VALUE)) {
            assertRejected<GuestException.InvalidDiskSize>(FakeDiskPort(GuestKind.LXC, "rootfs", available = Long.MAX_VALUE)) {
                add(it, GuestKind.LXC, sizeGib = size)
            }
        }
    }

    @Test
    fun `남은 용량과 같은 크기까지 만들고 1바이트라도 모자라면 거절한다`() {
        val exact = FakeDiskPort(GuestKind.LXC, "rootfs", available = 8 * GIB)
        add(exact, GuestKind.LXC, sizeGib = 8)
        assertEquals(1, exact.changes.size)

        for (available in listOf(8 * GIB - 1, 0, null)) {
            assertRejected<GuestException.InsufficientStorage>(FakeDiskPort(GuestKind.LXC, "rootfs", available = available)) {
                add(it, GuestKind.LXC, sizeGib = 8)
            }
        }
    }

    @Test
    fun `추가 디스크의 합이 상한과 같을 때까지 만들고 떼어 낸 디스크와 크기를 모르는 디스크도 센다`() {
        fun port(vararg sizes: Pair<String, Long?>) =
            FakeDiskPort(GuestKind.LXC, "rootfs").apply { disks += sizes.map { (slot, size) -> disk(slot, sizeBytes = size) } }

        for (used in listOf(port("mp0" to 192 * GIB), port("mp0" to 92 * GIB, "unused0" to null))) {
            add(used, GuestKind.LXC, sizeGib = 8)
            assertEquals(1, used.changes.size)
        }
        for (used in listOf(port("mp0" to 192 * GIB + 1), port("mp0" to 93 * GIB, "unused0" to null), port("mp0" to 500 * GIB))) {
            assertRejected<GuestException.DiskQuotaExceeded>(used) { add(it, GuestKind.LXC, sizeGib = 8) }
        }
    }

    @Test
    fun `마운트 경로에 Proxmox 옵션이나 시스템 경로를 넣을 수 없다`() {
        val rejected =
            listOf(
                null,
                "",
                "/",
                "data",
                "/data/",
                "//data",
                "/data,size=1T",
                "/data=1",
                "/data,backup=0",
                "/a b",
                "/데이터",
                "/data\n",
                "/..",
                "/data/../etc",
                "/./data",
                "/.ssh",
                "/etc",
                "/etc/app",
                "/usr/local",
                "/proc",
                "/" + "a".repeat(255),
            )
        for (path in rejected) {
            assertRejected<GuestException.InvalidMountPath>(FakeDiskPort(GuestKind.LXC, "rootfs")) {
                add(it, GuestKind.LXC, mountPath = path)
            }
        }
        for (path in listOf("/data", "/var/lib/mysql", "/srv/app_1.0-x", "/etcetera", "/" + "a".repeat(254))) {
            val port = FakeDiskPort(GuestKind.LXC, "rootfs")
            add(port, GuestKind.LXC, mountPath = path)
            assertEquals(listOf("add mp0 1 $path"), port.changes)
        }
        assertRejected<GuestException.InvalidMountPath>(FakeDiskPort(GuestKind.QEMU, "scsi0")) {
            add(it, GuestKind.QEMU, mountPath = "/data")
        }
    }

    @Test
    fun `이미 쓰는 마운트 경로는 거절한다`() {
        val port = FakeDiskPort(GuestKind.LXC, "rootfs")
        port.disks += disk("mp4", mountPath = "/data")

        assertRejected<GuestException.MountPathInUse>(port) { add(it, GuestKind.LXC, mountPath = "/data") }
    }

    @Test
    fun `마지막 슬롯까지 쓰고 그다음은 거절한다`() {
        val slots = (0..29).map { "scsi$it" }.toTypedArray()
        val port = FakeDiskPort(GuestKind.QEMU, *slots)
        assertEquals("scsi30", add(port, GuestKind.QEMU, mountPath = null).slot)

        port.changes.clear()
        assertRejected<GuestException.NoFreeDiskSlot>(port) { add(it, GuestKind.QEMU, mountPath = null) }
    }

    @Test
    fun `팀원이 아니거나 기록이 없으면 Proxmox를 조회하지 않는다`() {
        val port = FakeDiskPort(GuestKind.LXC, "rootfs", "mp0")
        val service = service(port, GuestKind.LXC)
        val outsider = GuestFixtures.outsider

        assertThrows<CommonException.NotTeamMember> { service.listDisks(ListGuestDisksQuery(outsider, VMID)) }
        assertThrows<CommonException.NotTeamMember> { service.addDisk(AddGuestDiskCommand(outsider, VMID, 1, "/data")) }
        assertThrows<CommonException.NotTeamMember> { service.deleteDisk(DeleteGuestDiskCommand(outsider, VMID, "id-mp0")) }
        assertThrows<GuestException.GuestNotFound> { service.deleteDisk(DeleteGuestDiskCommand(GuestFixtures.member, VMID + 1, "id-mp0")) }
        assertEquals(0, port.reads)
        assertEquals(emptyList(), port.changes)
    }

    @Test
    fun `복원을 확인하지 못한 게스트의 디스크는 읽지도 바꾸지도 않는다`() {
        val port = FakeDiskPort(GuestKind.LXC, "rootfs", "mp0")
        val service = service(port, GuestKind.LXC, GuestRestore(taskId = null))
        val member = GuestFixtures.member

        assertThrows<GuestException.RestoreUnconfirmed> { service.listDisks(ListGuestDisksQuery(member, VMID)) }
        assertThrows<GuestException.RestoreUnconfirmed> { service.addDisk(AddGuestDiskCommand(member, VMID, 1, "/data")) }
        assertThrows<GuestException.RestoreUnconfirmed> { service.deleteDisk(DeleteGuestDiskCommand(member, VMID, "id-mp0")) }
        assertEquals(0, port.reads)
        assertEquals(emptyList(), port.changes)
    }

    @Test
    fun `기록은 있지만 Proxmox에 게스트가 없으면 찾을 수 없다고 답한다`() {
        val port = FakeDiskPort(GuestKind.LXC, "rootfs").apply { missing = true }

        assertRejected<GuestException.GuestNotFound>(port) { add(it, GuestKind.LXC) }
    }

    @Test
    fun `정지한 게스트의 추가 디스크와 분리된 디스크를 삭제한다`() {
        for ((kind, slot) in listOf(GuestKind.LXC to "mp0", GuestKind.LXC to "unused0", GuestKind.QEMU to "scsi1")) {
            val port = FakeDiskPort(kind, kind.rootSlot, slot)
            delete(port, kind, slot)
            assertEquals(listOf("delete $slot"), port.changes)
        }
    }

    @Test
    fun `루트와 부팅 디스크 그리고 추가할 수 없는 슬롯은 삭제하지 않는다`() {
        assertRejected<GuestException.DiskNotDeletable>(FakeDiskPort(GuestKind.LXC, "rootfs")) { delete(it, GuestKind.LXC, "rootfs") }
        assertRejected<GuestException.DiskNotDeletable>(FakeDiskPort(GuestKind.QEMU, "scsi0")) { delete(it, GuestKind.QEMU, "scsi0") }
        assertRejected<GuestException.DiskNotDeletable>(FakeDiskPort(GuestKind.QEMU, "scsi0", "virtio0")) {
            delete(it, GuestKind.QEMU, "virtio0")
        }
        val bootable = FakeDiskPort(GuestKind.QEMU, "scsi0", "scsi1").apply { bootSlots = setOf("scsi0", "scsi1") }
        assertRejected<GuestException.DiskNotDeletable>(bootable) { delete(it, GuestKind.QEMU, "scsi1") }
    }

    @Test
    fun `실행 중이거나 스냅샷이 있거나 반영 대기 중이거나 없는 디스크는 삭제하지 않는다`() {
        assertRejected<GuestException.GuestRunning>(FakeDiskPort(GuestKind.LXC, "rootfs", "mp0").apply { running = true }) {
            delete(it, GuestKind.LXC, "mp0")
        }
        assertRejected<GuestException.GuestHasSnapshots>(FakeDiskPort(GuestKind.LXC, "rootfs", "mp0").apply { snapshots = true }) {
            delete(it, GuestKind.LXC, "mp0")
        }
        val pending = FakeDiskPort(GuestKind.LXC, "rootfs").apply { disks += disk("mp0", pending = true) }
        assertRejected<GuestException.DiskChangePending>(pending) { delete(it, GuestKind.LXC, "mp0") }
        assertRejected<GuestException.DiskNotFound>(FakeDiskPort(GuestKind.LXC, "rootfs", "mp0")) { delete(it, GuestKind.LXC, "mp1") }
    }

    @Test
    fun `변경 뒤 상태를 확인하지 못하면 성공으로 답하지 않는다`() {
        val ignored = FakeDiskPort(GuestKind.LXC, "rootfs", "mp0").apply { applyChanges = false }
        assertThrows<GuestException.OutcomeUnknown> { add(ignored, GuestKind.LXC) }
        assertThrows<GuestException.OutcomeUnknown> { delete(ignored, GuestKind.LXC, "mp0") }

        val unreadable = FakeDiskPort(GuestKind.LXC, "rootfs").apply { failReadsAfterChange = true }
        assertThrows<GuestException.OutcomeUnknown> { add(unreadable, GuestKind.LXC) }
        assertEquals(1, unreadable.changes.size)
    }

    private inline fun <reified E : UseCaseException> assertRejected(
        port: FakeDiskPort,
        action: (FakeDiskPort) -> Unit,
    ) {
        assertThrows<E> { action(port) }
        assertEquals(emptyList(), port.changes)
    }

    private fun service(
        port: GuestDiskPort,
        kind: GuestKind,
        restore: GuestRestore? = null,
    ) = GuestDiskService(
        GuestFixtures.access(FakeGuestPersistencePort(GuestFixtures.guest(kind).copy(restore = restore))),
        port,
        GuestDiskProperties(maxGib = 100, maxTotalGib = 200),
    )

    private fun add(
        port: GuestDiskPort,
        kind: GuestKind,
        sizeGib: Int = 1,
        mountPath: String? = "/data",
    ) = service(port, kind).addDisk(AddGuestDiskCommand(GuestFixtures.member, VMID, sizeGib, mountPath)).disk

    private fun delete(
        port: GuestDiskPort,
        kind: GuestKind,
        slot: String,
    ) {
        service(port, kind).deleteDisk(DeleteGuestDiskCommand(GuestFixtures.member, VMID, "id-$slot"))
    }

    private class FakeDiskPort(
        kind: GuestKind,
        vararg slots: String,
        private val available: Long? = 1000 * GIB,
    ) : GuestDiskPort {
        val disks = slots.map { disk(it) }.toMutableList()
        val changes = mutableListOf<String>()
        var bootSlots = setOf(kind.rootSlot)
        var running = false
        var snapshots = false
        var missing = false
        var applyChanges = true
        var failReadsAfterChange = false
        var reads = 0

        override fun read(guest: Guest): GuestDiskState? {
            reads++
            if (failReadsAfterChange && changes.isNotEmpty()) throw GuestException.ProxmoxUnavailable
            if (missing) return null
            return GuestDiskState("n1", "digest", "local-lvm", disks.toList(), disks.map { it.slot }.toSet(), bootSlots, mountPaths())
        }

        private fun mountPaths() = disks.mapNotNull { it.mountPath }.toSet()

        override fun availableBytes(
            guest: Guest,
            state: GuestDiskState,
        ) = available

        override fun isRunning(
            guest: Guest,
            state: GuestDiskState,
        ) = running

        override fun hasSnapshots(
            guest: Guest,
            state: GuestDiskState,
        ) = snapshots

        override fun add(
            guest: Guest,
            state: GuestDiskState,
            slot: String,
            sizeGib: Int,
            mountPath: String?,
        ) {
            changes += "add $slot $sizeGib $mountPath"
            if (applyChanges) disks += disk(slot, mountPath)
        }

        override fun delete(
            guest: Guest,
            state: GuestDiskState,
            slot: String,
        ) {
            changes += "delete $slot"
            if (applyChanges) disks.removeIf { it.slot == slot }
        }
    }

    private companion object {
        fun disk(
            slot: String,
            mountPath: String? = null,
            pending: Boolean = false,
            sizeBytes: Long? = GIB,
        ) = GuestDisk("id-$slot", slot, sizeBytes, mountPath, includedInBackup = true, pending = pending)
    }
}
