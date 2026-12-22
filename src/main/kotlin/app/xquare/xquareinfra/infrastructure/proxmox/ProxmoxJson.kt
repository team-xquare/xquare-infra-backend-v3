package app.xquare.xquareinfra.infrastructure.proxmox

import com.fasterxml.jackson.databind.JsonNode

internal fun JsonNode.text(key: String): String? = get(key)?.takeIf { it.isTextual }?.textValue()

internal fun JsonNode.number(key: String): Long? = get(key)?.takeIf { it.isIntegralNumber && it.canConvertToLong() }?.longValue()

internal fun JsonNode.flag(key: String): Boolean? =
    get(key)?.let {
        when {
            it.isBoolean -> it.booleanValue()
            number(key) == 1L -> true
            number(key) == 0L -> false
            else -> null
        }
    }

/** 켜져 있고 kind를 저장할 수 있는 스토리지 한 건. */
internal fun List<JsonNode>.store(
    name: String,
    kind: String,
): JsonNode? =
    singleOrNull { it.text("storage") == name }?.takeIf {
        it.flag("active") == true && it.flag("enabled") == true && kind in it.text("content").orEmpty().split(',')
    }
