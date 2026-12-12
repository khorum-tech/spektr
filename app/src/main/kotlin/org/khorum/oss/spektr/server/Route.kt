package org.khorum.oss.spektr.server

import org.khorum.oss.spektr.http.SpektrRequest
import org.khorum.oss.spektr.http.SpektrResponse

/** Answers the requests it handles and returns null for the rest, so the next route gets them. */
fun interface Route {
    fun handle(request: SpektrRequest): SpektrResponse?
}
