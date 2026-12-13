package org.khorum.spektr.integration

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.khorum.spektr.support.TestServer
import org.khorum.spektr.support.TestServer.Companion.json
import java.net.http.HttpClient
import java.net.http.HttpRequest
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** REST mocks from the example JARs, served over real HTTP. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EndpointIntegrationTest {

    private val server = TestServer()

    @AfterAll
    fun stop() = server.close()

    @Test
    fun `GET endpoint returns correct response with path variable`() {
        val response = server.get("/haunted-houses/01bd32f5-325f-41d3-8047-4812d197a183", "Accept" to "application/json")

        assertEquals(200, response.statusCode())
        assertTrue(response.headers().firstValue("Content-Type").get().startsWith("application/json"))
        val body = json(response.body())
        assertEquals("01bd32f5-325f-41d3-8047-4812d197a183", body["id"].asString())
        assertEquals("Amityville", body["address"]["city"].asString())
    }

    @Test
    fun `GET endpoint works with different path variables`() {
        val response = server.get("/haunted-houses/fa5ea8b6-e545-4b79-9310-da92fc04365f")

        assertEquals(200, response.statusCode())
        assertEquals("San Jose", json(response.body())["address"]["city"].asString())
    }

    @Test
    fun `GET all houses returns list`() {
        val response = server.get("/haunted-houses")

        assertEquals(200, response.statusCode())
        val body = json(response.body())
        assertTrue(body.isArray)
        assertEquals(3, body.size())
    }

    @Test
    fun `non-existent endpoint returns 404 with a JSON error`() {
        val response = server.get("/api/nonexistent/123")

        assertEquals(404, response.statusCode())
        val body = json(response.body())
        assertEquals(404, body["status"].asInt())
        assertEquals("/api/nonexistent/123", body["path"].asString())
        assertEquals("Not Found", body["error"].asString())
    }

    @Test
    fun `wrong HTTP method returns 404`() {
        assertEquals(404, server.post("/haunted-houses/01bd32f5-325f-41d3-8047-4812d197a183").statusCode())
    }

    @Test
    fun `every response carries a correlation id, the caller's when it is valid`() {
        val own = server.get("/haunted-houses", "X-Correlation-Id" to "trace-42")
        val made = server.get("/haunted-houses")

        assertEquals("trace-42", own.headers().firstValue("X-Correlation-Id").get())
        assertEquals(36, made.headers().firstValue("X-Correlation-Id").get().length)
    }

    @Test
    fun `health answers on the actuator path and Spektr's own path`() {
        listOf("/actuator/health", "/_spektr/health").forEach { path ->
            val response = server.get(path)
            assertEquals(200, response.statusCode(), path)
            assertEquals("UP", json(response.body())["status"].asString())
        }
    }

    @Test
    fun `HEAD on health answers without a body`() {
        val response = server.send(
            HttpRequest.newBuilder(server.uri("/actuator/health")).method("HEAD", HttpRequest.BodyPublishers.noBody())
        )

        assertEquals(200, response.statusCode())
        assertEquals("", response.body())
    }

    @Test
    fun `mocks are served over cleartext HTTP 2 too`() {
        val h2c = HttpClient.newBuilder().version(HttpClient.Version.HTTP_2).build()

        // The first request upgrades the connection; the second one runs on HTTP/2.
        server.send(HttpRequest.newBuilder(server.uri("/haunted-houses")).GET(), h2c)
        val response = server.send(HttpRequest.newBuilder(server.uri("/haunted-houses")).GET(), h2c)

        assertEquals(200, response.statusCode())
        assertEquals(HttpClient.Version.HTTP_2, response.version())
        assertEquals(3, json(response.body()).size())
    }
}
