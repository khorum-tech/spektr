package org.khorum.oss.spektr.logging

import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.utils.Loggable
import org.springframework.stereotype.Component

/**
 * Logs mock request and response payloads when `spektr.logging.payloads.enabled` is set.
 * Everything it logs goes through [PayloadRedactor] first.
 */
@Component
class PayloadLogger(properties: SpektrProperties = SpektrProperties()) : Loggable {
    private val config = properties.logging.payloads
    private val redactor = PayloadRedactor(config.redactKeys, config.maxLength)

    val enabled: Boolean get() = config.enabled

    @Suppress("LongParameterList")
    fun request(
        route: String,
        correlationId: String?,
        path: String,
        query: Map<String, List<String>>,
        headers: Map<String, List<String>>,
        body: String?
    ) {
        if (!enabled) return
        log.info(
            "Request {} correlationId={} path={} query={} headers={} body={}",
            route, correlationId, path, redactor.query(query), redactor.headers(headers), redactor.body(body)
        )
    }

    fun response(route: String, correlationId: String?, status: Int, body: String?) {
        if (!enabled) return
        log.info("Response {} correlationId={} status={} body={}", route, correlationId, status, redactor.body(body))
    }
}

/** Replaces the values of sensitive keys in JSON, XML, form bodies, query parameters and headers. */
class PayloadRedactor(redactKeys: List<String>, private val maxLength: Int) {
    private val keys = redactKeys.map { it.lowercase() }.toSet()
    private val keyPattern = redactKeys.joinToString("|") { Regex.escape(it) }

    private val jsonValue = Regex(
        "(\"(?:$keyPattern)\"\\s*:\\s*)(\"(?:[^\"\\\\]|\\\\.)*\"|[^,}\\]\\s]+)",
        RegexOption.IGNORE_CASE
    )
    private val xmlValue = Regex(
        "(<(?:[\\w.-]+:)?($keyPattern)(?:\\s[^>]*)?>)([^<]*)(</(?:[\\w.-]+:)?\\2\\s*>)",
        RegexOption.IGNORE_CASE
    )
    private val formValue = Regex("((?:^|[&?])(?:$keyPattern)=)([^&\\s]*)", RegexOption.IGNORE_CASE)

    fun body(body: String?): String {
        if (body.isNullOrEmpty()) return "<empty>"
        if (keys.isEmpty()) return truncate(body)
        val redacted = body
            .replace(jsonValue) { "${it.groupValues[1]}\"$REDACTED\"" }
            .replace(xmlValue) { "${it.groupValues[1]}$REDACTED${it.groupValues[4]}" }
            .replace(formValue) { "${it.groupValues[1]}$REDACTED" }
        return truncate(redacted)
    }

    fun query(query: Map<String, List<String>>): Map<String, List<String>> =
        query.mapValues { (name, values) -> if (isSensitive(name)) values.map { REDACTED } else values }

    fun headers(headers: Map<String, List<String>>): Map<String, List<String>> =
        headers.mapValues { (name, values) ->
            if (isSensitive(name) || name.lowercase() in CREDENTIAL_HEADERS) values.map { REDACTED } else values
        }

    private fun isSensitive(name: String): Boolean = name.lowercase() in keys

    private fun truncate(text: String): String =
        if (text.length <= maxLength) text else text.take(maxLength) + "...(${text.length - maxLength} more chars)"

    companion object {
        const val REDACTED = "[REDACTED]"
        private val CREDENTIAL_HEADERS = setOf(
            "authorization", "proxy-authorization", "cookie", "set-cookie", "x-api-key", "x-auth-token"
        )
    }
}
