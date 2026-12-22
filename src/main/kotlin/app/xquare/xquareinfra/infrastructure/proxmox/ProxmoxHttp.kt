package app.xquare.xquareinfra.infrastructure.proxmox

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.NullNode
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import java.io.IOException
import java.time.Duration

/** 응답을 끝까지 받은 HTTP 오류. 본문에는 내부 정보가 있을 수 있어 상태 코드만 남긴다. */
internal class ProxmoxStatusException(
    val code: Int,
) : IOException("Proxmox HTTP $code")

/**
 * 토큰을 싣는 모든 Proxmox 호출의 전송 규칙: HTTPS만 허용하고, 리디렉션·자동 재전송·캐시·공용 인터셉터를 쓰지 않는다.
 * 잘못된 CA는 첫 호출에서 GeneralSecurityException, 잘못된 설정은 IllegalArgumentException으로 드러난다.
 */
internal class ProxmoxHttp(
    client: OkHttpClient,
    private val config: ProxmoxProperties,
    private val mapper: ObjectMapper,
    private val timeout: Duration,
) {
    private val http by lazy {
        ProxmoxFeignConfig()
            .buildHttpClient(client, config)
            .newBuilder()
            .apply {
                interceptors().clear() // Do not log catalog identifiers or cache an inventory snapshot.
                networkInterceptors().clear()
                cache(null)
                followRedirects(false)
                followSslRedirects(false)
                retryOnConnectionFailure(false)
                readTimeout(timeout)
                writeTimeout(timeout)
                callTimeout(timeout)
            }.build()
    }

    fun get(
        path: String,
        vararg query: Pair<String, String>,
    ): JsonNode = call("GET", path, query, null).takeUnless { it.isNull } ?: throw IOException()

    /** data가 없는 성공 응답은 NullNode다. */
    fun send(
        method: String,
        path: String,
        vararg form: Pair<String, String>,
    ): JsonNode {
        val body = FormBody.Builder().apply { form.forEach { (key, value) -> add(key, value) } }.build()
        return call(method, path, emptyArray(), body)
    }

    private fun call(
        method: String,
        path: String,
        query: Array<out Pair<String, String>>,
        body: RequestBody?,
    ): JsonNode {
        val url = config.url.toHttpUrl()
        require(url.isHttps)
        require(config.tokenId.isNotBlank() && config.tokenSecret.isNotBlank())
        val endpoint =
            url
                .newBuilder()
                .addPathSegments("api2/json/$path")
                .apply { query.forEach { (key, value) -> addQueryParameter(key, value) } }
                .build()
        val request =
            Request
                .Builder()
                .url(endpoint)
                .method(method, body)
                .header("Authorization", "PVEAPIToken=${config.tokenId}=${config.tokenSecret}")
                .header("Cache-Control", "no-cache, no-store")
                .build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ProxmoxStatusException(response.code)
            if (response.header("Age")?.let { it != "0" } == true) throw IOException()
            val bytes = response.body?.byteStream()?.readNBytes(MAX_BYTES + 1) ?: throw IOException()
            require(bytes.size <= MAX_BYTES)
            mapper.readTree(bytes)?.get("data") ?: NullNode.instance
        }
    }

    private companion object {
        const val MAX_BYTES = 1024 * 1024
    }
}
