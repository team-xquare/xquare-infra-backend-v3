package app.xquare.xquareinfra.application.team.ports.outbound

interface ContainerPersistenceForTeamPort {
    fun countByTeamId(teamId: Long): Int
}
