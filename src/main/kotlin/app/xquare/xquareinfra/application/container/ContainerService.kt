package app.xquare.xquareinfra.application.container

import app.xquare.xquareinfra.adapters.outbound.proxmox.ProxmoxException
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerCommand
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerResult
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerUseCase
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerPersistenceForContainerPort
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerProvisionPort
import app.xquare.xquareinfra.application.container.ports.outbound.TeamPersistenceForContainerPort
import app.xquare.xquareinfra.application.global.exception.CommonException
import app.xquare.xquareinfra.domain.container.Container
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
@Transactional
class ContainerService(
    private val teamPersistencePort: TeamPersistenceForContainerPort,
    private val containerPersistencePort: ContainerPersistenceForContainerPort,
    private val containerProvisionPort: ContainerProvisionPort,
) : CreateContainerUseCase {
    override fun createContainer(command: CreateContainerCommand): CreateContainerResult {
        val team =
            teamPersistencePort.findById(command.teamId)
                ?: throw CommonException.TeamNotFound

        if (!team.isMember(command.user)) {
            throw CommonException.NotTeamMember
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

        return CreateContainerResult(containerId = savedContainer.id!!)
    }
}
