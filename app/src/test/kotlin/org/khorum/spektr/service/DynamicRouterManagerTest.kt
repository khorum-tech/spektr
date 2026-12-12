package org.khorum.spektr.service

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.khorum.oss.spektr.dsl.rest.DynamicRequest
import org.khorum.oss.spektr.dsl.rest.DynamicResponse
import org.khorum.oss.spektr.dsl.rest.RestEndpointDefinition
import org.khorum.oss.spektr.dsl.rest.HttpMethod
import org.khorum.oss.spektr.service.EndpointCatalog
import org.khorum.oss.spektr.service.EndpointGeneration
import org.khorum.oss.spektr.service.DynamicRouterManager
import org.springframework.http.MediaType
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import org.springframework.web.reactive.function.server.HandlerStrategies
import org.springframework.web.reactive.function.server.ServerRequest
import org.springframework.web.reactive.function.server.ServerResponse
import reactor.core.publisher.Mono
import reactor.test.StepVerifier
import tools.jackson.databind.ObjectMapper
import java.util.concurrent.atomic.AtomicReference

class DynamicRouterManagerTest {

    private lateinit var routerManager: DynamicRouterManager
    private val objectMapper = ObjectMapper()

    private val catalog = EndpointCatalog()
    private var generationId = 0L

    private fun publish(endpoints: List<RestEndpointDefinition>) {
        catalog.publish(EndpointGeneration(++generationId, endpoints, emptyList()))
    }

    @BeforeEach
    fun setUp() {
        routerManager = DynamicRouterManager(objectMapper, catalog)
    }

    @Test
    fun `updateEndpoints registers endpoints correctly`() {
        val endpoints = listOf(
            RestEndpointDefinition(HttpMethod.GET, "/test/{id}") { request ->
                DynamicResponse(body = mapOf("id" to request.pathVariables["id"]))
            }
        )

        publish(endpoints)

        val routerFunction = routerManager.dynamicRouterFunction()
        val request = MockServerHttpRequest.get("/test/123").build()
        val exchange = MockServerWebExchange.from(request)
        val serverRequest = ServerRequest.create(exchange, emptyList())

        StepVerifier.create(routerFunction.route(serverRequest))
            .expectNextCount(1)
            .verifyComplete()
    }

    @Test
    fun `unregistered path returns empty`() {
        publish(emptyList())

        val routerFunction = routerManager.dynamicRouterFunction()
        val request = MockServerHttpRequest.get("/nonexistent").build()
        val exchange = MockServerWebExchange.from(request)
        val serverRequest = ServerRequest.create(exchange, emptyList())

        StepVerifier.create(routerFunction.route(serverRequest))
            .verifyComplete()
    }

    @Test
    fun `wrong method returns empty`() {
        val endpoints = listOf(
            RestEndpointDefinition(HttpMethod.GET, "/test") { _ ->
                DynamicResponse(body = "ok")
            }
        )

        publish(endpoints)

        val routerFunction = routerManager.dynamicRouterFunction()
        val request = MockServerHttpRequest.post("/test").build()
        val exchange = MockServerWebExchange.from(request)
        val serverRequest = ServerRequest.create(exchange, emptyList())

        StepVerifier.create(routerFunction.route(serverRequest))
            .verifyComplete()
    }

    @Test
    fun `matched GET passes path variables and query params to the handler`() {
        val captured = AtomicReference<DynamicRequest>()
        publish(listOf(
            RestEndpointDefinition(HttpMethod.GET, "/ghosts/{id}") { request ->
                captured.set(request)
                DynamicResponse(status = 201, headers = mapOf("X-Ghost" to "boo"), body = mapOf("id" to "7"))
            }
        ))

        val response = handle(MockServerHttpRequest.get("/ghosts/7?name=casper").header("X-Trace", "abc").build())

        StepVerifier.create(response)
            .assertNext { resp ->
                assertEquals(201, resp.statusCode().value())
                assertEquals("boo", resp.headers().getFirst("X-Ghost"))
                assertEquals(MediaType.APPLICATION_JSON, resp.headers().contentType)
            }
            .verifyComplete()

        val request = captured.get()
        assertEquals(mapOf("id" to "7"), request.pathVariables)
        assertEquals(listOf("casper"), request.queryParams["name"])
        assertEquals(listOf("abc"), request.headers.entries.first { it.key.equals("X-Trace", ignoreCase = true) }.value)
        assertNull(request.body)
    }

    @Test
    fun `matched POST passes the body and returns a string body`() {
        val captured = AtomicReference<DynamicRequest>()
        publish(listOf(
            RestEndpointDefinition(HttpMethod.POST, "/ghosts") { request ->
                captured.set(request)
                DynamicResponse(body = "{\"ok\":true}")
            }
        ))

        val response = handle(MockServerHttpRequest.post("/ghosts").body("{\"name\":\"casper\"}"))

        StepVerifier.create(response)
            .assertNext { resp ->
                assertEquals(200, resp.statusCode().value())
                assertEquals(MediaType.APPLICATION_JSON, resp.headers().contentType)
            }
            .verifyComplete()

        val request = captured.get()
        assertEquals("{\"name\":\"casper\"}", request.body)
        assertEquals(emptyMap<String, String>(), request.pathVariables)
    }

    @Test
    fun `matched request with no response body returns status only`() {
        publish(listOf(
            RestEndpointDefinition(HttpMethod.DELETE, "/ghosts/{id}") { _ ->
                DynamicResponse(status = 204)
            }
        ))

        val response = handle(MockServerHttpRequest.delete("/ghosts/7").build())

        StepVerifier.create(response)
            .assertNext { resp ->
                assertEquals(204, resp.statusCode().value())
                assertNull(resp.headers().contentType)
            }
            .verifyComplete()
    }

    private fun handle(request: MockServerHttpRequest): Mono<ServerResponse> {
        // The request body is read through codecs, so the default readers are needed here.
        val readers = HandlerStrategies.withDefaults().messageReaders()
        val serverRequest = ServerRequest.create(MockServerWebExchange.from(request), readers)
        return routerManager.dynamicRouterFunction()
            .route(serverRequest)
            .flatMap { handler -> handler.handle(serverRequest) }
    }

    @Test
    fun `a mock never answers under the reserved Spektr path`() {
        publish(
            listOf("/{area}/admin/endpoints/reload", "/_spektr/admin/endpoints/reload").map { path ->
                RestEndpointDefinition(HttpMethod.POST, path) { _ -> DynamicResponse(body = "mock") }
            }
        )

        val request = MockServerHttpRequest.post("/_spektr/admin/endpoints/reload").build()
        val serverRequest = ServerRequest.create(MockServerWebExchange.from(request), emptyList())

        StepVerifier.create(routerManager.dynamicRouterFunction().route(serverRequest))
            .verifyComplete()
    }
}
