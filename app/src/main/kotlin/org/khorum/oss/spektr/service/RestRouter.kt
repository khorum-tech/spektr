package org.khorum.oss.spektr.service

import org.khorum.oss.spektr.admin.AdminPaths
import org.khorum.oss.spektr.dsl.rest.DynamicRequest
import org.khorum.oss.spektr.dsl.rest.DynamicResponse
import org.khorum.oss.spektr.http.Json
import org.khorum.oss.spektr.http.SpektrRequest
import org.khorum.oss.spektr.http.SpektrResponse
import org.khorum.oss.spektr.logging.PayloadLogger
import org.khorum.oss.spektr.server.Route
import java.nio.charset.StandardCharsets

/**
 * Serves the REST endpoints of the current generation. The first endpoint whose method and path
 * pattern match handles the request; a String body is sent as it is, anything else as JSON.
 */
class RestRouter(
    private val catalog: EndpointCatalog,
    private val payloadLogger: PayloadLogger = PayloadLogger(),
    private val maxBodyBytes: Long = MockBodies.MAX_BODY_BYTES
) : Route {

    override fun handle(request: SpektrRequest): SpektrResponse? {
        // Spektr's own paths never reach a mock, whatever pattern the mock declares.
        if (AdminPaths.isReserved(request.path)) return null
        val generation = catalog.acquire()
        try {
            var variables: Map<String, String> = emptyMap()
            val matched = generation.rest.firstOrNull { route ->
                route.definition.method.name == request.method &&
                    route.pattern.match(request.segments)?.also { variables = it } != null
            } ?: return null
            request.route = matched.label

            val dynamicRequest = DynamicRequest(
                headers = request.headers,
                pathVariables = variables,
                queryParams = request.queryParams,
                body = request.bodyAsString(maxBodyBytes).ifEmpty { null }
            )
            payloadLogger.request(
                matched.label, request.correlationId, request.path,
                dynamicRequest.queryParams, dynamicRequest.headers, dynamicRequest.body
            )
            val response = matched.definition.handler.handle(dynamicRequest)
            val body = responseBody(response.body)
            payloadLogger.response(matched.label, request.correlationId, response.status, body)
            return toResponse(response, body)
        } finally {
            generation.release()
        }
    }

    private fun responseBody(body: Any?): String? = when (body) {
        null -> null
        is String -> body
        else -> Json.write(body)
    }

    private fun toResponse(response: DynamicResponse, body: String?): SpektrResponse {
        val headers = response.headers.toList()
        if (body == null) return SpektrResponse(response.status, headers)
        // A Content-Type the handler set wins; otherwise bodies are sent as JSON.
        val withType = if (headers.any { it.first.equals(SpektrRequest.CONTENT_TYPE, ignoreCase = true) }) {
            headers
        } else {
            headers + (SpektrRequest.CONTENT_TYPE to SpektrResponse.APPLICATION_JSON)
        }
        return SpektrResponse(response.status, withType, body.toByteArray(StandardCharsets.UTF_8))
    }
}

/** Limits on mock request bodies. */
object MockBodies {
    /** Larger request bodies are refused with 413 before a handler runs. */
    const val MAX_BODY_BYTES = 16L * 1024 * 1024
}
