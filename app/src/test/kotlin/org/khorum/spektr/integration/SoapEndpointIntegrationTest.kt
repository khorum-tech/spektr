package org.khorum.spektr.integration

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.khorum.spektr.support.TestServer
import org.khorum.spektr.support.TestServer.Companion.json
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** SOAP mocks from the example JARs, served over real HTTP next to the REST ones. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SoapEndpointIntegrationTest {

    private val server = TestServer()

    @AfterAll
    fun stop() = server.close()

    private fun envelope(body: String) = """
        <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
          <soap:Body>
            $body
          </soap:Body>
        </soap:Envelope>
    """.trimIndent()

    private fun soap(path: String, action: String, body: String) =
        server.post(path, envelope(body), "SOAPAction" to "\"$action\"", "Content-Type" to "text/xml")

    @Test
    fun `SOAP endpoint returns correct response for ListGhosts action`() {
        val response = soap("/ws", "ListGhosts", """<ListGhosts xmlns="https://org.khorum-oss.com/ghost-book"/>""")

        assertEquals(200, response.statusCode())
        assertTrue(response.headers().firstValue("Content-Type").get().startsWith("text/xml"))
        assertTrue(response.body().contains("listGhostsResponse"))
        assertTrue(response.body().contains("Poltergeist"))
    }

    @Test
    fun `SOAP endpoint returns correct response for GetGhost action`() {
        val response = soap(
            "/ws", "GetGhost",
            """<GetGhost xmlns="https://org.khorum-oss.com/ghost-book"><type>OBAKE</type></GetGhost>"""
        )

        assertEquals(200, response.statusCode())
        assertTrue(response.headers().firstValue("Content-Type").get().startsWith("text/xml"))
        assertTrue(response.body().contains("getGhostResponse"))
        assertTrue(response.body().contains("OBAKE"))
        assertTrue(response.body().contains("Nippon"))
    }

    @Test
    fun `SOAP endpoint with unknown action returns 404`() {
        assertEquals(404, soap("/ws", "UnknownAction", "<UnknownAction/>").statusCode())
    }

    @Test
    fun `SOAP endpoint with wrong path returns 404`() {
        val response = soap("/ws/nonexistent", "ListGhosts", """<ListGhosts xmlns="https://org.khorum-oss.com/ghost-book"/>""")

        assertEquals(404, response.statusCode())
    }

    @Test
    fun `REST endpoints still work alongside SOAP`() {
        val response = server.get("/haunted-houses/01bd32f5-325f-41d3-8047-4812d197a183")

        assertEquals(200, response.statusCode())
        assertEquals("Amityville", json(response.body())["address"]["city"].asString())
    }
}
