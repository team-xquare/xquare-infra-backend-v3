package app.xquare.xquareinfra.adapters.inbound.web.container

import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.toDomain
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.request.ConnectContainerDomainRequestDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.request.CreateContainerRequestDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.request.UpdateContainerSpecRequestDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.response.ConnectContainerDomainResponseDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.response.CreateContainerResponseDto
import app.xquare.xquareinfra.application.container.ports.inbound.AddContainerIpCommand
import app.xquare.xquareinfra.application.container.ports.inbound.AddContainerIpUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.ConnectContainerDomainCommand
import app.xquare.xquareinfra.application.container.ports.inbound.ConnectContainerDomainUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerCommand
import app.xquare.xquareinfra.application.container.ports.inbound.CreateContainerUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.DeleteContainerCommand
import app.xquare.xquareinfra.application.container.ports.inbound.DeleteContainerUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.DisconnectContainerDomainCommand
import app.xquare.xquareinfra.application.container.ports.inbound.DisconnectContainerDomainUseCase
import app.xquare.xquareinfra.application.container.ports.inbound.UpdateContainerSpecCommand
import app.xquare.xquareinfra.application.container.ports.inbound.UpdateContainerSpecUseCase
import app.xquare.xquareinfra.domain.container.ContainerSpec
import app.xquare.xquareinfra.domain.user.User
import app.xquare.xquareinfra.infrastructure.web.dto.APiWrappedResponseDto
import app.xquare.xquareinfra.infrastructure.web.dto.toWrappedDto
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@Tag(name = "Container")
@RestController
@RequestMapping("/api/v1/containers")
class ContainerController(
    private val createContainerUseCase: CreateContainerUseCase,
    private val updateContainerSpecUseCase: UpdateContainerSpecUseCase,
    private val addContainerIpUseCase: AddContainerIpUseCase,
    private val connectContainerDomainUseCase: ConnectContainerDomainUseCase,
    private val disconnectContainerDomainUseCase: DisconnectContainerDomainUseCase,
    private val deleteContainerUseCase: DeleteContainerUseCase,
) {
    @Operation(summary = "컨테이너 생성")
    @PostMapping
    fun createContainer(
        @RequestBody @Valid request: CreateContainerRequestDto,
        @AuthenticationPrincipal user: User,
    ): APiWrappedResponseDto<CreateContainerResponseDto> {
        val command =
            CreateContainerCommand(
                user = user,
                teamId = request.teamId,
                name = request.name,
                spec =
                    ContainerSpec(
                        os = request.os.toDomain(),
                        cpu = request.cpu.toDomain(),
                        memory = request.memory.toDomain(),
                        swap = request.swap.toDomain(),
                        storage = request.storage.toDomain(),
                    ),
                sshPublicKey = request.sshPublicKey,
            )

        val result = createContainerUseCase.createContainer(command)
        return CreateContainerResponseDto(result.containerId).toWrappedDto()
    }

    @Operation(summary = "컨테이너 사양 수정")
    @PatchMapping("/{containerId}")
    fun updateContainerSpec(
        @PathVariable containerId: Long,
        @RequestBody request: UpdateContainerSpecRequestDto,
        @AuthenticationPrincipal user: User,
    ): APiWrappedResponseDto<Unit> {
        val command =
            UpdateContainerSpecCommand(
                user = user,
                containerId = containerId,
                cpu = request.cpu?.toDomain(),
                memory = request.memory?.toDomain(),
                swap = request.swap?.toDomain(),
            )

        updateContainerSpecUseCase.updateContainerSpec(command)
        return APiWrappedResponseDto.success()
    }

    @Operation(summary = "컨테이너 IP 추가 할당")
    @PostMapping("/{containerId}/ips")
    fun addContainerIp(
        @PathVariable containerId: Long,
        @AuthenticationPrincipal user: User,
    ): APiWrappedResponseDto<Unit> {
        val command =
            AddContainerIpCommand(
                user = user,
                containerId = containerId,
            )

        addContainerIpUseCase.addContainerIp(command)
        return APiWrappedResponseDto.success()
    }

    @Operation(summary = "컨테이너 도메인 연결")
    @PostMapping("/{containerId}/domains")
    fun connectContainerDomain(
        @PathVariable containerId: Long,
        @RequestBody @Valid request: ConnectContainerDomainRequestDto,
        @AuthenticationPrincipal user: User,
    ): APiWrappedResponseDto<ConnectContainerDomainResponseDto> {
        val command =
            ConnectContainerDomainCommand(
                user = user,
                containerId = containerId,
                subdomain = request.subdomain,
                port = request.port,
            )

        val result = connectContainerDomainUseCase.connectContainerDomain(command)
        return ConnectContainerDomainResponseDto(result.containerDomainId).toWrappedDto()
    }

    @Operation(summary = "컨테이너 도메인 연결 해제")
    @DeleteMapping("/{containerId}/domains/{containerDomainId}")
    fun disconnectContainerDomain(
        @PathVariable containerId: Long,
        @PathVariable containerDomainId: Long,
        @AuthenticationPrincipal user: User,
    ): APiWrappedResponseDto<Unit> {
        val command =
            DisconnectContainerDomainCommand(
                user = user,
                containerId = containerId,
                containerDomainId = containerDomainId,
            )

        disconnectContainerDomainUseCase.disconnectContainerDomain(command)
        return APiWrappedResponseDto.success()
    }

    @Operation(summary = "컨테이너 삭제")
    @DeleteMapping("/{containerId}")
    fun deleteContainer(
        @PathVariable containerId: Long,
        @AuthenticationPrincipal user: User,
    ): APiWrappedResponseDto<Unit> {
        val command =
            DeleteContainerCommand(
                user = user,
                containerId = containerId,
            )

        deleteContainerUseCase.deleteContainer(command)
        return APiWrappedResponseDto.success()
    }
}
