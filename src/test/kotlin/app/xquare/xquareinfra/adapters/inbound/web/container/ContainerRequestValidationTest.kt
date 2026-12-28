package app.xquare.xquareinfra.adapters.inbound.web.container

import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerCpuDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerMemoryDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerOsDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerStorageDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.common.ContainerSwapDto
import app.xquare.xquareinfra.adapters.inbound.web.container.dtos.request.CreateContainerRequestDto
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.validation.Validator
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

@SpringBootTest
@ActiveProfiles("test")
class ContainerRequestValidationTest {
    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var validator: Validator

    private fun violations(sshPublicKey: String) =
        validator
            .validate(
                CreateContainerRequestDto(
                    teamId = 1,
                    name = "app",
                    os = ContainerOsDto.entries.first(),
                    cpu = ContainerCpuDto.CORE_1,
                    memory = ContainerMemoryDto.entries.first(),
                    swap = ContainerSwapDto.entries.first(),
                    storage = ContainerStorageDto.entries.first(),
                    sshPublicKey = sshPublicKey,
                ),
            ).size

    @Test
    fun `숫자로 보낸 사양은 받지 않는다`() {
        assertFails { objectMapper.readValue("2", ContainerCpuDto::class.java) }
    }

    @Test
    fun `SSH 공개키 형식만 받는다`() {
        assertEquals(0, violations("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIabc+/def= user@host"))
        assertEquals(0, violations("ssh-rsa AAAAB3NzaC1yc2E\n"))
        assertEquals(1, violations("not-a-key"))
        assertEquals(1, violations("ssh-ed25519"))
    }
}
