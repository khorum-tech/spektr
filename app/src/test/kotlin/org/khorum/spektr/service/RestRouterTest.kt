package org.khorum.spektr.service

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.dsl.rest.DynamicRequest
import org.khorum.oss.spektr.dsl.rest.DynamicResponse
import org.khorum.oss.spektr.dsl.rest.HttpMethod
import org.khorum.oss.spektr.dsl.rest.RestEndpointDefinition
import org.khorum.oss.spektr.http.PayloadTooLargeException
import org.khorum.oss.spektr.logging.PayloadLogger
import org.khorum.oss.spektr.service.EndpointCatalog
import org.khorum.oss.spektr.service.EndpointGeneration
import org.khorum.oss.spektr.service.RestRoute
import org.khorum.oss.spektr.service.RestRouter
import org.khorum.spektr.support.request
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RestRouterTest {

    private val catalog = EndpointCatalog()
    private var generationId = 0L
    private val router = RestRouter(catalog, maxBodyBytes = BODY_LIMIT)

    private fun publish(vararg endpoints: RestEndpointDefinition) {
        catalog.publish(EndpointGeneration(++generationId, endpoints.map(::RestRoute), emptyList()))
    }

    @Test
    fun `unregistered path and wrong method are not handled`() {
        publish(RestEndpointDefinition(HttpMethod.GET, "/test") { DynamicResponse(body = "ok") })

        assertNull(router.handle(request("GET", "/nonexistent")))
        assertNull(router.handle(request("POST", "/test")))
    }

    @Test
    fun `matched GET passes path variables, query params and headers to the handler`() {
        val captured = AtomicReference<DynamicRequest>()
        publish(
            RestEndpointDefinition(HttpMethod.GET, "/ghosts/{id}") { request ->
                captured.set(request)
                DynamicResponse(status = 201, headers = mapOf("X-Ghost" to "boo"), body = mapOf("id" to "7"))
            }
        )

        val req = request("GET", "/ghosts/7?name=casper", mapOf("X-Trace" to "abc"))
        val response = assertNotNull(router.handle(req))

        assertEquals(201, response.status)
        assertEquals("boo", response.header("X-Ghost"))
        assertEquals("application/json", response.header("Content-Type"))
        assertEquals("""{"id":"7"}""", response.body!!.decodeToString())
        assertEquals("GET /ghosts/{id}", req.route)
        val handled = captured.get()
        assertEquals(mapOf("id" to "7"), handled.pathVariables)
        assertEquals(listOf("casper"), handled.queryParams["name"])
        assertEquals(listOf("abc"), handled.headers["x-trace"])
        assertNull(handled.body)
    }

    @Test
    fun `matched POST passes the body and returns a string body as it is`() {
        val captured = AtomicReference<DynamicRequest>()
        publish(
            RestEndpointDefinition(HttpMethod.POST, "/ghosts") { request ->
                captured.set(request)
                DynamicResponse(body = "{\"ok\":true}")
            }
        )

        val response = assertNotNull(router.handle(request("POST", "/ghosts", body = "{\"name\":\"casper\"}")))

        assertEquals(200, response.status)
        assertEquals("{\"ok\":true}", response.body!!.decodeToString())
        assertEquals("{\"name\":\"casper\"}", captured.get().body)
    }

    @Test
    fun `a Content-Type set by the handler wins`() {
        publish(
            RestEndpointDefinition(HttpMethod.GET, "/text") {
                DynamicResponse(headers = mapOf("content-type" to "text/plain"), body = "hi")
            }
        )

        val response = assertNotNull(router.handle(request("GET", "/text")))

        assertEquals("text/plain", response.header("Content-Type"))
        assertEquals(1, response.headers.count { it.first.equals("Content-Type", ignoreCase = true) })
    }

    @Test
    fun `a response without a body has status only`() {
        publish(RestEndpointDefinition(HttpMethod.DELETE, "/ghosts/{id}") { DynamicResponse(status = 204) })

        val response = assertNotNull(router.handle(request("DELETE", "/ghosts/7")))

        assertEquals(204, response.status)
        assertNull(response.header("Content-Type"))
        assertNull(response.body)
    }

    @Test
    fun `the first matching endpoint wins`() {
        publish(
            RestEndpointDefinition(HttpMethod.GET, "/ghosts/special") { DynamicResponse(body = "special") },
            RestEndpointDefinition(HttpMethod.GET, "/ghosts/{id}") { DynamicResponse(body = "any") }
        )

        assertEquals("special", router.handle(request("GET", "/ghosts/special"))!!.body!!.decodeToString())
        assertEquals("any", router.handle(request("GET", "/ghosts/7"))!!.body!!.decodeToString())
    }

    @Test
    fun `bodies over the limit are refused before the handler runs`() {
        publish(RestEndpointDefinition(HttpMethod.POST, "/ghosts") { error("the handler must not run") })

        assertThrows<PayloadTooLargeException> {
            router.handle(request("POST", "/ghosts", body = "x".repeat(BODY_LIMIT.toInt() + 1)))
        }
    }

    @Test
    fun `a mock never answers under the reserved Spektr path`() {
        publish(
            *listOf("/{area}/admin/endpoints/reload", "/_spektr/admin/endpoints/reload").map { path ->
                RestEndpointDefinition(HttpMethod.POST, path) { DynamicResponse(body = "mock") }
            }.toTypedArray()
        )

        assertNull(router.handle(request("POST", "/_spektr/admin/endpoints/reload")))
    }

    @Test
    fun `payload logging on does not change the response`() {
        val logged = SpektrProperties(
            logging = SpektrProperties.LoggingProperties(SpektrProperties.PayloadLoggingProperties(enabled = true))
        )
        val loggingRouter = RestRouter(catalog, PayloadLogger(logged))
        publish(RestEndpointDefinition(HttpMethod.POST, "/login") { DynamicResponse(body = mapOf("token" to "t")) })

        val response = assertNotNull(
            loggingRouter.handle(request("POST", "/login?apikey=k", mapOf("Authorization" to "Bearer x"), "password=p"))
        )

        assertEquals("""{"token":"t"}""", response.body!!.decodeToString())
    }

    companion object {
        private const val BODY_LIMIT = 64L
    }
}
