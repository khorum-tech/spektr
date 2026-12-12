package org.khorum.oss.spektr.admin

/**
 * Paths Spektr keeps for itself. Mock endpoints never match them, so a mock at `/admin/...` and
 * the admin API can't shadow each other, and endpoint JARs that declare them are refused.
 */
object AdminPaths {
    const val RESERVED_PREFIX = "/_spektr"
    const val ADMIN_PREFIX = "$RESERVED_PREFIX/admin"
    const val ENDPOINTS = "$ADMIN_PREFIX/endpoints"

    /** True for [RESERVED_PREFIX] itself and anything under it. */
    fun isReserved(path: String): Boolean = isUnder(path, RESERVED_PREFIX)

    /** True for [ADMIN_PREFIX] itself and anything under it. */
    fun isAdmin(path: String): Boolean = isUnder(path, ADMIN_PREFIX)

    private fun isUnder(path: String, prefix: String): Boolean = path == prefix || path.startsWith("$prefix/")
}
