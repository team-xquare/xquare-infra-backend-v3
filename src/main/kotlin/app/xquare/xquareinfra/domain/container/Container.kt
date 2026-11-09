package app.xquare.xquareinfra.domain.container

import app.xquare.xquareinfra.domain.team.Team

data class Container(
    val id: Long? = null,
    val team: Team,
    val vmid: Int,
)
