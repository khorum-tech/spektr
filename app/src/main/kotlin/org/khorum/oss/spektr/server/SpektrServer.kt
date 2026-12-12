package org.khorum.oss.spektr.server

import org.khorum.oss.spektr.admin.AdminRoutes
import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.http.HttpBackend
import org.khorum.oss.spektr.http.JettyBackend
import org.khorum.oss.spektr.http.PayloadTooLargeException
import org.khorum.oss.spektr.http.SpektrRequest
import org.khorum.oss.spektr.http.SpektrResponse
import org.khorum.oss.spektr.logging.PayloadLogger
import org.khorum.oss.spektr.logging.RequestLogger
import org.khorum.oss.spektr.service.EndpointCatalog
import org.khorum.oss.spektr.service.JarEndpointLoader
import org.khorum.oss.spektr.service.RestRouter
import org.khorum.oss.spektr.service.SoapRouter
import org.khorum.oss.spektr.utils.Loggable

/**
 * Spektr itself: loads the endpoint JARs and serves them, with health and (when enabled) admin
 * routes in front. Routes are tried in order: health, admin, SOAP, REST; a request none of them
 * answers gets 404.
 */
class SpektrServer(
    val properties: SpektrProperties,
    private val backend: HttpBackend = JettyBackend(maxUnreadBodyBytes = properties.admin.maxUploadSize.bytes)
) : AutoCloseable, Loggable {
    val catalog = EndpointCatalog()
    val loader = JarEndpointLoader(properties.endpointJarsDir, catalog, properties)
    private val requestLogger = RequestLogger()
    private val routes: List<Route> = buildRoutes()

    @Volatile
    var port: Int = -1
        private set

    private fun buildRoutes(): List<Route> {
        val payloadLogger = PayloadLogger(properties)
        return buildList {
            add(HealthRoute())
            if (properties.admin.enabled) add(AdminRoutes(properties, loader))
            if (properties.soap.enabled) add(SoapRouter(catalog, payloadLogger))
            if (properties.rest.enabled) add(RestRouter(catalog, payloadLogger))
        }
    }

    /** Loads the startup JARs and starts serving. Returns this server, now listening on [port]. */
    fun start(): SpektrServer {
        loader.init()
        port = backend.start(properties.server.port) { request -> dispatch(request) }
        log.info(
            "Spektr is serving on port {} (REST {}, SOAP {}, admin {})", port,
            onOff(properties.rest.enabled), onOff(properties.soap.enabled), onOff(properties.admin.enabled)
        )
        return this
    }

    fun stop() {
        backend.stop()
        log.info("Spektr stopped")
    }

    override fun close() = stop()

    /** Answers one request: picks the route, turns failures into error responses and logs the request. */
    fun dispatch(request: SpektrRequest): SpektrResponse {
        val start = System.nanoTime()
        request.correlationId = requestLogger.correlationId(request)
        val response = route(request).withHeader(RequestLogger.CORRELATION_ID_HEADER, request.correlationId)
        requestLogger.log(request, response.status, start)
        return response
    }

    @Suppress("TooGenericExceptionCaught") // Handler code from endpoint JARs can fail in any way.
    private fun route(request: SpektrRequest): SpektrResponse = try {
        routes.firstNotNullOfOrNull { it.handle(request) } ?: ErrorResponses.of(NOT_FOUND, request)
    } catch (e: PayloadTooLargeException) {
        log.warn("Refused a request body larger than {} bytes", e.limitBytes)
        ErrorResponses.of(CONTENT_TOO_LARGE, request)
    } catch (e: Exception) {
        log.error("Request to {} failed: {}", request.route ?: RequestLogger.UNMATCHED_ROUTE, e.message, e)
        ErrorResponses.of(SERVER_ERROR, request)
    }

    private fun onOff(enabled: Boolean) = if (enabled) "on" else "off"

    companion object {
        private const val NOT_FOUND = 404
        private const val CONTENT_TOO_LARGE = 413
        private const val SERVER_ERROR = 500
    }
}
