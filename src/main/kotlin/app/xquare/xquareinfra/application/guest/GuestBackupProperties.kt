package app.xquare.xquareinfra.application.guest

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "guest.backup")
data class GuestBackupProperties(
    /** 백업을 저장할 Proxmox 스토리지. 비어 있으면 백업과 복원을 쓸 수 없다. */
    val storage: String = "",
)
