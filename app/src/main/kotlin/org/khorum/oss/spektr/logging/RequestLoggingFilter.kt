package org.khorum.oss.spektr.logging

import org.khorum.oss.spektr.utils.Loggable
import org.springframework.core.Ordered
import org.springframework.stereotype.Component
import org.springframework.web.reactive.HandlerMapping
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import org.springframework.web.util.pattern.PathPattern
import reactor.core.publisher.Mono
import reactor.core.publisher.SignalType
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Logs one line per request at INFO: method, route template, status, duration and correlation id.
 *
 * Only the template is logged (`GET /houses/{id}`), never the concrete path, path variables or query
 * values. The correlation id comes from the `X-Correlation-Id` request header when it is a plain
 * token, otherwise a new one is made; either way it is sent back in the response header.
 */
@Component
class RequestLoggingFilter : WebFilter, Ordered, Loggable {

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE

    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> {
        val start = System.nanoTime()
        val correlationId = correlationId(exchange)
        exchange.attributes[CORRELATION_ID_ATTRIBUTE] = correlationId
        exchange.response.headers.set(CORRELATION_ID_HEADER, correlationId)

        return chain.filter(exchange).doFinally { signal -> logRequest(exchange, signal, start, correlationId) }
    }

    private fun logRequest(exchange: ServerWebExchange, signal: SignalType, start: Long, correlationId: String) {
        val route = routeTemplate(exchange)
        val status = when (signal) {
            SignalType.ON_ERROR -> SERVER_ERROR
            else -> exchange.response.statusCode?.value() ?: OK
        }
        val millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        val method = exchange.request.method.name()
        if (route.startsWith(ACTUATOR_PREFIX)) {
            log.debug("{} {} {} {}ms correlationId={}", method, route, status, millis, correlationId)
        } else {
            log.info("{} {} {} {}ms correlationId={}", method, route, status, millis, correlationId)
        }
    }

    companion object {
        const val CORRELATION_ID_HEADER = "X-Correlation-Id"
        const val CORRELATION_ID_ATTRIBUTE = "org.khorum.oss.spektr.correlationId"

        /** Set by the mock routers to the matched endpoint's path template. */
        const val ROUTE_ATTRIBUTE = "org.khorum.oss.spektr.route"
        const val UNMATCHED_ROUTE = "<unmatched>"

        private const val OK = 200
        private const val SERVER_ERROR = 500
        private const val ACTUATOR_PREFIX = "/actuator"
        private val VALID_CORRELATION_ID = Regex("^[A-Za-z0-9._-]{1,64}$")

        internal fun correlationId(exchange: ServerWebExchange): String =
            exchange.request.headers.getFirst(CORRELATION_ID_HEADER)
                ?.takeIf { VALID_CORRELATION_ID.matches(it) }
                ?: UUID.randomUUID().toString()

        internal fun routeTemplate(exchange: ServerWebExchange): String =
            exchange.getAttribute<String>(ROUTE_ATTRIBUTE)
                ?: exchange.getAttribute<PathPattern>(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)?.patternString
                ?: UNMATCHED_ROUTE
    }
}
