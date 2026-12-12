package org.khorum.oss.spektr.server

import org.khorum.oss.spektr.admin.AdminPaths
import org.khorum.oss.spektr.http.SpektrRequest
import org.khorum.oss.spektr.http.SpektrResponse

/**
 * `GET` or `HEAD` on `/actuator/health` (where Spring Boot served it, and where spektr-test and the
 * Docker health checks look) or `/_spektr/health` answers `{"status":"UP"}` once Spektr is serving.
 */
class HealthRoute : Route {
    override fun handle(request: SpektrRequest): SpektrResponse? {
        if (request.path != ACTUATOR_HEALTH && request.path != SPEKTR_HEALTH) return null
        if (request.method != "GET" && request.method != "HEAD") return null
        request.route = request.path
        return SpektrResponse.json(OK, UP)
    }

    companion object {
        const val ACTUATOR_HEALTH = "/actuator/health"
        const val SPEKTR_HEALTH = "${AdminPaths.RESERVED_PREFIX}/health"
        private const val OK = 200
        private val UP = mapOf("status" to "UP")
    }
}
