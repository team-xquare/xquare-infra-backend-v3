package app.xquare.xquareinfra.domain.container

import app.xquare.xquareinfra.domain.team.Team
import java.time.Instant

data class Container(
    val id: Long? = null,
    val team: Team,
    val vmid: Int,
    val ipAddress: String,
    val tag: String,
    val status: ContainerStatus,
    val createdAt: Instant,
)
