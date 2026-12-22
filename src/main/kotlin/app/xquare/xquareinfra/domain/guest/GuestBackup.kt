package app.xquare.xquareinfra.domain.guest

import java.time.Instant

data class GuestBackup(
    /** Proxmox 볼륨 ID */
    val id: String,
    val createdAt: Instant,
    val sizeBytes: Long?,
)
