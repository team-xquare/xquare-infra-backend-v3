package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.domain.guest.GuestDisk
import app.xquare.xquareinfra.domain.guest.GuestKind

/** 스토리지 목록에서 읽은 볼륨 정보 */
internal data class StoredVolume(
    val createdAt: Long?,
    val sizeBytes: Long?,
)

/** 게스트 설정의 `슬롯: 볼륨,옵션=값,...` 한 줄 */
internal data class ConfigDisk(
    val slot: String,
    val volume: String,
    val options: Map<String, String>,
) {
    val storage: String get() = volume.substringBefore(':')
    val sizeBytes: Long? get() = options["size"]?.let(::parseSize)

    fun isOwnedBy(vmid: Int): Boolean =
        !volume.startsWith("/") &&
            ':' in volume &&
            Regex("(?:vm|subvol|base)-$vmid-disk-[0-9]+(?:\\.[a-z0-9]+)?").matches(volume.substringAfter(':').substringAfterLast('/'))

    fun toGuestDisk(
        kind: GuestKind,
        stored: StoredVolume?,
        pending: Boolean,
    ): GuestDisk {
        val detached = slot.startsWith(GuestDisk.DETACHED_PREFIX)
        // LXC는 루트가 아닌 볼륨을 backup=1일 때만, QEMU는 backup=0이 아니면 백업한다.
        val backup =
            when (kind) {
                GuestKind.LXC -> slot == kind.rootSlot || options["backup"] == "1"
                GuestKind.QEMU -> options["backup"] != "0"
            }
        return GuestDisk(
            // ZFS와 RBD는 생성 시각을 주지 않는다. 그때는 볼륨 이름만으로 구분한다.
            id = listOfNotNull(volume, stored?.createdAt).joinToString("@"),
            slot = slot,
            sizeBytes = sizeBytes ?: stored?.sizeBytes,
            mountPath = options["mp"],
            includedInBackup = backup && !detached,
            pending = pending,
        )
    }

    companion object {
        private val slotPattern = Regex("(?:rootfs|(?:mp|scsi|virtio|sata|ide|unused)[0-9]+)")
        private val sizePattern = Regex("([0-9]+)([KMGT]?)")

        fun parseAll(config: Map<String, String>): List<ConfigDisk> =
            config.filterKeys(slotPattern::matches).map { (slot, value) ->
                val parts = value.split(',')
                // 첫 값은 기본 키(volume 또는 file)라서 이름이 생략될 수 있다.
                val volume = parts.first().removePrefix("volume=").removePrefix("file=")
                val options = parts.drop(1).filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
                ConfigDisk(slot, volume, options)
            }

        fun parseSize(text: String): Long? {
            val (amount, unit) = sizePattern.matchEntire(text)?.destructured ?: return null
            val count = amount.toLongOrNull() ?: return null
            val multiplier = if (unit.isEmpty()) 1L else 1L shl (10 * ("KMGT".indexOf(unit) + 1))
            return count.takeIf { it <= Long.MAX_VALUE / multiplier }?.times(multiplier)
        }
    }
}
