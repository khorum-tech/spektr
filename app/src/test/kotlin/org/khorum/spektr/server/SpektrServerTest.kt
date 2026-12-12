package org.khorum.spektr.server

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.dsl.rest.DynamicResponse
import org.khorum.oss.spektr.dsl.rest.HttpMethod
import org.khorum.oss.spektr.dsl.rest.RestEndpointDefinition
import org.khorum.oss.spektr.http.Dispatcher
import org.khorum.oss.spektr.http.HttpBackend
import org.khorum.oss.spektr.server.SpektrServer
import org.khorum.oss.spektr.service.EndpointGeneration
import org.khorum.oss.spektr.service.RestRoute
import org.khorum.spektr.support.request
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpektrServerTest {

    @TempDir
    lateinit var tempDir: Path

    /** A backend that never opens a socket, so dispatch can be tested on its own. */
    private class NoBackend : HttpBackend {
        var stopped = false
        override fun start(port: Int, dispatcher: Dispatcher): Int = PORT
        override fun stop() {
            stopped = true
        }
        override fun close() = stop()
    }

    private fun server(properties: SpektrProperties = SpektrProperties(), backend: NoBackend = NoBackend()) =
        SpektrServer(properties.copy(endpointJarsDir = tempDir.toString()), backend)

    private fun publish(server: SpektrServer, vararg endpoints: RestEndpointDefinition) {
        server.catalog.publish(EndpointGeneration(server.catalog.current().id + 1, endpoints.map(::RestRoute), emptyList()))
    }

    @Test
    fun `start reports the backend's port and stop stops the backend`() {
        val backend = NoBackend()
        val server = server(backend = backend).start()

        assertEquals(PORT, server.port)
        server.close()
        assertTrue(backend.stopped)
    }

    @Test
    fun `a handler that fails gives a 500 with a JSON error and the correlation id`() {
        val server = server().start()
        publish(server, RestEndpointDefinition(HttpMethod.GET, "/boom") { error("boom") })

        val response = server.dispatch(request("GET", "/boom", mapOf("X-Correlation-Id" to "req-1")))

        assertEquals(500, response.status)
        assertEquals("req-1", response.header("X-Correlation-Id"))
        val body = JsonMapper.builder().build().readTree(response.body)
        assertEquals("Internal Server Error", body["error"].asString())
        assertEquals("req-1", body["requestId"].asString())
        assertEquals("/boom", body["path"].asString())
    }

    @Test
    fun `a body over the mock limit gives a 413`() {
        val server = server().start()
        publish(server, RestEndpointDefinition(HttpMethod.POST, "/big") { DynamicResponse(body = "ok") })
        val tooBig = "x".repeat((16 * 1024 * 1024) + 1)

        assertEquals(413, server.dispatch(request("POST", "/big", body = tooBig)).status)
    }

    @Test
    fun `turned off protocols and admin are not routed`() {
        val server = server(
            SpektrProperties(
                rest = SpektrProperties.ProtocolProperties(false),
                soap = SpektrProperties.ProtocolProperties(false)
            )
        ).start()
        publish(server, RestEndpointDefinition(HttpMethod.GET, "/on") { DynamicResponse(body = "ok") })

        assertEquals(404, server.dispatch(request("GET", "/on")).status)
        assertEquals(404, server.dispatch(request("POST", "/_spektr/admin/endpoints/reload")).status)
        assertEquals(200, server.dispatch(request("GET", "/_spektr/health")).status)
    }

    @Test
    fun `admin with a short token refuses to start`() {
        assertThrows<IllegalStateException> {
            server(SpektrProperties(admin = SpektrProperties.AdminProperties(enabled = true, token = "short", dir = tempDir.resolve("a").toString())))
        }
    }

    companion object {
        private const val PORT = 4242
    }
}
