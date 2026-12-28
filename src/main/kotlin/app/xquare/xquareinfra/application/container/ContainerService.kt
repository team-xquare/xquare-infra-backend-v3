package app.xquare.xquareinfra.application.container

import app.xquare.xquareinfra.adapters.outbound.proxmox.ProxmoxException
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
import app.xquare.xquareinfra.application.container.ports.outbound.TeamPersistenceForContainerPort
import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.domain.container.Container
import app.xquare.xquareinfra.domain.container.ContainerDomain
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

@Service
@Transactional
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
    private val creatingTeams = ConcurrentHashMap.newKeySet<Long>()

    override fun createContainer(command: CreateContainerCommand): CreateContainerResult {
        val team =
            teamPersistencePort.findById(command.teamId)
                ?: throw CommonException.TeamNotFound

        if (!team.isMember(command.user)) {
            throw CommonException.NotTeamMember
        }

        return oneAtATime(team.id!!) {
            if (containerPersistencePort.countByTeamId(team.id) >= maxContainersPerTeam) {
                throw ContainerException.QuotaExceeded
            }

            val createdAt = Instant.now()
            val vmid =
                try {
                    containerProvisionPort.createContainer(team.id!!, command.name, command.spec, command.sshPublicKey)
                } catch (e: ProxmoxException.NoAvailableNode) {
                    throw ContainerException.NoAvailableNode
                } catch (e: ProxmoxException.TaskFailed) {
                    throw ContainerException.TaskFailed
                } catch (e: ProxmoxException.TaskTimedOut) {
                    throw ContainerException.TaskTimedOut
                }
            val savedContainer = containerPersistencePort.save(Container(team = team, vmid = vmid, createdAt = createdAt))

            CreateContainerResult(containerId = savedContainer.id!!)
        }
    }

    private fun <T> oneAtATime(
        teamId: Long,
        block: () -> T,
    ): T {
        if (!creatingTeams.add(teamId)) throw ContainerException.CreationInProgress
        var releasedAfterCommit = false
        try {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(
                    object : TransactionSynchronization {
                        override fun afterCompletion(status: Int) {
                            creatingTeams.remove(teamId)
                        }
                    },
                )
                releasedAfterCommit = true
            }
            return block()
        } finally {
            if (!releasedAfterCommit) creatingTeams.remove(teamId)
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

        try {
            containerProvisionPort.updateContainerSpec(container.vmid, command.cpu, command.memory, command.swap)
        } catch (e: ProxmoxException.ContainerNotFound) {
            throw ContainerException.NotFoundInProxmox
        }

        return UpdateContainerSpecResult
    }

    override fun addContainerIp(command: AddContainerIpCommand): AddContainerIpResult {
        val container =
            containerPersistencePort.findById(command.containerId)
                ?: throw CommonException.ContainerNotFound

        if (!container.team.isMember(command.user)) {
            throw CommonException.NotTeamMember
        }

        try {
            containerProvisionPort.addContainerIp(container.vmid)
        } catch (e: ProxmoxException.ContainerNotFound) {
            throw ContainerException.NotFoundInProxmox
        } catch (e: ProxmoxException.NetworkLimitExceeded) {
            throw ContainerException.IpLimitExceeded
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

        if (containerDomainPersistencePort.existsBySubdomain(command.subdomain)) {
            throw ContainerException.DomainAlreadyExists
        }

        val ip =
            try {
                containerProvisionPort.getContainerIp(container.vmid)
            } catch (e: ProxmoxException.ContainerNotFound) {
                throw ContainerException.NotFoundInProxmox
            } ?: throw ContainerException.IpNotAssigned

        val proxyHostId = containerDomainPort.connectDomain(command.subdomain, ip, command.port)
        val savedContainerDomain =
            try {
                containerDomainPersistencePort.save(
                    ContainerDomain(
                        container = container,
                        subdomain = command.subdomain,
                        port = command.port,
                        proxyHostId = proxyHostId,
                    ),
                )
            } catch (e: Exception) {
                containerDomainPort.disconnectDomain(proxyHostId)
                throw e
            }

        return ConnectContainerDomainResult(containerDomainId = savedContainerDomain.id!!)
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

        containerDomainPort.disconnectDomain(containerDomain.proxyHostId)
        containerDomainPersistencePort.delete(containerDomain.id!!)

        return DisconnectContainerDomainResult
    }

    override fun deleteContainer(command: DeleteContainerCommand): DeleteContainerResult {
        val container =
            containerPersistencePort.findById(command.containerId)
                ?: throw CommonException.ContainerNotFound

        if (!container.team.isMember(command.user)) {
            throw CommonException.NotTeamMember
        }

        try {
            containerProvisionPort.deleteContainer(container.vmid)
        } catch (e: ProxmoxException.TaskFailed) {
            throw ContainerException.TaskFailed
        } catch (e: ProxmoxException.TaskTimedOut) {
            throw ContainerException.TaskTimedOut
        }
        containerDomainPersistencePort.findAllByContainerId(container.id!!).forEach {
            containerDomainPort.disconnectDomain(it.proxyHostId)
            containerDomainPersistencePort.delete(it.id!!)
        }
        containerPersistencePort.delete(container.id)

        return DeleteContainerResult
    }
}
