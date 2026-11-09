package app.xquare.xquareinfra.application.container.ports.outbound

import app.xquare.xquareinfra.domain.team.Team

interface TeamPersistenceForContainerPort {
    fun findById(teamId: Long): Team?
}
