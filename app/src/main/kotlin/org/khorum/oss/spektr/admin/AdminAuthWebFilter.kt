package org.khorum.oss.spektr.admin

import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.config.SpektrProperties.AdminProperties.Companion.MIN_TOKEN_LENGTH
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.core.Ordered
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import java.security.MessageDigest

/**
 * Requires `Authorization: Bearer <spektr.admin.token>` on every request under /admin.
 * Only exists while `spektr.admin.enabled` is true; startup fails if the token is missing or short.
 */
@Component
@ConditionalOnProperty(name = ["spektr.admin.enabled"], havingValue = "true")
class AdminAuthWebFilter(properties: SpektrProperties) : WebFilter, Ordered {
    private val expected: ByteArray

    init {
        val token = properties.admin.token
        check(token.length >= MIN_TOKEN_LENGTH) {
            "spektr.admin.token (SPEKTR_ADMIN_TOKEN) must be at least $MIN_TOKEN_LENGTH characters " +
                "when spektr.admin.enabled is true"
        }
        expected = digest(token)
    }

    // Right after request logging, so rejected calls are still logged.
    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 1

    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> {
        if (!isAdminPath(exchange)) return chain.filter(exchange)
        if (isAuthorized(exchange)) return chain.filter(exchange)

        val response = exchange.response
        response.statusCode = HttpStatus.UNAUTHORIZED
        response.headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"spektr-admin\"")
        return response.setComplete()
    }

    private fun isAdminPath(exchange: ServerWebExchange): Boolean {
        val path = exchange.request.path.pathWithinApplication().value()
        return path == ADMIN_PREFIX || path.startsWith("$ADMIN_PREFIX/")
    }

    private fun isAuthorized(exchange: ServerWebExchange): Boolean {
        val header = exchange.request.headers.getFirst(HttpHeaders.AUTHORIZATION) ?: return false
        if (!header.startsWith(BEARER_PREFIX, ignoreCase = true)) return false
        // Comparing digests keeps the comparison constant-time and independent of the token length.
        return MessageDigest.isEqual(expected, digest(header.substring(BEARER_PREFIX.length).trim()))
    }

    private fun digest(value: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))

    companion object {
        private const val ADMIN_PREFIX = "/admin"
        private const val BEARER_PREFIX = "Bearer "
    }
}
