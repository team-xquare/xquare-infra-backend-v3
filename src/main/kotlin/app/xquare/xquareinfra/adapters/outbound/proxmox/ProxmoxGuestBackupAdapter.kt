package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.application.guest.GuestException
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestBackupPort
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestBackup
import app.xquare.xquareinfra.domain.guest.GuestDisk
import app.xquare.xquareinfra.domain.guest.GuestKind
import app.xquare.xquareinfra.domain.guest.GuestTaskState
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxProperties
import app.xquare.xquareinfra.infrastructure.proxmox.number
import app.xquare.xquareinfra.infrastructure.proxmox.text
import com.fasterxml.jackson.databind.JsonNode
import org.springframework.stereotype.Component
import java.time.Instant

@Component
class ProxmoxGuestBackupAdapter(
    private val api: ProxmoxGuestApi,
    private val config: ProxmoxProperties,
) : GuestBackupPort {
    override fun locate(guest: Guest): String? = api.locate(guest)

    override fun list(
        guest: Guest,
        node: String,
        storage: String,
    ): List<GuestBackup> =
        api
            .rows("nodes/$node/storage/$storage/content", "content" to "backup", "vmid" to guest.vmid.toString())
            .filter { it.number("vmid") == guest.vmid.toLong() }
            .mapNotNull { row ->
                val id = row.text("volid")?.takeIf { it.startsWith("$storage:") } ?: return@mapNotNull null
                val createdAt = row.number("ctime") ?: return@mapNotNull null
                GuestBackup(id, Instant.ofEpochSecond(createdAt), row.number("size"))
            }

    override fun isBackupRunning(
        guest: Guest,
        node: String,
    ): Boolean =
        // 다른 사용자의 작업이나 여러 게스트를 묶은 예약 백업은 작업 목록에 안 나온다. 그때도 게스트에는 잠금이 걸린다.
        api.get("nodes/$node/${guest.kind.path}/${guest.vmid}/status/current").text("lock") == BACKUP_LOCK ||
            api
                .rows("nodes/$node/tasks", "source" to "active", "typefilter" to BACKUP_TASK, "vmid" to guest.vmid.toString())
                .isNotEmpty()

    // remove를 보내지 않으므로 오래된 백업은 스토리지의 prune-backups 설정대로 정리된다.
    override fun create(
        guest: Guest,
        node: String,
        storage: String,
    ): String {
        val answer =
            api.change(
                "POST",
                "nodes/$node/vzdump",
                "vmid" to guest.vmid.toString(),
                "storage" to storage,
                "mode" to "snapshot",
                "compress" to "zstd",
            ) { true }
        // 그 사이 게스트가 다른 노드로 옮겨졌으면 작업을 만들지 않고 "OK"로 답한다.
        if (answer.textValue() == "OK") throw GuestException.ProxmoxRejected
        return startedTask(guest, answer)
    }

    override fun restoredBytes(
        guest: Guest,
        node: String,
        backup: GuestBackup,
    ): Long? {
        val text = api.get("nodes/$node/vzdump/extractconfig", "volume" to backup.id).textValue() ?: return null
        val settings =
            text
                .lineSequence()
                .takeWhile { !it.startsWith("[") }
                .filter { !it.startsWith("#") && ": " in it }
                .associate { it.substringBefore(": ") to it.substringAfter(": ").trim() }
        val disks =
            ConfigDisk
                .parseAll(settings)
                .filter { !it.slot.startsWith(GuestDisk.DETACHED_PREFIX) && it.options["media"] != "cdrom" }
        // 호스트 경로 마운트는 root@pam만 복원할 수 있다.
        if (disks.none { it.slot == guest.kind.rootSlot } || disks.any { it.volume.startsWith("/") }) return null
        return disks.fold(0L) { sum, disk ->
            val size = disk.sizeBytes ?: return null
            if (size > Long.MAX_VALUE - sum) return null
            sum + size
        }
    }

    override fun nextFreeVmid(excluded: Set<Int>): Int? {
        val first = api.get("cluster/nextid").asText().toIntOrNull() ?: throw GuestException.ProxmoxUnavailable
        if (first !in excluded) return first
        return (first + 1..first + MAX_VMID_PROBES)
            .asSequence()
            .filter { it !in excluded }
            .firstOrNull { api.getUnlessInvalid("cluster/nextid", "vmid" to it.toString()) != null }
    }

    // force를 보내지 않으므로 그 사이 같은 VMID가 생겼으면 Proxmox가 거절한다.
    override fun restore(
        target: Guest,
        node: String,
        backup: GuestBackup,
        storage: String,
    ): String {
        val known = restoreTasks(target, node)
        val archive =
            when (target.kind) {
                GuestKind.LXC -> arrayOf("ostemplate" to backup.id, "restore" to "1")
                GuestKind.QEMU -> arrayOf("archive" to backup.id)
            }
        return try {
            val answer =
                api.change(
                    "POST",
                    "nodes/$node/${target.kind.path}",
                    "vmid" to target.vmid.toString(),
                    *archive,
                    "storage" to storage,
                    // MAC은 새로 만들지만 고정 IP는 원본과 같다. 노드가 재부팅돼도 저절로 켜지지 않게 한다.
                    "unique" to "1",
                    "onboot" to "0",
                    "start" to "0",
                ) { true }
            startedTask(target, answer)
        } catch (e: GuestException.OutcomeUnknown) {
            // 응답만 잃었을 수 있다. 우리 토큰으로 새로 생긴 복원 작업이 하나면 그 작업이다.
            startedAfter(target, node, known) ?: throw e
        }
    }

    override fun taskState(
        guest: Guest,
        taskId: String,
    ): GuestTaskState? {
        val task = TaskId.parse(taskId)?.takeIf { it.vmid == guest.vmid && it.type in guestTasks } ?: return null
        // 우리가 시작해 기록해 둔 복원은 시계가 어긋나도 이 게스트의 작업이다.
        val recorded = guest.restore?.taskId == taskId
        if (!recorded && task.startedAt < guest.createdAt.epochSecond - CLOCK_TOLERANCE_SECONDS) return null
        val status = api.getUnlessInvalid("nodes/${task.node}/tasks/$taskId/status") ?: return null
        val exit = status.text("exitstatus")
        return when {
            status.text("status") == "running" -> GuestTaskState.RUNNING
            exit == "OK" || exit?.startsWith("WARNINGS: ") == true -> GuestTaskState.SUCCEEDED
            else -> GuestTaskState.FAILED
        }
    }

    private fun startedTask(
        guest: Guest,
        answer: JsonNode,
    ): String = answer.textValue()?.takeIf { TaskId.parse(it)?.vmid == guest.vmid } ?: throw GuestException.OutcomeUnknown

    private fun startedAfter(
        target: Guest,
        node: String,
        known: Set<String>,
    ): String? =
        try {
            (restoreTasks(target, node) - known).singleOrNull()
        } catch (_: GuestException) {
            null
        }

    private fun restoreTasks(
        target: Guest,
        node: String,
    ): Set<String> =
        api
            .rows(
                "nodes/$node/tasks",
                "source" to "all",
                "typefilter" to target.kind.restoreTask,
                "vmid" to target.vmid.toString(),
            ).mapNotNull { it.text("upid") }
            .filter { TaskId.parse(it)?.user == config.tokenId }
            .toSet()

    /** `UPID:노드:pid:pstart:시작시각:종류:VMID:사용자:` */
    private data class TaskId(
        val node: String,
        val startedAt: Long,
        val type: String,
        val vmid: Int,
        val user: String,
    ) {
        companion object {
            // URL 경로에 그대로 넣으므로 사용자 부분도 구분자가 될 수 없는 문자만 받는다.
            private val pattern =
                Regex(
                    "UPID:([A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?):[0-9A-Fa-f]{8}:[0-9A-Fa-f]{8,9}:([0-9A-Fa-f]{8}):" +
                        "([a-z]+):([1-9][0-9]{2,8}):([A-Za-z0-9@!._+-]+):",
                )

            fun parse(text: String): TaskId? =
                pattern.matchEntire(text)?.destructured?.let { (node, start, type, vmid, user) ->
                    TaskId(node, start.toLong(16), type, vmid.toInt(), user)
                }
        }
    }

    private companion object {
        const val BACKUP_TASK = "vzdump"
        const val BACKUP_LOCK = "backup"
        const val CLOCK_TOLERANCE_SECONDS = 5
        const val MAX_VMID_PROBES = 50
        val guestTasks = setOf(BACKUP_TASK) + GuestKind.entries.map { it.restoreTask }

        val GuestKind.restoreTask: String
            get() =
                when (this) {
                    GuestKind.LXC -> "vzrestore"
                    GuestKind.QEMU -> "qmrestore"
                }
    }
}
