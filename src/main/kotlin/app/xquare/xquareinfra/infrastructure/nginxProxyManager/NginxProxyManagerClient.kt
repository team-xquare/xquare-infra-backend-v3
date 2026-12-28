package app.xquare.xquareinfra.infrastructure.nginxProxyManager

import app.xquare.xquareinfra.infrastructure.nginxProxyManager.dtos.NginxProxyManagerCreateProxyHostRequest
import app.xquare.xquareinfra.infrastructure.nginxProxyManager.dtos.NginxProxyManagerProxyHost
import app.xquare.xquareinfra.infrastructure.nginxProxyManager.dtos.NginxProxyManagerTokenRequest
import app.xquare.xquareinfra.infrastructure.nginxProxyManager.dtos.NginxProxyManagerTokenResponse
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader

@FeignClient(
    name = "nginxProxyManagerClient",
    url = "\${nginx-proxy-manager.url}",
)
interface NginxProxyManagerClient {
    @PostMapping("/api/tokens")
    fun createToken(
        @RequestBody request: NginxProxyManagerTokenRequest,
    ): NginxProxyManagerTokenResponse

    @GetMapping("/api/nginx/proxy-hosts")
    fun getProxyHosts(
        @RequestHeader("Authorization") authorization: String,
    ): List<NginxProxyManagerProxyHost>

    @PostMapping("/api/nginx/proxy-hosts")
    fun createProxyHost(
        @RequestHeader("Authorization") authorization: String,
        @RequestBody request: NginxProxyManagerCreateProxyHostRequest,
    ): NginxProxyManagerProxyHost

    @DeleteMapping("/api/nginx/proxy-hosts/{proxyHostId}")
    fun deleteProxyHost(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable proxyHostId: Long,
    )
}
