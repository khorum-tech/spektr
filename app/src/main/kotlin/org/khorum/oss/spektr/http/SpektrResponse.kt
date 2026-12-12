package org.khorum.oss.spektr.http

import java.nio.charset.StandardCharsets

/** An HTTP response built by a route. A null [body] sends no content. */
class SpektrResponse(
    val status: Int,
    val headers: List<Pair<String, String>> = emptyList(),
    val body: ByteArray? = null
) {
    fun header(name: String): String? = headers.lastOrNull { it.first.equals(name, ignoreCase = true) }?.second

    fun withHeader(name: String, value: String): SpektrResponse = SpektrResponse(status, headers + (name to value), body)

    companion object {
        const val APPLICATION_JSON = "application/json"

        fun empty(status: Int, vararg headers: Pair<String, String>) = SpektrResponse(status, headers.toList())

        fun text(status: Int, contentType: String, body: String, headers: List<Pair<String, String>> = emptyList()) =
            SpektrResponse(
                status,
                headers.filterNot { it.first.equals(SpektrRequest.CONTENT_TYPE, ignoreCase = true) } +
                    (SpektrRequest.CONTENT_TYPE to contentType),
                body.toByteArray(StandardCharsets.UTF_8)
            )

        fun json(status: Int, value: Any) = text(status, APPLICATION_JSON, Json.write(value))
    }
}
