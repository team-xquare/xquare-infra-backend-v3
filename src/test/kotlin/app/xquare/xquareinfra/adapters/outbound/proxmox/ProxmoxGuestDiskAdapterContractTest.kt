package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.application.guest.GuestDiskProperties
import app.xquare.xquareinfra.application.guest.GuestDiskService
import app.xquare.xquareinfra.application.guest.GuestException
import app.xquare.xquareinfra.application.guest.ports.inbound.AddGuestDiskCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.DeleteGuestDiskCommand
import app.xquare.xquareinfra.application.guest.ports.inbound.ListGuestDisksQuery
import app.xquare.xquareinfra.domain.guest.GuestDisk
import app.xquare.xquareinfra.domain.guest.GuestKind
import app.xquare.xquareinfra.testFixtures.FakeGuestPersistencePort
import app.xquare.xquareinfra.testFixtures.FakeProxmoxServer
import app.xquare.xquareinfra.testFixtures.FakeProxmoxServer.Call
import app.xquare.xquareinfra.testFixtures.FakeProxmoxServer.Reply
import app.xquare.xquareinfra.testFixtures.GuestFixtures
import app.xquare.xquareinfra.testFixtures.GuestFixtures.GIB
import app.xquare.xquareinfra.testFixtures.GuestFixtures.VMID
import com.fasterxml.jackson.databind.ObjectMapper
import okhttp3.OkHttpClient
import org.junit.jupiter.api.assertThrows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 서비스와 어댑터를 실제 HTTPS로 모의 서버에 연결한다. 모의 동작은 docs/guest-disks.md에 적은 Proxmox 소스를 따른다. */
class ProxmoxGuestDiskAdapterContractTest {
    @Test
    fun `LXC 디스크는 백업에 포함되도록 루트와 같은 스토리지에 만든다`() {
        Fixture(GuestKind.LXC).use { f ->
            val disk = f.add(8, "/data")

            assertEquals(GuestDisk("local-lvm:vm-105-disk-1@1001", "mp0", 8 * GIB, "/data", includedInBackup = true), disk)
            val write = f.server.writes.single()
            assertEquals("PUT", write.method)
            assertEquals("nodes/n2/lxc/105/config", write.path)
            assertEquals(mapOf("mp0" to "local-lvm:8,mp=/data,backup=1", "digest" to "digest-0"), write.params)
            assertEquals(setOf<String?>("PVEAPIToken=fixture=sample"), f.server.authorizations.toSet())
        }
    }

    @Test
    fun `QEMU 디스크는 scsi 슬롯에 만들고 hotplug가 안 되면 반영 대기로 표시한다`() {
        Fixture(GuestKind.QEMU).use { f ->
            assertEquals(GuestDisk("local-lvm:vm-105-disk-1@1001", "scsi1", 8 * GIB, null, includedInBackup = true), f.add(8, null))
            assertEquals(
                mapOf("scsi1" to "local-lvm:8", "digest" to "digest-0"),
                f.server.writes
                    .single()
                    .params,
            )
        }
        Fixture(GuestKind.QEMU).use { f ->
            f.deferAdds = true
            assertEquals(
                GuestDisk("local-lvm:vm-105-disk-1@1001", "scsi1", 8 * GIB, null, includedInBackup = true, pending = true),
                f.add(8, null),
            )
        }
    }

    @Test
    fun `목록은 게스트가 소유한 볼륨만 보여 주고 호스트 경로는 숨긴다`() {
        Fixture(GuestKind.LXC).use { f ->
            f.config["mp0"] = "local-lvm:vm-105-disk-1,mp=/data,size=512M"
            f.config["mp1"] = "/mnt/host-secret,mp=/host"
            f.config["mp2"] = "local-lvm:vm-999-disk-0,mp=/other,size=1G"
            f.config["unused0"] = "local-lvm:vm-105-disk-7"

            assertEquals(
                listOf(
                    GuestDisk("local-lvm:vm-105-disk-0@1000", "rootfs", 8 * GIB, null, includedInBackup = true),
                    GuestDisk("local-lvm:vm-105-disk-1@1001", "mp0", 512L * 1024 * 1024, "/data", includedInBackup = false),
                    GuestDisk("local-lvm:vm-105-disk-7@1002", "unused0", GIB, null, includedInBackup = false),
                ),
                f.list(),
            )
            // 숨긴 슬롯도 비어 있는 것으로 보지 않는다.
            assertEquals("mp3", f.add(1, "/new").slot)
            assertThrows<GuestException.DiskNotFound> { f.deleteById("/mnt/host-secret") }
            assertThrows<GuestException.MountPathInUse> { f.add(1, "/host") }
        }
    }

    @Test
    fun `목록을 본 뒤 같은 자리에 새로 만든 디스크는 지우지 않는다`() {
        Fixture(GuestKind.LXC).use { f ->
            val listed = f.add(8, "/data")
            val config = f.config.toMap()
            f.deleteById(listed.id)
            val replacement = f.add(8, "/data")
            // Proxmox가 볼륨 이름까지 다시 써서 설정은 완전히 같다.
            assertEquals(config, f.config.toMap())

            assertThrows<GuestException.DiskNotFound> { f.deleteById(listed.id) }
            assertEquals(config, f.config.toMap())
            f.deleteById(replacement.id)
            assertEquals(setOf("rootfs"), f.config.keys)
        }
    }

    @Test
    fun `스토리지가 생성 시각을 주지 않으면 볼륨 이름으로 구분한다`() {
        Fixture(GuestKind.LXC).use { f ->
            f.reportsCreation = false
            assertEquals("local-lvm:vm-105-disk-1", f.add(8, "/data").id)
            f.deleteById("local-lvm:vm-105-disk-1")
            assertEquals(setOf("rootfs"), f.config.keys)
        }
    }

    @Test
    fun `떼어 낸 뒤 게스트가 켜졌으면 볼륨을 남긴다`() {
        for (kind in GuestKind.entries) {
            Fixture(kind).use { f ->
                val slot = kind.dataSlots.first()
                f.config[slot] = "local-lvm:vm-105-disk-1,size=1G"
                f.beforeWrite = { f.status = "running" }

                assertThrows<GuestException.OutcomeUnknown> { f.delete(slot) }

                assertEquals(1, f.server.writes.size)
                assertEquals("local-lvm:vm-105-disk-1", f.config["unused0"])
            }
        }
    }

    @Test
    fun `LXC 디스크 삭제는 떼어 낸 바로 그 볼륨까지 지운다`() {
        Fixture(GuestKind.LXC).use { f ->
            f.config["mp0"] = "local-lvm:vm-105-disk-1,mp=/data,size=1G"
            f.config["unused0"] = "local-lvm:vm-105-disk-9"

            f.delete("mp0")

            assertEquals(
                listOf(mapOf("delete" to "mp0", "digest" to "digest-0"), mapOf("delete" to "unused1", "digest" to "digest-1")),
                f.server.writes.map { it.params },
            )
            assertEquals(setOf("rootfs", "unused0"), f.config.keys)
            assertEquals("local-lvm:vm-105-disk-9", f.config["unused0"])
        }
    }

    @Test
    fun `LXC 볼륨 제거가 실패하면 결과 불명으로 답하고 남은 볼륨을 다시 지울 수 있다`() {
        Fixture(GuestKind.LXC).use { f ->
            f.config["mp0"] = "local-lvm:vm-105-disk-1,mp=/data,size=1G"
            f.intercept = { if (it.params["delete"] == "unused0") Reply(null, 500) else null }

            assertThrows<GuestException.OutcomeUnknown> { f.delete("mp0") }
            assertEquals(listOf("rootfs", "unused0"), f.list().map { it.slot })

            f.intercept = { null }
            f.delete("unused0")
            assertEquals(setOf("rootfs"), f.config.keys)
        }
    }

    @Test
    fun `QEMU 볼륨 제거가 실패해도 삭제 예약을 남기지 않고 다시 지울 수 있다`() {
        Fixture(GuestKind.QEMU).use { f ->
            f.config["scsi1"] = "local-lvm:vm-105-disk-1,size=1G"
            f.failVolumeRemoval = true

            assertThrows<GuestException.OutcomeUnknown> { f.delete("scsi1") }
            assertEquals(emptySet(), f.pendingDeletes)
            assertEquals(listOf("scsi0", "unused0"), f.list().map { it.slot })

            f.failVolumeRemoval = false
            f.delete("unused0")
            assertEquals(setOf("scsi0"), f.config.keys)
        }
    }

    @Test
    fun `확인한 뒤 컨테이너가 켜지면 삭제가 미뤄지므로 결과 불명이다`() {
        Fixture(GuestKind.LXC).use { f ->
            f.config["mp0"] = "local-lvm:vm-105-disk-1,mp=/data,size=1G"
            f.deferDeletes = true

            assertThrows<GuestException.OutcomeUnknown> { f.delete("mp0") }
            assertEquals(1, f.server.writes.size)
            assertTrue(f.list().single { it.slot == "mp0" }.pending)
        }
    }

    @Test
    fun `QEMU 디스크도 떼어 낸 뒤 지우고 부팅 순서에 있으면 거절한다`() {
        Fixture(GuestKind.QEMU).use { f ->
            f.config["scsi1"] = "local-lvm:vm-105-disk-1,size=1G"
            f.config["scsi2"] = "local-lvm:vm-105-disk-2,size=1G"
            f.config["boot"] = "order=scsi0;scsi2"

            assertThrows<GuestException.DiskNotDeletable> { f.delete("scsi2") }
            f.delete("scsi1")

            assertEquals(
                listOf(mapOf("delete" to "scsi1", "digest" to "digest-0"), mapOf("delete" to "unused0", "digest" to "digest-1")),
                f.server.writes.map { it.params },
            )
        }
    }

    @Test
    fun `실행 중이거나 스냅샷이 있으면 변경 요청을 보내지 않는다`() {
        Fixture(GuestKind.LXC).use { f ->
            f.config["mp0"] = "local-lvm:vm-105-disk-1,mp=/data,size=1G"
            f.status = "running"
            assertThrows<GuestException.GuestRunning> { f.delete("mp0") }
            f.status = null
            assertThrows<GuestException.GuestRunning> { f.delete("mp0") }
            f.status = "stopped"
            f.snapshots += "before-upgrade"
            assertThrows<GuestException.GuestHasSnapshots> { f.delete("mp0") }
            assertEquals(emptyList(), f.server.writes)
        }
    }

    @Test
    fun `오류 응답은 설정이 그대로일 때만 거절이고 나머지는 결과 불명이며 다시 보내지 않는다`() {
        fun outcome(reply: (Fixture, Call) -> Reply?): GuestException =
            Fixture(GuestKind.LXC).use { f ->
                f.intercept = { reply(f, it) }
                val thrown = assertThrows<GuestException> { f.add(1, "/data") }
                assertEquals(1, f.server.writes.size)
                thrown
            }

        assertEquals(GuestException.ProxmoxRejected, outcome { _, _ -> Reply(null, 400) })
        assertEquals(GuestException.ProxmoxRejected, outcome { _, _ -> Reply(null, 500) })
        assertEquals(
            GuestException.OutcomeUnknown,
            outcome { f, _ ->
                f.revision++
                Reply(null, 500)
            },
        )
        for (status in listOf(502, 504, 595, 596)) {
            assertEquals(GuestException.OutcomeUnknown, outcome { _, _ -> Reply(null, status) }, "HTTP $status")
        }
        assertEquals(GuestException.OutcomeUnknown, outcome { _, _ -> Reply(null, drop = true) })
    }

    @Test
    fun `읽은 뒤 설정이 바뀌면 Proxmox가 digest로 막는다`() {
        Fixture(GuestKind.LXC).use { f ->
            f.beforeWrite = {
                f.config["mp0"] = "local-lvm:vm-105-disk-5,mp=/other,size=1G"
                f.revision++
            }
            assertThrows<GuestException.OutcomeUnknown> { f.add(1, "/data") }
            assertEquals("local-lvm:vm-105-disk-5,mp=/other,size=1G", f.config["mp0"])
        }
    }

    @Test
    fun `같은 VMID라도 종류가 다르거나 없으면 게스트가 없는 것으로 본다`() {
        Fixture(GuestKind.LXC).use { f ->
            f.resourceType = "qemu"
            assertThrows<GuestException.GuestNotFound> { f.list() }
            f.resourceType = null
            assertThrows<GuestException.GuestNotFound> { f.list() }
        }
    }

    @Test
    fun `조회 실패와 쓸 수 없는 스토리지에서는 변경하지 않는다`() {
        Fixture(GuestKind.LXC).use { f ->
            f.storage = f.storage + ("content" to "images")
            assertThrows<GuestException.InsufficientStorage> { f.add(1, "/data") }
            f.storage = f.storage + mapOf("content" to "images,rootdir", "active" to 0)
            assertThrows<GuestException.InsufficientStorage> { f.add(1, "/data") }
            f.server.on("GET", "nodes/n2/storage") { Reply(null, 403) }
            assertThrows<GuestException.ProxmoxUnavailable> { f.add(1, "/data") }
            f.config["rootfs"] = "/mnt/host,size=1G"
            assertThrows<GuestException.UnsupportedGuest> { f.add(1, "/data") }
            assertEquals(emptyList(), f.server.writes)
        }
    }

    @Test
    fun `크기 단위를 1024 배수로 읽고 넘치거나 모르는 값은 비운다`() {
        assertEquals(1024L, ConfigDisk.parseSize("1K"))
        assertEquals(3L * 1024 * GIB, ConfigDisk.parseSize("3T"))
        assertEquals(4096L, ConfigDisk.parseSize("4096"))
        for (invalid in listOf("", "G", "-1G", "1.5G", "1P", "9223372036854775807K", "99999999999999999999")) {
            assertNull(ConfigDisk.parseSize(invalid), invalid)
        }
    }

    private class Fixture(
        private val kind: GuestKind,
    ) : AutoCloseable {
        val server = FakeProxmoxServer()
        val config =
            sortedMapOf(
                compareBy<String> { it != kind.rootSlot }.thenBy { it },
                kind.rootSlot to "local-lvm:vm-105-disk-0,size=8G",
            )
        private val pendingAdds = mutableMapOf<String, String>()
        val pendingDeletes = mutableSetOf<String>()
        var failVolumeRemoval = false
        val snapshots = mutableListOf<String>()
        var revision = 0
        var status: String? = "stopped"
        var resourceType: String? = kind.path
        var deferAdds = false
        var deferDeletes = false
        var intercept: (Call) -> Reply? = { null }
        var beforeWrite: () -> Unit = {}
        var storage: Map<String, Any> =
            mapOf("storage" to "local-lvm", "active" to 1, "enabled" to 1, "content" to "images,rootdir", "avail" to 100 * GIB)
        var reportsCreation = true
        private val createdAt = mutableMapOf<String, Int>()
        private var clock = 1000
        private val api = ProxmoxGuestApi(OkHttpClient(), server.properties, ObjectMapper())
        private val service =
            GuestDiskService(
                GuestFixtures.access(FakeGuestPersistencePort(GuestFixtures.guest(kind))),
                ProxmoxGuestDiskAdapter(api),
                GuestDiskProperties(maxGib = 100),
            )

        init {
            val base = "nodes/n2/${kind.path}/$VMID"
            server.get("cluster/resources") {
                listOf(mapOf("vmid" to 104, "type" to "lxc", "node" to "n1")) +
                    listOfNotNull(resourceType?.let { mapOf("vmid" to VMID, "type" to it, "node" to "n2") })
            }
            server.on("GET", "$base/config") { call ->
                val planned = config + pendingAdds - pendingDeletes
                Reply((if (call.params["current"] == "1") config else planned) + ("digest" to "digest-$revision"))
            }
            server.get("$base/status/current") { mapOf("status" to status) }
            server.get("$base/snapshot") { (snapshots + "current").map { mapOf("name" to it) } }
            server.get("nodes/n2/storage") { listOf(storage) }
            server.get("nodes/n2/storage/local-lvm/content") {
                volumes().map {
                    mapOf("volid" to it, "size" to GIB) + if (reportsCreation) mapOf("ctime" to createdAt.getValue(it)) else emptyMap()
                }
            }
            server.on("PUT", "$base/config") { call -> intercept(call) ?: update(call) }
        }

        private fun volumes(): Set<String> {
            val volumes = (config.values + pendingAdds.values).map { it.substringBefore(',') }.filter { "vm-$VMID-disk-" in it }.toSet()
            createdAt.keys.retainAll(volumes)
            volumes.forEach { volume -> createdAt.getOrPut(volume) { clock++ } }
            return volumes
        }

        private fun update(call: Call): Reply {
            volumes()
            beforeWrite()
            if (call.params["digest"] != "digest-$revision") return Reply(null, 500)
            call.params["delete"]?.let { slot ->
                val value = config[slot] ?: return Reply(null)
                val forced = call.params["force"] == "1"
                if (failVolumeRemoval && slot.startsWith("unused")) return Reply(null, 500)
                if (failVolumeRemoval && forced) {
                    // QEMU는 삭제를 pending에 먼저 저장하므로 볼륨 제거가 실패해도 예약이 남는다.
                    pendingDeletes += slot
                    revision++
                    return Reply(null, 400)
                }
                if (deferDeletes) {
                    pendingDeletes += slot
                } else {
                    config.remove(slot)
                    if (!forced && !slot.startsWith("unused")) {
                        config[generateSequence(0) { it + 1 }.map { "unused$it" }.first { it !in config }] = value.substringBefore(',')
                    }
                }
            }
            for ((slot, value) in call.params - setOf("delete", "digest", "force")) {
                val (storage, size) = value.substringBefore(',').split(':')
                val options = value.split(',').drop(1) + "size=${size}G"
                val target = if (deferAdds) pendingAdds else config
                // Proxmox는 지운 볼륨의 번호를 포함해 비어 있는 가장 낮은 번호를 쓴다.
                val volume = generateSequence(0) { it + 1 }.map { "$storage:vm-$VMID-disk-$it" }.first { it !in volumes() }
                target[slot] = "$volume,${options.joinToString(",")}"
            }
            volumes()
            revision++
            return Reply(null)
        }

        fun list() = service.listDisks(ListGuestDisksQuery(GuestFixtures.member, VMID)).disks

        fun add(
            sizeGib: Int,
            mountPath: String?,
        ) = service.addDisk(AddGuestDiskCommand(GuestFixtures.member, VMID, sizeGib, mountPath)).disk

        fun delete(slot: String) = deleteById(list().single { it.slot == slot }.id)

        fun deleteById(diskId: String) {
            service.deleteDisk(DeleteGuestDiskCommand(GuestFixtures.member, VMID, diskId))
        }

        override fun close() = server.close()
    }
}
