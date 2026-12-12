package org.khorum.oss.spektr.logging

import org.khorum.oss.spektr.http.SpektrRequest
import org.khorum.oss.spektr.utils.Loggable
import java.util.UUID

/**
 * Logs one line per request at INFO: method, route template, status, duration and correlation id.
 *
 * Only the template is logged (`GET /houses/{id}`), never the concrete path, path variables or query
 * values. The correlation id comes from the `X-Correlation-Id` request header when it is a plain
 * token, otherwise a new one is made; either way it is sent back in the response header. Health
 * checks log at DEBUG.
 */
class RequestLogger : Loggable {

    /** The correlation id for [request]: its own when valid, otherwise a new one. */
    fun correlationId(request: SpektrRequest): String =
        request.header(CORRELATION_ID_HEADER)?.takeIf { VALID_CORRELATION_ID.matches(it) }
            ?: UUID.randomUUID().toString()

    fun log(request: SpektrRequest, status: Int, startNanos: Long) {
        val route = request.route ?: UNMATCHED_ROUTE
        val millis = (System.nanoTime() - startNanos) / NANOS_PER_MILLI
        // Mock route labels already start with their method ("GET /houses/{id}"); others don't.
        val label = if (route.startsWith("${request.method} ")) route else "${request.method} $route"
        if (route.startsWith(ACTUATOR_PREFIX) || route.startsWith(HEALTH_ROUTE)) {
            log.debug("{} {} {}ms correlationId={}", label, status, millis, request.correlationId)
        } else {
            log.info("{} {} {}ms correlationId={}", label, status, millis, request.correlationId)
        }
    }

    companion object {
        const val CORRELATION_ID_HEADER = "X-Correlation-Id"
        const val UNMATCHED_ROUTE = "<unmatched>"

        private const val NANOS_PER_MILLI = 1_000_000L
        private const val ACTUATOR_PREFIX = "/actuator"
        private const val HEALTH_ROUTE = "/_spektr/health"
        private val VALID_CORRELATION_ID = Regex("^[A-Za-z0-9._-]{1,64}$")
    }
}
