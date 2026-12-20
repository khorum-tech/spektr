package org.khorum.oss.spektr.quickstart

import org.junit.jupiter.api.Test
import org.khorum.oss.spektr.test.SpektrContainer
import org.khorum.oss.spektr.test.WithSpektr
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@WithSpektr(modules = [GreetingEndpoints::class])
class GreetingTest {
    private val client = HttpClient.newHttpClient()

    @Test
    fun `answers a REST request`(spektr: SpektrContainer) {
        val request = HttpRequest.newBuilder(URI.create("${spektr.baseUrl}/api/hello/Ada")).build()

        val response = client.send(request, HttpResponse.BodyHandlers.ofString())

        assertEquals(200, response.statusCode())
        assertTrue(response.body().contains("Hello, Ada!"), response.body())
    }

    @Test
    fun `answers a SOAP request`(spektr: SpektrContainer) {
        val envelope = """
            <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
              <soap:Body><greetRequest><name>Grace</name></greetRequest></soap:Body>
            </soap:Envelope>
        """.trimIndent()
        val request = HttpRequest.newBuilder(URI.create("${spektr.baseUrl}/ws"))
            .header("Content-Type", "text/xml")
            .header("SOAPAction", "Greet")
            .POST(HttpRequest.BodyPublishers.ofString(envelope))
            .build()

        val response = client.send(request, HttpResponse.BodyHandlers.ofString())

        assertEquals(200, response.statusCode())
        assertTrue(response.body().contains("Hello, Grace!"), response.body())
    }
}
