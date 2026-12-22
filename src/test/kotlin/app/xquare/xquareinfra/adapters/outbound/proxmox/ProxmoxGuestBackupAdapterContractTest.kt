package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.application.guest.GuestBackupProperties
import app.xquare.xquareinfra.application.guest.GuestBackupService
import app.xquare.xquareinfra.application.guest.GuestException
import app.xquare.xquareinfra.application.guest.ports.inbound.CreateGuestBackupCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.GetGuestTaskQuery
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestBackupsQuery
import app.xquare.xquareinfra.application.guest.ports.inbound.RestoreGuestBackupCommand
import app.xquare.xquareinfra.domain.guest.GuestBackup
import app.xquare.xquareinfra.domain.guest.GuestKind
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
            f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = 120))
            f.guests.saveNew(GuestFixtures.guest(GuestKind.LXC).copy(vmid = 122))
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
    fun `복원이 거절되거나 시작을 확인하지 못하면 새 VMID 기록을 남기지 않는다`() {
        for ((reply, expected) in listOf(
            Reply(null, 500) to GuestException.ProxmoxRejected,
            Reply(null, 596) to GuestException.OutcomeUnknown,
            Reply(null, drop = true) to GuestException.OutcomeUnknown,
        )) {
            Fixture().use { f ->
                f.addBackup("b1")
                f.server.on("POST", "nodes/n2/lxc") { reply }
                assertEquals(expected, assertThrows<GuestException> { f.restore("vault:b1") })
                assertEquals(listOf(VMID), f.guests.saved.map { it.vmid })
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
            assertEquals(listOf(VMID, 120), f.guests.saved.map { it.vmid })
        }
        Fixture().use { f ->
            f.addBackup("b1")
            f.server.on("POST", "nodes/n2/lxc") {
                f.restoreTasks += upid("vzrestore", 120, user = "root@pam")
                Reply(null, drop = true)
            }
            assertThrows<GuestException.OutcomeUnknown> { f.restore("vault:b1") }
            assertEquals(listOf(VMID), f.guests.saved.map { it.vmid })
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
            start: String = "6943A1B0",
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
        var archiveConfig = "rootfs: local-lvm:vm-105-disk-0,size=8G\n"
        var available = 100 * GIB
        private val api = ProxmoxGuestApi(OkHttpClient(), server.properties, ObjectMapper())
        private val service =
            GuestBackupService(
                guests,
                ProxmoxGuestBackupAdapter(api, server.properties),
                ProxmoxGuestDiskAdapter(api),
                GuestBackupProperties(backupStorage),
            )

        init {
            val restoreType = if (kind == GuestKind.LXC) "vzrestore" else "qmrestore"
            server.get("cluster/resources") { listOf(mapOf("vmid" to VMID, "type" to kind.path, "node" to "n2")) }
            server.get("nodes/n2/${kind.path}/$VMID/config") {
                mapOf(kind.rootSlot to "local-lvm:vm-105-disk-0,size=8G", "digest" to "d")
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

        fun list(user: User = GuestFixtures.member) = service.listBackups(ListGuestBackupsQuery(user, VMID)).backups

        fun backup(user: User = GuestFixtures.member) = service.createBackup(CreateGuestBackupCommand(user, VMID)).taskId

        fun restore(
            backupId: String,
            user: User = GuestFixtures.member,
        ) = service.restoreBackup(RestoreGuestBackupCommand(user, VMID, backupId))

        fun task(
            taskId: String,
            user: User = GuestFixtures.member,
        ) = service.getTask(GetGuestTaskQuery(user, VMID, taskId)).state

        override fun close() = server.close()
    }
}
