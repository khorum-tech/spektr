package org.khorum.oss.spektr.server

import org.khorum.oss.spektr.http.SpektrRequest
import org.khorum.oss.spektr.http.SpektrResponse
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Spektr's own error bodies, in the shape Spring Boot used: timestamp, path, status, error and requestId. */
object ErrorResponses {
    private val REASONS = mapOf(
        400 to "Bad Request",
        401 to "Unauthorized",
        404 to "Not Found",
        405 to "Method Not Allowed",
        413 to "Content Too Large",
        415 to "Unsupported Media Type",
        422 to "Unprocessable Content",
        500 to "Internal Server Error"
    )

    fun of(status: Int, request: SpektrRequest): SpektrResponse = SpektrResponse.json(
        status,
        linkedMapOf(
            "timestamp" to OffsetDateTime.now(ZoneOffset.UTC).toString(),
            "path" to request.rawPath,
            "status" to status,
            "error" to (REASONS[status] ?: "Error"),
            "requestId" to request.correlationId
        )
    )
}
