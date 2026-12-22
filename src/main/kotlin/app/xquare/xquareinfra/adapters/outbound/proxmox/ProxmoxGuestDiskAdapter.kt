package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.application.guest.GuestException
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestDiskPort
import app.xquare.xquareinfra.application.guest.ports.outbound.GuestDiskState
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestDisk
import app.xquare.xquareinfra.domain.guest.GuestKind
import app.xquare.xquareinfra.infrastructure.proxmox.number
import app.xquare.xquareinfra.infrastructure.proxmox.store
import app.xquare.xquareinfra.infrastructure.proxmox.text
import org.springframework.stereotype.Component

@Component
class ProxmoxGuestDiskAdapter(
    private val api: ProxmoxGuestApi,
) : GuestDiskPort {
    override fun read(guest: Guest): GuestDiskState? {
        val node = api.locate(guest) ?: return null
        // current=1은 지금 적용된 값, 기본값은 재시작 뒤 적용될 변경까지 합친 값이다.
        val current = config(guest, node, "current" to "1")
        val planned = config(guest, node)
        val currentDisks = ConfigDisk.parseAll(current)
        val plannedDisks = ConfigDisk.parseAll(planned)
        val currentSlots = currentDisks.map { it.slot }.toSet()
        val plannedSlots = plannedDisks.map { it.slot }.toSet()
        val root = currentDisks.find { it.slot == guest.kind.rootSlot } ?: throw GuestException.UnsupportedGuest
        if (!root.isOwnedBy(guest.vmid)) throw GuestException.UnsupportedGuest
        val owned = (currentDisks + plannedDisks.filter { it.slot !in currentSlots }).filter { it.isOwnedBy(guest.vmid) }
        val storages = owned.map { it.storage }.toSet()
        val stored = storages.flatMap { storedVolumes(guest, node, it) }.toMap()
        return GuestDiskState(
            node = node,
            digest = current["digest"] ?: throw GuestException.ProxmoxUnavailable,
            rootStorage = root.storage,
            disks =
                owned.map {
                    it.toGuestDisk(guest.kind, stored[it.volume], pending = it.slot !in currentSlots || it.slot !in plannedSlots)
                },
            occupiedSlots = currentSlots + plannedSlots,
            bootSlots = setOf(guest.kind.rootSlot) + bootSlots(current) + bootSlots(planned),
            mountPaths = (currentDisks + plannedDisks).mapNotNull { it.options["mp"]?.trimEnd('/') }.toSet(),
        )
    }

    override fun availableBytes(
        guest: Guest,
        state: GuestDiskState,
    ): Long? = api.rows("nodes/${state.node}/storage").store(state.rootStorage, guest.kind.diskContent)?.number("avail")

    // 모르는 상태는 실행 중으로 본다.
    override fun isRunning(
        guest: Guest,
        state: GuestDiskState,
    ): Boolean = api.get("${path(guest, state.node)}/status/current").text("status") != "stopped"

    override fun hasSnapshots(
        guest: Guest,
        state: GuestDiskState,
    ): Boolean = api.rows("${path(guest, state.node)}/snapshot").any { it.text("name") != "current" }

    override fun add(
        guest: Guest,
        state: GuestDiskState,
        slot: String,
        sizeGib: Int,
        mountPath: String?,
    ) {
        val volume = "${state.rootStorage}:$sizeGib"
        val value =
            when (guest.kind) {
                GuestKind.LXC -> "$volume,mp=$mountPath,backup=1"
                GuestKind.QEMU -> volume
            }
        update(guest, state.node, state.digest, slot to value)
    }

    override fun delete(
        guest: Guest,
        state: GuestDiskState,
        slot: String,
    ) {
        if (slot.startsWith(GuestDisk.DETACHED_PREFIX)) {
            update(guest, state.node, state.digest, "delete" to slot)
            return
        }
        // 먼저 떼어 unusedN으로 만들고, 같은 볼륨인지 확인한 뒤 그 항목을 지운다. LXC는 force 삭제가 없고,
        // QEMU의 force 삭제는 볼륨 제거가 실패하면 예약이 남아 다음 변경이나 시작 때 지워진다.
        val before = config(guest, state.node, "current" to "1")
        val volume = ConfigDisk.parseAll(before).find { it.slot == slot }?.volume
        if (volume == null || before["digest"] != state.digest) throw GuestException.ProxmoxRejected
        update(guest, state.node, state.digest, "delete" to slot)
        try {
            val after = config(guest, state.node, "current" to "1")
            val detached =
                ConfigDisk.parseAll(after).singleOrNull { it.slot.startsWith(GuestDisk.DETACHED_PREFIX) && it.volume == volume }
            val digest = after["digest"]
            // 확인한 뒤 게스트가 켜졌으면 쓰고 있던 디스크일 수 있으므로 볼륨은 남긴다.
            if (detached == null || digest == null || isRunning(guest, state)) throw GuestException.OutcomeUnknown
            update(guest, state.node, digest, "delete" to detached.slot)
        } catch (_: GuestException) {
            // 이미 떼어 냈으므로 뒤 단계가 거절돼도 "바뀐 것 없음"이 아니다. 남은 볼륨은 unusedN으로 조회된다.
            throw GuestException.OutcomeUnknown
        }
    }

    private fun storedVolumes(
        guest: Guest,
        node: String,
        storage: String,
    ): List<Pair<String, StoredVolume>> =
        api
            .rows("nodes/$node/storage/$storage/content", "vmid" to guest.vmid.toString())
            .mapNotNull { row -> row.text("volid")?.let { it to StoredVolume(row.number("ctime"), row.number("size")) } }

    private fun update(
        guest: Guest,
        node: String,
        digest: String,
        vararg form: Pair<String, String>,
    ) {
        api.change("PUT", "${path(guest, node)}/config", *form, "digest" to digest) {
            config(guest, node, "current" to "1")["digest"] == digest
        }
    }

    private fun config(
        guest: Guest,
        node: String,
        vararg query: Pair<String, String>,
    ): Map<String, String> {
        val data = api.get("${path(guest, node)}/config", *query)
        if (!data.isObject) throw GuestException.ProxmoxUnavailable
        return data.properties().filter { it.value.isValueNode }.associate { it.key to it.value.asText() }
    }

    private fun path(
        guest: Guest,
        node: String,
    ) = "nodes/$node/${guest.kind.path}/${guest.vmid}"

    private fun bootSlots(config: Map<String, String>): Set<String> {
        val order = config["boot"]?.split(',')?.find { it.startsWith("order=") }?.removePrefix("order=")
        return (order?.split(';').orEmpty() + listOfNotNull(config["bootdisk"])).toSet()
    }
}
