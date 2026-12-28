package app.xquare.xquareinfra.testFixtures

import app.xquare.xquareinfra.application.container.ports.outbound.TeamPersistenceForContainerPort
import app.xquare.xquareinfra.domain.team.Team
import app.xquare.xquareinfra.domain.team.TeamType

class FakeTeamPersistencePort : TeamPersistenceForContainerPort {
    override fun findById(teamId: Long): Team = Team(id = teamId, name = "team", type = TeamType.entries.first(), members = emptyList())
}
