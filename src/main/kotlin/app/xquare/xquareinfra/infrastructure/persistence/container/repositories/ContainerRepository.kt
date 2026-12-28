package app.xquare.xquareinfra.infrastructure.persistence.container.repositories

import app.xquare.xquareinfra.infrastructure.persistence.container.schema.ContainerPersistenceEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface ContainerRepository : JpaRepository<ContainerPersistenceEntity, Long> {
    fun countByTeamId(teamId: Long): Int

    fun findByTeamId(teamId: Long): List<ContainerPersistenceEntity>
}
