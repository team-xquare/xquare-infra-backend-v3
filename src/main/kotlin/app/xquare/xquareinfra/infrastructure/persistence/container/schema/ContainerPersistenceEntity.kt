package app.xquare.xquareinfra.infrastructure.persistence.container.schema

import app.xquare.xquareinfra.infrastructure.persistence.team.schema.TeamPersistenceEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "containers")
data class ContainerPersistenceEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id", nullable = false)
    val team: TeamPersistenceEntity,
    @Column(nullable = false, unique = true)
    val vmid: Int,
    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,
)
