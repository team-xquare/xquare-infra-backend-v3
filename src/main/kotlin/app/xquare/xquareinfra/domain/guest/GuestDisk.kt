package app.xquare.xquareinfra.domain.guest

data class GuestDisk(
    /** 볼륨과 그 생성 시각. 슬롯과 볼륨 이름은 지운 뒤 다시 쓰이므로 삭제할 디스크는 이 값으로 가리킨다. */
    val id: String,
    val slot: String,
    val sizeBytes: Long?,
    /** LXC 마운트 지점. QEMU 디스크와 분리된 디스크는 null이다. */
    val mountPath: String?,
    val includedInBackup: Boolean,
    /** 게스트를 재시작해야 반영되는 추가 또는 삭제가 남아 있다. */
    val pending: Boolean = false,
) {
    /** 게스트에서는 떼어졌지만 볼륨이 남아 있는 디스크. 삭제가 중간에 끊기면 이 상태로 남는다. */
    val detached: Boolean get() = slot.startsWith(DETACHED_PREFIX)

    companion object {
        const val DETACHED_PREFIX = "unused"
    }
}
