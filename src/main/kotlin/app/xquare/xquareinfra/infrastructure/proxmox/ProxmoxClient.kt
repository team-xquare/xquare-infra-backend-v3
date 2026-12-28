package app.xquare.xquareinfra.infrastructure.proxmox

import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxCreateContainerRequest
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxNode
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxResponse
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxTaskStatus
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxTemplate
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxUpdateContainerConfigRequest
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxVersion
import app.xquare.xquareinfra.infrastructure.proxmox.dtos.ProxmoxVm
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam

@FeignClient(
    name = "proxmoxClient",
    url = "\${proxmox.url}",
    configuration = [ProxmoxFeignConfig::class],
)
interface ProxmoxClient {
    @GetMapping("/api2/json/version")
    fun getVersion(
        @RequestHeader("Authorization") authorization: String,
    ): ProxmoxResponse<ProxmoxVersion>

    @GetMapping("/api2/json/cluster/resources?type=node")
    fun getNodes(
        @RequestHeader("Authorization") authorization: String,
    ): ProxmoxResponse<List<ProxmoxNode>>

    @GetMapping("/api2/json/cluster/resources?type=vm")
    fun getVms(
        @RequestHeader("Authorization") authorization: String,
    ): ProxmoxResponse<List<ProxmoxVm>>

    @GetMapping("/api2/json/cluster/nextid")
    fun getNextVmid(
        @RequestHeader("Authorization") authorization: String,
    ): ProxmoxResponse<Int>

    @GetMapping("/api2/json/cluster/nextid")
    fun checkVmid(
        @RequestHeader("Authorization") authorization: String,
        @RequestParam("vmid") vmid: Int,
    ): ProxmoxResponse<String>

    @GetMapping("/api2/json/nodes/{node}/storage/{storage}/content?content=vztmpl")
    fun getTemplates(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable node: String,
        @PathVariable storage: String,
    ): ProxmoxResponse<List<ProxmoxTemplate>>

    @PostMapping("/api2/json/nodes/{node}/lxc")
    fun createContainer(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable node: String,
        @RequestBody request: ProxmoxCreateContainerRequest,
    ): ProxmoxResponse<String>

    @GetMapping("/api2/json/nodes/{node}/lxc/{vmid}/config")
    fun getContainerConfig(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable node: String,
        @PathVariable vmid: Int,
    ): ProxmoxResponse<Map<String, Any>>

    @GetMapping("/api2/json/nodes/{node}/tasks/{upid}/status")
    fun getTaskStatus(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable node: String,
        @PathVariable upid: String,
    ): ProxmoxResponse<ProxmoxTaskStatus>

    @DeleteMapping("/api2/json/nodes/{node}/lxc/{vmid}?purge=1&force=1")
    fun deleteContainer(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable node: String,
        @PathVariable vmid: Int,
    ): ProxmoxResponse<String>

    @PutMapping("/api2/json/nodes/{node}/lxc/{vmid}/config")
    fun updateContainerConfig(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable node: String,
        @PathVariable vmid: Int,
        @RequestBody request: ProxmoxUpdateContainerConfigRequest,
    )

    @PutMapping("/api2/json/nodes/{node}/lxc/{vmid}/config")
    fun addContainerNetwork(
        @RequestHeader("Authorization") authorization: String,
        @PathVariable node: String,
        @PathVariable vmid: Int,
        @RequestBody network: Map<String, String>,
    )
}
