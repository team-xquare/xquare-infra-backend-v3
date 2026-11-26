package app.xquare.xquareinfra.infrastructure.persistence.containerDomain.schema

import app.xquare.xquareinfra.infrastructure.persistence.container.schema.ContainerPersistenceEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table

@Entity
@Table(name = "container_domains")
data class ContainerDomainPersistenceEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "container_id", nullable = false)
    val container: ContainerPersistenceEntity,
    @Column(nullable = false, unique = true)
    val subdomain: String,
    @Column(nullable = false)
    val port: Int,
    @Column(nullable = false)
    val proxyHostId: Long,
)
