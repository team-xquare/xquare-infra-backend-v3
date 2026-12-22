package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.application.guest.GuestAccess
import app.xquare.xquareinfra.application.guest.GuestBackupProperties
import app.xquare.xquareinfra.application.guest.GuestBackupService
import app.xquare.xquareinfra.application.guest.GuestException
import app.xquare.xquareinfra.application.guest.GuestProperties
import app.xquare.xquareinfra.application.guest.ports.inbound.CreateGuestBackupCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.GetGuestTaskQuery
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestBackupsQuery
import app.xquare.xquareinfra.application.guest.ports.inbound.RestoreGuestBackupCommand
import app.xquare.xquareinfra.domain.guest.GuestBackup
import app.xquare.xquareinfra.domain.guest.GuestKind
import app.xquare.xquareinfra.domain.guest.GuestRestore
import app.xquare.xquareinfra.domain.guest.GuestTaskState
import app.xquare.xquareinfra.domain.user.User
import app.xquare.xquareinfra.testFixtures.FakeGuestPersistencePort
import app.xquare.xquareinfra.testFixtures.FakeProxmoxServer
import app.xquare.xquareinfra.testFixtures.FakeProxmoxServer.Reply
import app.xquare.xquareinfra.testFixtures.GuestFixtures
import app.xquare.xquareinfra.testFixtures.GuestFixtures.GIB
import app.xquare.xquareinfra.testFixtures.GuestFixtures.VMID
import com.fasterxml.jackson.databind.ObjectMapper
import okhttp3.OkHttpClient
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 서비스와 어댑터를 실제 HTTPS로 모의 서버에 연결한다. 모의 동작은 docs/guest-backups.md에 적은 Proxmox 소스를 따른다. */
class ProxmoxGuestBackupAdapterContractTest {
    @Test
    fun `백업을 설정한 스토리지에 시작하고 작업 ID를 돌려준다`() {
        Fixture().use { f ->
            assertEquals(upid("vzdump", VMID), f.backup())

            val write = f.server.writes.single()
            assertEquals("POST nodes/n2/vzdump", "${write.method} ${write.path}")
            assertEquals(mapOf("vmid" to "105", "storage" to "vault", "mode" to "snapshot", "compress" to "zstd"), write.params)
        }
    }

    @Test
    fun `이미 백업 중이면 새로 시작하지 않는다`() {
        Fixture().use { f ->
            f.activeBackups += upid("vzdump", VMID)
            assertThrows<GuestException.BackupInProgress> { f.backup() }
            assertEquals(emptyList(), f.server.writes)
        }
        // 예약 백업이나 다른 사용자의 백업은 작업 목록에 없고 게스트 잠금으로만 보인다.
        Fixture().use { f ->
            f.lock = "backup"
            assertThrows<GuestException.BackupInProgress> { f.backup() }
            assertEquals(emptyList(), f.server.writes)
            f.lock = "snapshot"
            f.backup()
            assertEquals(1, f.server.writes.size)
        }
    }

    @Test
    fun `백업을 시작하는 동안 온 두 번째 요청은 거절하고 끝나면 다시 받는다`() {
        Fixture().use { f ->
            var second: Throwable? = null
            f.server.on("GET", "nodes/n2/tasks") {
                second = runCatching { f.backup() }.exceptionOrNull()
                Reply(emptyList<Any>())
            }
            f.backup()
            assertEquals<Any?>(GuestException.BackupInProgress, second)
            assertEquals(1, f.server.writes.size)

            f.server.get("nodes/n2/tasks") { emptyList<Any>() }
            f.backup()
            assertEquals(2, f.server.writes.size)
        }
    }

    @Test
    fun `백업 시작 응답을 구분하고 다시 보내지 않는다`() {
        fun outcome(reply: Reply): GuestException =
            Fixture().use { f ->
                f.server.on("POST", "nodes/n2/vzdump") { reply }
                val thrown = assertThrows<GuestException> { f.backup() }
                assertEquals(1, f.server.writes.size)
                thrown
            }
        assertEquals(GuestException.ProxmoxRejected, outcome(Reply("OK")))
        assertEquals(GuestException.ProxmoxRejected, outcome(Reply(null, 403)))
        assertEquals(GuestException.OutcomeUnknown, outcome(Reply(null, 596)))
        assertEquals(GuestException.OutcomeUnknown, outcome(Reply(null, drop = true)))
        assertEquals(GuestException.OutcomeUnknown, outcome(Reply(null)))
        assertEquals(GuestException.OutcomeUnknown, outcome(Reply(upid("vzdump", 999))))
    }

    @Test
    fun `VMID가 재사용되기 전 게스트의 백업은 보이지도 복원되지도 않는다`() {
        Fixture().use { f ->
            val created = GuestFixtures.createdAt.epochSecond
            f.addBackup("old", created - 1)
            f.addBackup("same", created)
            f.addBackup("first", created + 1)
            f.addBackup("latest", created + 100)
            f.backups += mapOf("volid" to "vault:other", "vmid" to 106, "ctime" to created + 5)
            f.backups += mapOf("volid" to "vault:no-owner", "ctime" to created + 5)
            f.backups += mapOf("volid" to "vault:no-time", "vmid" to VMID)

            assertEquals(
                listOf(
                    GuestBackup("vault:latest", Instant.ofEpochSecond(created + 100), 5),
                    GuestBackup("vault:first", Instant.ofEpochSecond(created + 1), 5),
                ),
                f.list(),
            )
            for (hidden in listOf("vault:old", "vault:same", "vault:other", "vault:no-owner", "vault:no-time", "vault:missing", "")) {
                assertThrows<GuestException.BackupNotFound> { f.restore(hidden) }
            }
            assertEquals(emptyList(), f.server.writes)
        }
    }

    @Test
    fun `LXC 백업을 꺼진 새 게스트로 복원하고 같은 팀에 기록한다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            val before = Instant.now()

            val result = f.restore("vault:b1")

            assertEquals(120, result.vmid)
            assertEquals(upid("vzrestore", 120), result.taskId)
            val write = f.server.writes.single()
            assertEquals("POST nodes/n2/lxc", "${write.method} ${write.path}")
            assertEquals(
                mapOf(
                    "vmid" to "120",
                    "ostemplate" to "vault:b1",
                    "restore" to "1",
                    "storage" to "local-lvm",
                    "unique" to "1",
                    "onboot" to "0",
                    "start" to "0",
                ),
                write.params,
            )
            val restored = f.guests.findByVmid(120)!!
            assertEquals(GuestFixtures.team, restored.team)
            assertEquals(GuestKind.LXC, restored.kind)
            assertFalse(restored.createdAt < before)
            assertEquals(GuestRestore(result.taskId), restored.restore)
            assertEquals(GuestFixtures.guest(GuestKind.LXC), f.guests.findByVmid(VMID))
        }
    }

    @Test
    fun `QEMU 백업은 archive로 복원한다`() {
        Fixture(GuestKind.QEMU).use { f ->
            f.addBackup("b1")
            f.archiveConfig = "#qmdump#map:scsi0:drive-scsi0:local-lvm:raw:\nboot: order=scsi0\nide2: none,media=cdrom\n" +
                "scsi0: local-lvm:vm-105-disk-0,size=8G\n[snap]\nscsi1: local-lvm:vm-105-disk-1,size=900G\n"

            assertEquals(upid("qmrestore", 120), f.restore("vault:b1").taskId)
            val write = f.server.writes.single()
            assertEquals("nodes/n2/qemu", write.path)
            assertEquals("vault:b1", write.params["archive"])
            assertTrue(write.params.keys.none { it in setOf("force", "ostemplate", "restore") })
        }
    }

    @Test
    fun `백업에 든 디스크 크기의 합이 여유와 같으면 복원하고 모자라면 거절한다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            f.archiveConfig = "rootfs: local-lvm:vm-105-disk-0,size=8G\nmp0: local-lvm:vm-105-disk-1,mp=/data,size=4G\n" +
                "unused0: local-lvm:vm-105-disk-3\n"
            f.available = 12 * GIB - 1
            assertThrows<GuestException.InsufficientStorage> { f.restore("vault:b1") }
            assertEquals(listOf(VMID), f.guests.saved.map { it.vmid })
            f.available = 12 * GIB
            assertEquals(120, f.restore("vault:b1").vmid)
        }
    }

    @Test
    fun `호스트 경로나 크기를 알 수 없는 디스크가 든 백업은 시작하지 않는다`() {
        val root = "rootfs: local-lvm:vm-105-disk-0,size=8G\n"
        val unsupported =
            listOf(
                "",
                "hostname: app\n",
                "rootfs: local-lvm:vm-105-disk-0\n",
                root + "mp0: /mnt/host,mp=/host\n",
                root + "mp0: local-lvm:vm-105-disk-1,mp=/data\n",
                root + "mp0: local-lvm:vm-105-disk-1,mp=/data,size=8388607T\nmp1: local-lvm:vm-105-disk-2,mp=/b,size=8388607T\n",
            )
        for (config in unsupported) {
            Fixture().use { f ->
                f.addBackup("b1")
                f.archiveConfig = config
                assertThrows<GuestException.UnsupportedBackup>(config) { f.restore("vault:b1") }
                assertEquals(emptyList(), f.server.writes)
            }
        }
    }

    @Test
    fun `기록이나 Proxmox가 쓰는 VMID를 건너뛴다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            val otherTeam = GuestFixtures.team.copy(id = 11)
            f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = 120, team = otherTeam))
            f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = 122, team = otherTeam))
            f.usedVmids += 121
            assertEquals(123, f.restore("vault:b1").vmid)
        }
        Fixture().use { f ->
            f.addBackup("b1")
            f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = 120))
            f.usedVmids += 121..200
            assertThrows<GuestException.NoFreeVmid> { f.restore("vault:b1") }
            assertEquals(emptyList(), f.server.writes)
        }
    }

    @Test
    fun `복원이 거절되면 기록을 지우고 시작을 확인하지 못하면 막아 둔 채 남긴다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            f.server.on("POST", "nodes/n2/lxc") { Reply(null, 500) }
            assertThrows<GuestException.ProxmoxRejected> { f.restore("vault:b1") }
            assertEquals(listOf(VMID), f.guests.saved.map { it.vmid })
        }
        for (reply in listOf(Reply(null, 596), Reply(null, drop = true))) {
            Fixture().use { f ->
                f.addBackup("b1")
                f.server.on("POST", "nodes/n2/lxc") { reply }
                assertThrows<GuestException.OutcomeUnknown> { f.restore("vault:b1") }

                assertEquals(GuestRestore(taskId = null), f.guests.findByVmid(120)?.restore)
                f.otherGuests += 120
                assertThrows<GuestException.RestoreUnconfirmed> { f.list(vmid = 120) }
                // 먼저 보낸 복원이 진행 중일 수 있으므로 같은 팀의 새 복원도 막는다.
                assertThrows<GuestException.RestoreUnconfirmed> { f.restore("vault:b1") }
                assertEquals(1, f.server.writes.size)
            }
        }
    }

    @Test
    fun `응답만 잃었으면 우리 토큰으로 새로 생긴 복원 작업을 찾아 성공으로 답한다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            f.restoreTasks += upid("vzrestore", 120, start = "00000001")
            f.server.on("POST", "nodes/n2/lxc") {
                f.restoreTasks += upid("vzrestore", 120)
                Reply(null, drop = true)
            }
            assertEquals(upid("vzrestore", 120), f.restore("vault:b1").taskId)
            assertEquals(GuestRestore(upid("vzrestore", 120)), f.guests.findByVmid(120)?.restore)
        }
        Fixture().use { f ->
            f.addBackup("b1")
            f.server.on("POST", "nodes/n2/lxc") {
                f.restoreTasks += upid("vzrestore", 120, user = "root@pam")
                Reply(null, drop = true)
            }
            assertThrows<GuestException.OutcomeUnknown> { f.restore("vault:b1") }
            assertEquals(GuestRestore(taskId = null), f.guests.findByVmid(120)?.restore)
        }
    }

    @Test
    fun `복원이 성공으로 끝난 뒤에만 새 게스트를 쓸 수 있다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            val task = f.restore("vault:b1").taskId
            f.otherGuests += 120

            f.finish(task, null)
            assertEquals(GuestTaskState.RUNNING, f.task(task, vmid = 120))
            assertThrows<GuestException.RestoreInProgress> { f.list(vmid = 120) }
            assertThrows<GuestException.TaskNotFound> { f.task(upid("vzdump", 120), vmid = 120) }

            f.finish(task, "OK")
            assertEquals(emptyList(), f.list(vmid = 120))
            assertNull(f.guests.findByVmid(120)!!.restore)
        }
    }

    @Test
    fun `복원이 실패하고 게스트도 없으면 기록을 지운다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            val task = f.restore("vault:b1").taskId
            f.finish(task, "unable to restore")

            assertEquals(GuestTaskState.FAILED, f.task(task, vmid = 120))
            assertEquals(listOf(VMID), f.guests.saved.map { it.vmid })
            assertThrows<GuestException.GuestNotFound> { f.list(vmid = 120) }
        }
    }

    @Test
    fun `복원이 도중에 실패하면 같은 VMID에 생긴 다른 게스트를 팀에 열지 않는다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            val task = f.restore("vault:b1").taskId
            f.finish(task, "unable to restore")
            f.otherGuests += 120

            assertThrows<GuestException.RestoreUnconfirmed> { f.list(vmid = 120) }
            assertThrows<GuestException.RestoreUnconfirmed> { f.backup(vmid = 120) }
            assertThrows<GuestException.RestoreUnconfirmed> { f.task(task, vmid = 120) }
            assertEquals(GuestRestore(task), f.guests.findByVmid(120)?.restore)
            assertEquals(1, f.server.writes.size)
        }
    }

    @Test
    fun `팀마다 한 번에 하나만 복원하고 끝나면 다시 받는다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            val task = f.restore("vault:b1").taskId
            f.finish(task, null)
            assertThrows<GuestException.RestoreInProgress> { f.restore("vault:b1") }
            assertEquals(listOf(VMID, 120), f.guests.saved.map { it.vmid })
            assertEquals(1, f.server.writes.size)

            f.finish(task, "OK")
            assertEquals(121, f.restore("vault:b1").vmid)
        }
        Fixture().use { f ->
            f.addBackup("b1")
            val otherTeam = GuestFixtures.team.copy(id = 11)
            f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = 130, team = otherTeam, restore = GuestRestore(null)))
            assertEquals(120, f.restore("vault:b1").vmid)
        }
    }

    @Test
    fun `동시에 온 다른 복원이 먼저 기록을 잡았으면 물러난다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            val rival = GuestFixtures.guest(GuestKind.LXC).copy(id = 7, vmid = 121, restore = GuestRestore(null))
            f.guests.afterSave = { f.guests.saved += rival }

            assertThrows<GuestException.RestoreInProgress> { f.restore("vault:b1") }

            assertEquals(listOf(VMID, 121), f.guests.saved.map { it.vmid })
            assertEquals(emptyList(), f.server.writes)
        }
    }

    @Test
    fun `게스트 세 개를 다 쓴 팀도 네 개까지는 복원한다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            val otherTeam = GuestFixtures.team.copy(id = 11)
            for (vmid in 130..133) f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = vmid, team = otherTeam))
            f.guests.saveNew(GuestFixtures.guest(GuestKind.QEMU).copy(vmid = 106))
            f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = 107))

            val task = f.restore("vault:b1").taskId
            f.finish(task, "OK")
            assertEquals(4, f.guests.countByTeam(10))

            assertThrows<GuestException.GuestQuotaExceeded> { f.restore("vault:b1") }
            assertEquals(4, f.guests.countByTeam(10))
            assertEquals(1, f.server.writes.size)
        }
    }

    @Test
    fun `실패해서 지워진 복원은 게스트 수에 들어가지 않는다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            for (vmid in 106..107) f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = vmid))
            f.finish(f.restore("vault:b1").taskId, "unable to restore")

            assertEquals(120, f.restore("vault:b1").vmid)
            assertEquals(4, f.guests.countByTeam(10))
        }
    }

    @Test
    fun `복원 기록을 잡는 사이 팀의 게스트가 다 차면 물러난다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            for (vmid in 106..107) f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = vmid))
            f.guests.afterSave = { f.guests.saved += GuestFixtures.guest(GuestKind.LXC).copy(id = 7, vmid = 108) }

            assertThrows<GuestException.GuestQuotaExceeded> { f.restore("vault:b1") }

            assertEquals(listOf(VMID, 106, 107, 108), f.guests.saved.map { it.vmid })
            assertEquals(emptyList(), f.server.writes)
        }
    }

    @Test
    fun `VMID가 재사용되기 전에 시작한 작업은 조회하지 않는다`() {
        Fixture().use { f ->
            val created = GuestFixtures.createdAt.epochSecond
            for ((start, visible) in listOf(created - 6 to false, created - 5 to true, created to true)) {
                val task = upid("vzdump", VMID, start = "%08X".format(start))
                f.finish(task, "OK")
                if (visible) {
                    assertEquals(GuestTaskState.SUCCEEDED, f.task(task))
                } else {
                    assertThrows<GuestException.TaskNotFound> { f.task(task) }
                }
            }
        }
    }

    @Test
    fun `작업 상태를 진행 중 성공 실패로 나눈다`() {
        Fixture().use { f ->
            val task = upid("vzdump", VMID)
            val expected =
                listOf(
                    mapOf("status" to "running") to GuestTaskState.RUNNING,
                    mapOf("status" to "stopped", "exitstatus" to "OK") to GuestTaskState.SUCCEEDED,
                    mapOf("status" to "stopped", "exitstatus" to "WARNINGS: 2") to GuestTaskState.SUCCEEDED,
                    mapOf("status" to "stopped", "exitstatus" to "job errors") to GuestTaskState.FAILED,
                    mapOf("status" to "stopped", "exitstatus" to "unexpected status") to GuestTaskState.FAILED,
                    mapOf("status" to "stopped") to GuestTaskState.FAILED,
                )
            for ((answer, state) in expected) {
                f.server.get("nodes/n2/tasks/$task/status") { answer }
                assertEquals(state, f.task(task), answer.toString())
            }
            f.server.on("GET", "nodes/n2/tasks/$task/status") { Reply(null, 400) }
            assertThrows<GuestException.TaskNotFound> { f.task(task) }
            f.server.on("GET", "nodes/n2/tasks/$task/status") { Reply(null, 500) }
            assertThrows<GuestException.ProxmoxUnavailable> { f.task(task) }
        }
    }

    @Test
    fun `다른 게스트나 다른 종류의 작업 ID로는 조회하지 않는다`() {
        Fixture().use { f ->
            val rejected =
                listOf(
                    "",
                    "UPID:",
                    upid("vzdump", 106),
                    upid("vzdestroy", VMID),
                    upid("vzdump", VMID, user = "a/../../status"),
                    upid("vzdump", VMID, user = "a\\b"),
                    upid("vzdump", VMID) + "/log",
                    upid("vzdump", VMID).replace("n2", "../n2"),
                )
            for (task in rejected) {
                assertThrows<GuestException.TaskNotFound>(task) { f.task(task) }
            }
            assertEquals(0, f.server.calls.size)
        }
    }

    @Test
    fun `팀원이 아니거나 백업 스토리지 설정이 없으면 Proxmox를 부르지 않는다`() {
        Fixture().use { f ->
            f.addBackup("b1")
            val outsider = GuestFixtures.outsider
            assertThrows<CommonException.NotTeamMember> { f.list(outsider) }
            assertThrows<CommonException.NotTeamMember> { f.backup(outsider) }
            assertThrows<CommonException.NotTeamMember> { f.restore("vault:b1", outsider) }
            assertThrows<CommonException.NotTeamMember> { f.task(upid("vzdump", VMID), outsider) }
            assertEquals(0, f.server.calls.size)
        }
        Fixture(backupStorage = " ").use { f ->
            assertThrows<GuestException.BackupNotConfigured> { f.list() }
            assertThrows<GuestException.BackupNotConfigured> { f.backup() }
            assertThrows<GuestException.BackupNotConfigured> { f.restore("vault:b1") }
            assertEquals(0, f.server.calls.size)
        }
    }

    private companion object {
        fun upid(
            type: String,
            vmid: Int,
            start: String = "6B0E1000",
            user: String = "fixture",
        ) = "UPID:n2:0000ABCD:00112233:$start:$type:$vmid:$user:"
    }

    private class Fixture(
        kind: GuestKind = GuestKind.LXC,
        backupStorage: String = "vault",
    ) : AutoCloseable {
        val server = FakeProxmoxServer()
        val guests = FakeGuestPersistencePort(GuestFixtures.guest(kind))
        val backups = mutableListOf<Map<String, Any>>()
        val activeBackups = mutableListOf<String>()
        val restoreTasks = mutableListOf<String>()
        val usedVmids = mutableSetOf<Int>()
        val otherGuests = mutableSetOf<Int>()
        var archiveConfig = "rootfs: local-lvm:vm-105-disk-0,size=8G\n"
        var available = 100 * GIB
        var lock: String? = null
        private val api = ProxmoxGuestApi(OkHttpClient(), server.properties, ObjectMapper())
        private val backupPort = ProxmoxGuestBackupAdapter(api, server.properties)
        private val service =
            GuestBackupService(
                GuestAccess(guests, backupPort),
                guests,
                backupPort,
                ProxmoxGuestDiskAdapter(api),
                GuestBackupProperties(backupStorage),
                GuestProperties(),
            )

        init {
            val restoreType = if (kind == GuestKind.LXC) "vzrestore" else "qmrestore"
            server.get("cluster/resources") {
                (otherGuests + VMID).map { mapOf("vmid" to it, "type" to kind.path, "node" to "n2") }
            }
            server.get("nodes/n2/${kind.path}/$VMID/config") {
                mapOf(kind.rootSlot to "local-lvm:vm-105-disk-0,size=8G", "digest" to "d")
            }
            for (vmid in listOf(VMID, 120)) {
                server.get("nodes/n2/${kind.path}/$vmid/status/current") { mapOf("status" to "running", "lock" to lock) }
            }
            server.get("nodes/n2/storage") {
                listOf(
                    mapOf("storage" to "local-lvm", "active" to 1, "enabled" to 1, "content" to "images,rootdir", "avail" to available),
                )
            }
            server.get("nodes/n2/storage/vault/content") { backups }
            server.get("nodes/n2/storage/local-lvm/content") { emptyList<Any>() }
            server.get("nodes/n2/vzdump/extractconfig") { archiveConfig }
            server.on("GET", "nodes/n2/tasks") { call ->
                val tasks = if (call.params["typefilter"] == "vzdump") activeBackups else restoreTasks
                Reply(tasks.map { mapOf("upid" to it) })
            }
            server.on("GET", "cluster/nextid") { call ->
                val asked = call.params["vmid"]?.toInt()
                if (asked in usedVmids) Reply(null, 400) else Reply((asked ?: 120).toString())
            }
            server.on("POST", "nodes/n2/vzdump") { Reply(upid("vzdump", VMID)) }
            server.on("POST", "nodes/n2/${kind.path}") { Reply(upid(restoreType, it.params.getValue("vmid").toInt())) }
        }

        fun addBackup(
            name: String,
            createdAt: Long = GuestFixtures.createdAt.epochSecond + 60,
        ) {
            backups += mapOf("volid" to "vault:$name", "vmid" to VMID, "ctime" to createdAt, "size" to 5)
        }

        fun list(
            user: User = GuestFixtures.member,
            vmid: Int = VMID,
        ) = service.listBackups(ListGuestBackupsQuery(user, vmid)).backups

        /** 작업을 끝난 것으로 만든다. [exit]이 null이면 진행 중이다. */
        fun finish(
            task: String,
            exit: String?,
        ) = server.get("nodes/n2/tasks/$task/status") {
            if (exit == null) mapOf("status" to "running") else mapOf("status" to "stopped", "exitstatus" to exit)
        }

        fun backup(
            user: User = GuestFixtures.member,
            vmid: Int = VMID,
        ) = service.createBackup(CreateGuestBackupCommand(user, vmid)).taskId

        fun restore(
            backupId: String,
            user: User = GuestFixtures.member,
        ) = service.restoreBackup(RestoreGuestBackupCommand(user, VMID, backupId))

        fun task(
            taskId: String,
            user: User = GuestFixtures.member,
            vmid: Int = VMID,
        ) = service.getTask(GetGuestTaskQuery(user, vmid, taskId)).state

        override fun close() = server.close()
    }
}
