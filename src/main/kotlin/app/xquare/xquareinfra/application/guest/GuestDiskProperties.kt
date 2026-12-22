package app.xquare.xquareinfra.application.guest

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "guest.disk")
data class GuestDiskProperties(
    val maxGib: Int = 100,
)
