package app.xquare.xquareinfra.adapters.outbound.proxmox

import app.xquare.xquareinfra.application.guest.GuestException
import app.xquare.xquareinfra.domain.guest.Guest
import app.xquare.xquareinfra.domain.guest.GuestKind
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxHttp
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxProperties
import app.xquare.xquareinfra.infrastructure.proxmox.ProxmoxStatusException
import app.xquare.xquareinfra.infrastructure.proxmox.number
import app.xquare.xquareinfra.infrastructure.proxmox.text
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.io.IOException
import java.security.GeneralSecurityException
import java.time.Duration

/** 게스트 하나를 다루는 어댑터들이 함께 쓰는 조회와 오류 변환. */
@Component
class ProxmoxGuestApi(
    client: OkHttpClient,
    config: ProxmoxProperties,
    mapper: ObjectMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 볼륨 할당과 포맷이 요청 안에서 끝나므로 배치 조회보다 길게 기다린다.
    private val http = ProxmoxHttp(client, config, mapper, Duration.ofSeconds(60))

    /** 게스트가 지금 있는 노드. 없거나 종류가 다르면 null이다. */
    fun locate(guest: Guest): String? =
        rows("cluster/resources", "type" to "vm")
            .singleOrNull { it.number("vmid") == guest.vmid.toLong() && it.text("type") == guest.kind.path }
            ?.text("node")
            ?.also { if (!nodePattern.matches(it)) throw GuestException.ProxmoxUnavailable }

    fun rows(
        path: String,
        vararg query: Pair<String, String>,
    ): List<JsonNode> = get(path, *query).also { if (!it.isArray) throw GuestException.ProxmoxUnavailable }.toList()

    fun get(
        path: String,
        vararg query: Pair<String, String>,
    ): JsonNode = getUnlessInvalid(path, *query) ?: throw GuestException.ProxmoxUnavailable

    /** Proxmox가 매개변수 오류(400)로 답하면 null이다. 없는 작업이나 사용 중인 VMID를 이렇게 알린다. */
    fun getUnlessInvalid(
        path: String,
        vararg query: Pair<String, String>,
    ): JsonNode? =
        try {
            http.get(path, *query)
        } catch (e: ProxmoxStatusException) {
            if (e.code != 400) throw unavailable(path, e)
            null
        } catch (e: IOException) {
            throw unavailable(path, e)
        } catch (e: GeneralSecurityException) {
            throw unavailable(path, e)
        } catch (e: IllegalArgumentException) {
            throw unavailable(path, e)
        }

    /**
     * 변경 요청을 한 번만 보낸다. 서버가 오류로 답했고 [unchanged]가 참일 때만 거절로 본다.
     * 응답을 못 받았거나 중간 프록시가 끊은 경우에는 이미 접수됐을 수 있다.
     */
    fun change(
        method: String,
        path: String,
        vararg form: Pair<String, String>,
        unchanged: () -> Boolean,
    ): JsonNode =
        try {
            http.send(method, path, *form)
        } catch (e: ProxmoxStatusException) {
            log.warn("Proxmox {} {} 실패: HTTP {}", method, path, e.code)
            throw if (e.code in answeredByApi && isUnchanged(unchanged)) {
                GuestException.ProxmoxRejected
            } else {
                GuestException.OutcomeUnknown
            }
        } catch (e: IOException) {
            log.warn("Proxmox {} {} 결과 불명: {}", method, path, e.javaClass.simpleName)
            throw GuestException.OutcomeUnknown
        } catch (e: IllegalArgumentException) {
            log.warn("Proxmox {} {} 결과 불명: {}", method, path, e.javaClass.simpleName)
            throw GuestException.OutcomeUnknown
        }

    private fun isUnchanged(check: () -> Boolean): Boolean =
        try {
            check()
        } catch (_: GuestException) {
            false
        }

    private fun unavailable(
        path: String,
        cause: Exception,
    ): GuestException {
        val reason = if (cause is ProxmoxStatusException) "HTTP ${cause.code}" else cause.javaClass.simpleName
        log.warn("Proxmox GET {} 실패: {}", path, reason)
        return GuestException.ProxmoxUnavailable
    }

    private companion object {
        val nodePattern = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?")

        // pveproxy는 노드 연결 실패를 59x로, 앞단 프록시는 502~504로 답한다. 둘 다 API가 처리했는지 알 수 없다.
        val answeredByApi = 400..501
    }
}

/** API 경로와 cluster/resources의 type에 함께 쓰는 이름 */
internal val GuestKind.path: String
    get() =
        when (this) {
            GuestKind.LXC -> "lxc"
            GuestKind.QEMU -> "qemu"
        }

/** 디스크를 저장할 스토리지가 허용해야 하는 content 종류 */
internal val GuestKind.diskContent: String
    get() =
        when (this) {
            GuestKind.LXC -> "rootdir"
            GuestKind.QEMU -> "images"
        }
