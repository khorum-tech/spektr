package org.khorum.oss.spektr.service

import org.khorum.oss.spektr.admin.AdminPaths
import org.khorum.oss.spektr.dsl.rest.DynamicRequest
import org.khorum.oss.spektr.dsl.rest.DynamicResponse
import org.khorum.oss.spektr.dsl.rest.RestEndpointDefinition
import org.khorum.oss.spektr.logging.PayloadLogger
import org.khorum.oss.spektr.logging.RequestLoggingFilter
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.http.MediaType
import org.springframework.http.server.PathContainer
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.server.HandlerFunction
import org.springframework.web.reactive.function.server.RouterFunction
import org.springframework.web.reactive.function.server.ServerRequest
import org.springframework.web.reactive.function.server.ServerResponse
import org.springframework.web.reactive.function.server.bodyToMono
import org.springframework.web.util.pattern.PathPatternParser
import reactor.core.publisher.Mono
import tools.jackson.databind.ObjectMapper

@Component
@ConditionalOnProperty(name = ["spektr.rest.enabled"], havingValue = "true", matchIfMissing = true)
class DynamicRouterManager(
    private val objectMapper: ObjectMapper,
    private val catalog: EndpointCatalog,
    private val payloadLogger: PayloadLogger = PayloadLogger()
) {

    // Single catch-all route that dispatches to the endpoints of the current generation.
    @Bean
    fun dynamicRouterFunction(): RouterFunction<ServerResponse> {
        return RouterFunction { request ->
            // Spektr's own paths never reach a mock, whatever pattern the mock declares.
            if (AdminPaths.isReserved(request.path())) return@RouterFunction Mono.empty()
            val generation = catalog.acquire()
            val matched = generation.rest.find { endpoint ->
                endpoint.method.name == request.method().name() && pathMatches(endpoint.path, request.path())
            }

            if (matched == null) {
                generation.release()
                Mono.empty()
            } else {
                val route = "${matched.method} ${matched.path}"
                request.attributes()[RequestLoggingFilter.ROUTE_ATTRIBUTE] = route
                Mono.just(HandlerFunction { req ->
                    handleMatchedRequest(req, matched, route).doFinally { generation.release() }
                })
            }
        }
    }

    private fun handleMatchedRequest(
        req: ServerRequest,
        endpoint: RestEndpointDefinition,
        route: String
    ): Mono<ServerResponse> {
        return req.bodyToMono<String>()
            .defaultIfEmpty("")
            .flatMap { body ->
                val dynamicReq = toDynamicRequest(req, endpoint.path, body.ifEmpty { null })
                val correlationId = req.attribute(RequestLoggingFilter.CORRELATION_ID_ATTRIBUTE).orElse(null)?.toString()
                payloadLogger.request(
                    route, correlationId, req.path(), dynamicReq.queryParams, dynamicReq.headers, dynamicReq.body
                )

                val dynamicResp = endpoint.handler.handle(dynamicReq)
                val responseBody = responseBody(dynamicResp.body)
                payloadLogger.response(route, correlationId, dynamicResp.status, responseBody)

                buildServerResponse(dynamicResp, responseBody)
            }
    }

    private fun responseBody(body: Any?): String? = when (body) {
        null -> null
        is String -> body
        else -> objectMapper.writeValueAsString(body)
    }

    private fun buildServerResponse(resp: DynamicResponse, body: String?): Mono<ServerResponse> {
        val builder = ServerResponse.status(resp.status)
        resp.headers.forEach { (k, v) -> builder.header(k, v) }
        return if (body == null) builder.build() else builder.contentType(MediaType.APPLICATION_JSON).bodyValue(body)
    }

    private fun pathMatches(pattern: String, actual: String): Boolean {
        val pathPattern = PathPatternParser().parse(pattern)
        return pathPattern.matches(PathContainer.parsePath(actual))
    }

    private fun toDynamicRequest(req: ServerRequest, pattern: String, body: String? = null): DynamicRequest {
        val pathPattern = PathPatternParser().parse(pattern)
        val pathContainer = PathContainer.parsePath(req.path())
        val pathVars: Map<String, String>? = pathPattern.matchAndExtract(pathContainer)?.uriVariables

        val headers = req.headers()
            .asHttpHeaders()
            .headerSet()
            .associate { entry -> entry.key to entry.value }

        return DynamicRequest(
            headers = headers,
            pathVariables = pathVars ?: emptyMap(),
            queryParams = req.queryParams().toMap(),
            body = body?.ifEmpty { null }
        )
    }
}