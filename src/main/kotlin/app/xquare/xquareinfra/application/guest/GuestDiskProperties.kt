package app.xquare.xquareinfra.application.guest

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "guest.disk")
data class GuestDiskProperties(
    val maxGib: Int = 100,
    /** 게스트 하나에 추가한 디스크 크기의 합. thin 스토리지의 여유는 실제로 쓴 만큼만 줄어서 따로 제한한다. */
    val maxTotalGib: Int = 200,
)
