package app.xquare.xquareinfra.application.guest

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "guest")
data class GuestProperties(
    /** 팀 하나가 가질 수 있는 게스트 수. LXC와 QEMU, 복원 중인 게스트를 모두 센다. */
    val maxPerTeam: Int = 3,
) {
    /** 원본을 지우면 그 백업을 쓸 수 없다. 다 찬 팀도 망가진 게스트를 되살릴 수 있게 복원에만 하나를 더 허용한다. */
    val maxPerTeamWithRestore: Int get() = maxPerTeam + 1
}
