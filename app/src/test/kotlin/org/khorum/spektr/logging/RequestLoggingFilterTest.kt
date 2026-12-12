package org.khorum.spektr.logging

import org.junit.jupiter.api.Test
import org.khorum.oss.spektr.logging.RequestLoggingFilter
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import reactor.test.StepVerifier
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class RequestLoggingFilterTest {

    private val filter = RequestLoggingFilter()

    private fun run(exchange: MockServerWebExchange, chain: WebFilterChain = WebFilterChain { Mono.empty() }) {
        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete()
    }

    @Test
    fun `a plain correlation id from the request is sent back`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/houses/1").header(RequestLoggingFilter.CORRELATION_ID_HEADER, "abc-123")
        )

        run(exchange)

        assertEquals("abc-123", exchange.response.headers.getFirst(RequestLoggingFilter.CORRELATION_ID_HEADER))
    }

    @Test
    fun `an unsafe correlation id is replaced`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/houses/1").header(RequestLoggingFilter.CORRELATION_ID_HEADER, "bad id\nlog")
        )

        run(exchange)

        val sent = exchange.response.headers.getFirst(RequestLoggingFilter.CORRELATION_ID_HEADER)
        assertNotEquals("bad id\nlog", sent)
        assertEquals(36, sent?.length)
    }

    @Test
    fun `the route template set by a router is used, never the concrete path`() {
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/houses/1?owner=casper"))

        run(exchange, WebFilterChain { ex ->
            ex.attributes[RequestLoggingFilter.ROUTE_ATTRIBUTE] = "GET /houses/{id}"
            ex.response.statusCode = HttpStatus.CREATED
            Mono.empty()
        })

        assertEquals("GET /houses/{id}", RequestLoggingFilter.routeTemplate(exchange))
    }

    @Test
    fun `requests no route matched are logged as unmatched`() {
        val exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/nothing/here"))

        run(exchange)

        assertEquals(RequestLoggingFilter.UNMATCHED_ROUTE, RequestLoggingFilter.routeTemplate(exchange))
    }
}
