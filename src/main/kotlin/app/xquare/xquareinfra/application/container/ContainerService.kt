package app.xquare.xquareinfra.application.container

import app.xquare.xquareinfra.application.container.ports.inbound.AddContainerIpCommand
import app.xquare.xquareinfra.application.container.ports.inbound.AddContainerIpResult
import app.xquare.xquareinfra.application.container.ports.inbound.AddContainerIpUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.ConnectContainerDomainCommand
import app.xquare.xquareinfra.application.container.ports.inbound.ConnectContainerDomainResult
import app.xquare.xquareinfra.application.container.ports.inbound.ConnectContainerDomainUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerCommand
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerResult
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.DeleteContainerCommand
import app.xquare.xquareinfra.application.container.ports.inbound.DeleteContainerResult
import app.xquare.xquareinfra.application.container.ports.inbound.DeleteContainerUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.DisconnectContainerDomainCommand
import app.xquare.xquareinfra.application.container.ports.inbound.DisconnectContainerDomainResult
import app.xquare.xquareinfra.application.container.ports.inbound.DisconnectContainerDomainUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.UpdateContainerSpecCommand
import app.xquare.xquareinfra.application.container.ports.inbound.UpdateContainerSpecResult
import app.xquare.xquareinfra.application.container.ports.inbound.UpdateContainerSpecUseCase
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerDomainPersistenceForContainerPort
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerDomainPort
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerPersistenceForContainerPort
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerProvisionPort
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerTask
import app.xquare.xquareinfra.application.container.ports.outbound.RemoteContainerState
import app.xquare.xquareinfra.application.container.ports.outbound.TeamPersistenceForContainerPort
import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.domain.container.Container
import app.xquare.xquareinfra.domain.container.ContainerDomain
import app.xquare.xquareinfra.domain.container.ContainerStatus
import app.xquare.xquareinfra.domain.team.Team
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Service
class ContainerService(
    private val teamPersistencePort: TeamPersistenceForContainerPort,
    private val containerPersistencePort: ContainerPersistenceForContainerPort,
    private val containerProvisionPort: ContainerProvisionPort,
    private val containerDomainPersistencePort: ContainerDomainPersistenceForContainerPort,
    private val containerDomainPort: ContainerDomainPort,
    @Value("\${guest.max-per-team:3}")
    private val maxContainersPerTeam: Int = 3,
) : CreateContainerUseCase,
    UpdateContainerSpecUseCase,
    AddContainerIpUseCase,
    ConnectContainerDomainUseCase,
    DisconnectContainerDomainUseCase,
    DeleteContainerUseCase {
    companion object {
        private const val MAX_DOMAINS_PER_CONTAINER = 3
    }

    private val creatingTeams = ConcurrentHashMap.newKeySet<Long>()
    private val deletingContainers = ConcurrentHashMap.newKeySet<Long>()
    private val connectingSubdomains = ConcurrentHashMap.newKeySet<String>()
    private val allocationLock = Any()

    override fun createContainer(command: CreateContainerCommand): CreateContainerResult {
        val team =
            teamPersistencePort.findById(command.teamId)
                ?: throw CommonException.TeamNotFound

        if (!team.isMember(command.user)) {
            throw CommonException.NotTeamMember
        }

        return oneAtATime(team.id!!) {
            reconcileUnfinished(team.id)

            if (containerPersistencePort.countByTeamId(team.id) >= maxContainersPerTeam) {
                throw ContainerException.QuotaExceeded
            }

            val (container, task) = requestCreation(team, command)

            try {
                containerProvisionPort.awaitCreation(task)
            } catch (e: ContainerException.TaskFailed) {
                containerPersistencePort.delete(container.id!!)
                throw e
            }
            containerPersistencePort.markRunning(container.id!!)

            CreateContainerResult(containerId = container.id)
        }
    }

    override fun updateContainerSpec(command: UpdateContainerSpecCommand): UpdateContainerSpecResult {
        val container =
            containerPersistencePort.findById(command.containerId)
                ?: throw CommonException.ContainerNotFound

        if (!container.team.isMember(command.user)) {
            throw CommonException.NotTeamMember
        }

        if (command.cpu == null && command.memory == null && command.swap == null) {
            return UpdateContainerSpecResult
        }

        containerProvisionPort.updateContainerSpec(container.vmid, container.tag, command.cpu, command.memory, command.swap)

        return UpdateContainerSpecResult
    }

    override fun addContainerIp(command: AddContainerIpCommand): AddContainerIpResult {
        val container =
            containerPersistencePort.findById(command.containerId)
                ?: throw CommonException.ContainerNotFound

        if (!container.team.isMember(command.user)) {
            throw CommonException.NotTeamMember
        }

        synchronized(allocationLock) {
            val reservedIps = containerPersistencePort.findAllocations().map { it.ipAddress }.toSet()
            containerProvisionPort.addContainerIp(container.vmid, container.tag, reservedIps)
        }

        return AddContainerIpResult
    }

    override fun connectContainerDomain(command: ConnectContainerDomainCommand): ConnectContainerDomainResult {
        val container =
            containerPersistencePort.findById(command.containerId)
                ?: throw CommonException.ContainerNotFound

        if (!container.team.isMember(command.user)) {
            throw CommonException.NotTeamMember
        }

        if (container.status == ContainerStatus.CREATING || command.containerId in deletingContainers) {
            throw ContainerException.ContainerBusy
        }

        if (!connectingSubdomains.add(command.subdomain)) throw ContainerException.ContainerBusy

        try {
            removeUnfinishedDomain(container, command.subdomain)

            if (containerDomainPersistencePort.findAllByContainerId(command.containerId).size >= MAX_DOMAINS_PER_CONTAINER) {
                throw ContainerException.DomainLimitExceeded
            }

            return ConnectContainerDomainResult(containerDomainId = registerDomain(container, command))
        } finally {
            connectingSubdomains.remove(command.subdomain)
        }
    }

    private fun registerDomain(
        container: Container,
        command: ConnectContainerDomainCommand,
    ): Long {
        val containerDomain =
            containerDomainPersistencePort.save(
                ContainerDomain(container = container, subdomain = command.subdomain, port = command.port),
            )

        val proxyHostId =
            try {
                containerDomainPort.connectDomain(command.subdomain, container.ipAddress, command.port)
            } catch (e: ContainerException) {
                if (e != ContainerException.DomainUnavailable) containerDomainPersistencePort.delete(containerDomain.id!!)
                throw e
            }
        containerDomainPersistencePort.save(containerDomain.copy(proxyHostId = proxyHostId))

        return containerDomain.id!!
    }

    private fun removeUnfinishedDomain(
        container: Container,
        subdomain: String,
    ) {
        val existing = containerDomainPersistencePort.findBySubdomain(subdomain) ?: return

        if (existing.proxyHostId != null || existing.container.id != container.id) {
            throw ContainerException.DomainAlreadyExists
        }

        removeDomain(existing)
    }

    private fun removeDomain(containerDomain: ContainerDomain) {
        val proxyHostId = containerDomain.proxyHostId ?: containerDomainPort.findProxyHostId(containerDomain.subdomain)

        if (proxyHostId != null) containerDomainPort.disconnectDomain(proxyHostId)
        containerDomainPersistencePort.delete(containerDomain.id!!)
    }

    override fun disconnectContainerDomain(command: DisconnectContainerDomainCommand): DisconnectContainerDomainResult {
        val containerDomain =
            containerDomainPersistencePort
                .findById(command.containerDomainId)
                ?.takeIf { it.container.id == command.containerId }
                ?: throw ContainerException.DomainNotFound

        if (!containerDomain.container.team.isMember(command.user)) {
            throw CommonException.NotTeamMember
        }

        if (containerDomain.subdomain in connectingSubdomains) throw ContainerException.ContainerBusy

        removeDomain(containerDomain)

        return DisconnectContainerDomainResult
    }

    override fun deleteContainer(command: DeleteContainerCommand): DeleteContainerResult {
        val container =
            containerPersistencePort.findById(command.containerId)
                ?: throw CommonException.ContainerNotFound

        if (!container.team.isMember(command.user)) {
            throw CommonException.NotTeamMember
        }

        val creationInFlight = container.status == ContainerStatus.CREATING && container.team.id in creatingTeams
        if (creationInFlight || !deletingContainers.add(command.containerId)) {
            throw ContainerException.ContainerBusy
        }

        try {
            containerProvisionPort.deleteContainer(container.vmid, container.tag)
            containerDomainPersistencePort.findAllByContainerId(command.containerId).forEach { removeDomain(it) }
            containerPersistencePort.delete(command.containerId)
        } finally {
            deletingContainers.remove(command.containerId)
        }

        return DeleteContainerResult
    }

    private fun requestCreation(
        team: Team,
        command: CreateContainerCommand,
    ): Pair<Container, ContainerTask> =
        synchronized(allocationLock) {
            val allocation = containerProvisionPort.allocate(containerPersistencePort.findAllocations())
            val container =
                containerPersistencePort.save(
                    Container(
                        team = team,
                        vmid = allocation.vmid,
                        ipAddress = allocation.ipAddress,
                        tag = "cid-${UUID.randomUUID()}",
                        status = ContainerStatus.CREATING,
                        createdAt = Instant.now(),
                    ),
                )

            try {
                container to
                    containerProvisionPort.createContainer(
                        allocation,
                        container.tag,
                        team.id!!,
                        command.name,
                        command.spec,
                        command.sshPublicKey,
                    )
            } catch (e: ContainerException) {
                if (e != ContainerException.ProxmoxUnavailable) containerPersistencePort.delete(container.id!!)
                throw e
            }
        }

    private fun reconcileUnfinished(teamId: Long) {
        containerPersistencePort
            .findByTeamId(teamId)
            .filter { it.status == ContainerStatus.CREATING }
            .forEach {
                when (containerProvisionPort.inspect(it.vmid, it.tag)) {
                    RemoteContainerState.PRESENT -> containerPersistencePort.markRunning(it.id!!)
                    RemoteContainerState.ABSENT -> containerPersistencePort.delete(it.id!!)
                    RemoteContainerState.BUSY -> Unit
                }
            }
    }

    private fun <T> oneAtATime(
        teamId: Long,
        block: () -> T,
    ): T {
        if (!creatingTeams.add(teamId)) throw ContainerException.CreationInProgress
        try {
            return block()
        } finally {
            creatingTeams.remove(teamId)
        }
    }
}
