package org.khorum.oss.spektr.admin

import org.khorum.oss.spektr.config.SpektrProperties.AdminProperties.Companion.MIN_TOKEN_LENGTH
import org.khorum.oss.spektr.http.SpektrRequest
import java.security.MessageDigest

/** Checks `Authorization: Bearer <spektr.admin.token>`. Creating it fails if the token is missing or short. */
class AdminAuth(token: String) {
    private val expected: ByteArray

    init {
        check(token.length >= MIN_TOKEN_LENGTH) {
            "spektr.admin.token (SPEKTR_ADMIN_TOKEN) must be at least $MIN_TOKEN_LENGTH characters " +
                "when spektr.admin.enabled is true"
        }
        expected = digest(token)
    }

    fun isAuthorized(request: SpektrRequest): Boolean {
        val header = request.header(AUTHORIZATION) ?: return false
        if (!header.startsWith(BEARER_PREFIX, ignoreCase = true)) return false
        // Comparing digests keeps the comparison constant-time and independent of the token length.
        return MessageDigest.isEqual(expected, digest(header.substring(BEARER_PREFIX.length).trim()))
    }

    private fun digest(value: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))

    companion object {
        const val AUTHORIZATION = "Authorization"
        const val WWW_AUTHENTICATE = "WWW-Authenticate"
        const val CHALLENGE = "Bearer realm=\"spektr-admin\""
        private const val BEARER_PREFIX = "Bearer "
    }
}
