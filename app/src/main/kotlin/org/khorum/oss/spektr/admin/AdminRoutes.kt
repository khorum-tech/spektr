package org.khorum.oss.spektr.admin

import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.http.BadMultipartException
import org.khorum.oss.spektr.http.Multipart
import org.khorum.oss.spektr.http.PayloadTooLargeException
import org.khorum.oss.spektr.http.SpektrRequest
import org.khorum.oss.spektr.http.SpektrResponse
import org.khorum.oss.spektr.server.ErrorResponses
import org.khorum.oss.spektr.server.Route
import org.khorum.oss.spektr.service.EndpointLoadException
import org.khorum.oss.spektr.service.InvalidEndpointJarException
import org.khorum.oss.spektr.service.JarEndpointLoader
import org.khorum.oss.spektr.utils.Loggable

/**
 * The admin API under [AdminPaths.ENDPOINTS], only routed while `spektr.admin.enabled` is true.
 * Every request under [AdminPaths.ADMIN_PREFIX] needs the admin token, checked before anything else.
 *
 * - `POST /_spektr/admin/endpoints/upload`: multipart/form-data with the JAR in a file part named `jar`
 * - `POST /_spektr/admin/endpoints/reload`: loads every endpoint JAR again
 */
class AdminRoutes(
    properties: SpektrProperties,
    private val loader: JarEndpointLoader,
    private val uploads: JarUploadService = JarUploadService(properties, loader),
    private val auth: AdminAuth = AdminAuth(properties.admin.token)
) : Route, Loggable {
    private val admin = properties.admin

    override fun handle(request: SpektrRequest): SpektrResponse? {
        if (!AdminPaths.isAdmin(request.path)) return null
        if (!auth.isAuthorized(request)) {
            request.route = AdminPaths.ADMIN_PREFIX
            return SpektrResponse.empty(UNAUTHORIZED, AdminAuth.WWW_AUTHENTICATE to AdminAuth.CHALLENGE)
        }
        val action = when (request.path) {
            UPLOAD -> ::upload
            RELOAD -> ::reload
            else -> return null
        }
        request.route = request.path
        if (request.method != POST) return ErrorResponses.of(METHOD_NOT_ALLOWED, request).withHeader("Allow", POST)
        return try {
            timed { action(request) }
        } catch (e: InvalidEndpointJarException) {
            log.warn("Rejected an endpoint JAR: {}", e.message, e.cause)
            SpektrResponse.json(UNPROCESSABLE, AdminError(e.message ?: "Invalid endpoint JAR"))
        } catch (e: UploadTooLargeException) {
            SpektrResponse.json(CONTENT_TOO_LARGE, AdminError(e.message ?: "Upload too large"))
        } catch (e: PayloadTooLargeException) {
            SpektrResponse.json(CONTENT_TOO_LARGE, AdminError("The upload is larger than ${e.limitBytes} bytes"))
        } catch (e: BadMultipartException) {
            SpektrResponse.json(BAD_REQUEST, AdminError(e.message ?: "Bad multipart request"))
        } catch (e: EndpointLoadException) {
            log.error("Reload failed, the previous endpoints are still served: {}", e.message, e)
            SpektrResponse.json(SERVER_ERROR, AdminError("Reload failed; the previous endpoints are still served"))
        }
    }

    private fun upload(request: SpektrRequest): JarEndpointLoader.LoadResult =
        Multipart.parse(request, admin.maxUploadSize.bytes, admin.incomingDir).use { form ->
            val part = form.first(JAR_PART) ?: throw BadMultipartException("Missing the jar part")
            if (part.fileName == null) throw BadMultipartException("The jar part must be a file")
            part.open().use(uploads::upload)
        }

    @Suppress("UnusedParameter") // Same shape as upload, so both fit the action table.
    private fun reload(request: SpektrRequest): JarEndpointLoader.LoadResult = loader.reloadAll()

    private fun timed(work: () -> JarEndpointLoader.LoadResult): SpektrResponse {
        val start = System.currentTimeMillis()
        val result = work()
        return SpektrResponse.json(
            OK,
            ReloadResult(
                endpointsLoaded = result.count,
                soapEndpointsLoaded = result.soapCount,
                jarsProcessed = result.jars,
                reloadTimeMs = System.currentTimeMillis() - start,
                generation = result.generation,
                alreadyLoaded = result.alreadyLoaded
            )
        )
    }

    companion object {
        const val UPLOAD = "${AdminPaths.ENDPOINTS}/upload"
        const val RELOAD = "${AdminPaths.ENDPOINTS}/reload"
        private const val JAR_PART = "jar"
        private const val POST = "POST"
        private const val OK = 200
        private const val BAD_REQUEST = 400
        private const val UNAUTHORIZED = 401
        private const val METHOD_NOT_ALLOWED = 405
        private const val CONTENT_TOO_LARGE = 413
        private const val UNPROCESSABLE = 422
        private const val SERVER_ERROR = 500
    }
}

data class ReloadResult(
    val endpointsLoaded: Int,
    val soapEndpointsLoaded: Int = 0,
    val jarsProcessed: Int,
    val reloadTimeMs: Long,
    val generation: Long = 0,
    /** True when the uploaded JAR was identical to one already loaded, so nothing was reloaded. */
    val alreadyLoaded: Boolean = false
)

data class AdminError(val error: String)
