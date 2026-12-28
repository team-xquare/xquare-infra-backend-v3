package app.xquare.xquareinfra.adapters.outbound.nginxProxyManager

import app.xquare.xquareinfra.application.container.ContainerException
import app.xquare.xquareinfra.application.container.ports.outbound.ContainerDomainPort
import app.xquare.xquareinfra.infrastructure.nginxProxyManager.NginxProxyManagerClient
import app.xquare.xquareinfra.infrastructure.nginxProxyManager.NginxProxyManagerProperties
import app.xquare.xquareinfra.infrastructure.nginxProxyManager.dtos.NginxProxyManagerCreateProxyHostRequest
import app.xquare.xquareinfra.infrastructure.nginxProxyManager.dtos.NginxProxyManagerTokenRequest
import feign.FeignException
import org.springframework.stereotype.Component

@Component
class NginxProxyManagerDomainAdapter(
    private val nginxProxyManagerClient: NginxProxyManagerClient,
    private val nginxProxyManagerProperties: NginxProxyManagerProperties,
) : ContainerDomainPort {
    override fun connectDomain(
        subdomain: String,
        ip: String,
        port: Int,
    ): Long {
        requireConfigured(nginxProxyManagerProperties.baseDomain.isNotBlank() && nginxProxyManagerProperties.certificateId > 0)

        return translatingErrors {
            nginxProxyManagerClient
                .createProxyHost(
                    authorization = createAuthorization(),
                    request =
                        NginxProxyManagerCreateProxyHostRequest(
                            domainNames = listOf(domainName(subdomain)),
                            forwardHost = ip,
                            forwardPort = port,
                            certificateId = nginxProxyManagerProperties.certificateId,
                            sslForced = true,
                        ),
                ).id
        }
    }

    override fun findProxyHostId(subdomain: String): Long? {
        requireConfigured(nginxProxyManagerProperties.baseDomain.isNotBlank())

        return translatingErrors {
            nginxProxyManagerClient
                .getProxyHosts(createAuthorization())
                .find { domainName(subdomain) in it.domainNames }
                ?.id
        }
    }

    override fun disconnectDomain(proxyHostId: Long) {
        requireConfigured()

        translatingErrors {
            val authorization = createAuthorization()
            try {
                nginxProxyManagerClient.deleteProxyHost(authorization = authorization, proxyHostId = proxyHostId)
            } catch (e: FeignException.NotFound) {
                Unit
            }
        }
    }

    private fun domainName(subdomain: String): String = "$subdomain.${nginxProxyManagerProperties.baseDomain}"

    private fun requireConfigured(extra: Boolean = true) {
        val configured =
            nginxProxyManagerProperties.identity.isNotBlank() && nginxProxyManagerProperties.secret.isNotBlank()

        if (!configured || !extra) throw ContainerException.DomainUnavailable
    }

    private fun <T> translatingErrors(block: () -> T): T =
        try {
            block()
        } catch (e: FeignException) {
            throw when {
                e.status() == 400 && "in use" in e.contentUTF8() -> ContainerException.DomainAlreadyExists
                e.status() > 0 -> ContainerException.DomainError
                else -> ContainerException.DomainUnavailable
            }
        }

    private fun createAuthorization(): String {
        val token =
            nginxProxyManagerClient
                .createToken(
                    NginxProxyManagerTokenRequest(
                        identity = nginxProxyManagerProperties.identity,
                        secret = nginxProxyManagerProperties.secret,
                    ),
                ).token
        return "Bearer $token"
    }
}
