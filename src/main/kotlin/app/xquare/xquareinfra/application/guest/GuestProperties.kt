package app.xquare.xquareinfra.application.guest

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "guest")
data class GuestProperties(
    /** 팀 하나가 가질 수 있는 게스트 수. LXC와 QEMU, 복원 중인 게스트를 모두 센다. */
    val maxPerTeam: Int = 3,
)
