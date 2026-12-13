package org.khorum.spektr.support

import org.khorum.oss.spektr.http.SpektrRequest
import java.io.ByteArrayInputStream

/** Builds a [SpektrRequest] the way the HTTP backend would, for route and router tests. */
fun request(
    method: String,
    target: String,
    headers: Map<String, String> = emptyMap(),
    body: String = ""
): SpektrRequest {
    val path = target.substringBefore('?')
    val query = target.substringAfter('?', "").ifEmpty { null }
    return SpektrRequest(method, path, query, headers.mapValues { listOf(it.value) }) {
        ByteArrayInputStream(body.toByteArray())
    }
}
