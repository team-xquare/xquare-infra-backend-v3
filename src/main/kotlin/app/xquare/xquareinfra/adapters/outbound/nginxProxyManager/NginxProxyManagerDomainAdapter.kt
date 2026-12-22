package app.xquare.xquareinfra.adapters.outbound.nginxProxyManager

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
    ): Long =
        nginxProxyManagerClient
            .createProxyHost(
                authorization = createAuthorization(),
                request =
                    NginxProxyManagerCreateProxyHostRequest(
                        domainNames = listOf("$subdomain.${nginxProxyManagerProperties.baseDomain}"),
                        forwardHost = ip,
                        forwardPort = port,
                        certificateId = nginxProxyManagerProperties.certificateId,
                        sslForced = nginxProxyManagerProperties.certificateId > 0,
                    ),
            ).id

    override fun disconnectDomain(proxyHostId: Long) {
        try {
            nginxProxyManagerClient.deleteProxyHost(
                authorization = createAuthorization(),
                proxyHostId = proxyHostId,
            )
        } catch (e: FeignException.NotFound) {
            return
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
