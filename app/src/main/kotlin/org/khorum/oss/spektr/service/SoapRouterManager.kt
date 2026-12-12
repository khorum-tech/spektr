package org.khorum.oss.spektr.service

import org.khorum.oss.spektr.admin.AdminPaths
import org.khorum.oss.spektr.dsl.soap.SoapEndpointDefinition
import org.khorum.oss.spektr.dsl.soap.SoapRequest
import org.khorum.oss.spektr.dsl.soap.SoapResponse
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
import org.springframework.web.util.pattern.PathPatternParser
import reactor.core.publisher.Mono

@Component
@ConditionalOnProperty(name = ["spektr.soap.enabled"], havingValue = "true", matchIfMissing = true)
class SoapRouterManager(
    private val catalog: EndpointCatalog,
    private val payloadLogger: PayloadLogger = PayloadLogger()
) {

    companion object {
        val TEXT_XML: MediaType = MediaType.parseMediaType("text/xml;charset=UTF-8")
    }

    @Bean
    fun soapRouterFunction(): RouterFunction<ServerResponse> {
        return RouterFunction { request ->
            if (!isSoapRequest(request) || AdminPaths.isReserved(request.path())) return@RouterFunction Mono.empty()

            val soapAction = extractSoapAction(request)
            val generation = catalog.acquire()
            val matched = generation.soap.find { endpoint ->
                pathMatches(endpoint.path, request.path()) && endpoint.soapAction == soapAction
            }

            if (matched == null) {
                generation.release()
                Mono.empty()
            } else {
                val route = "POST ${matched.path} SOAPAction=${matched.soapAction}"
                request.attributes()[RequestLoggingFilter.ROUTE_ATTRIBUTE] = route
                Mono.just(HandlerFunction { req ->
                    handleMatchedRequest(req, matched, soapAction, route).doFinally { generation.release() }
                })
            }
        }
    }

    private fun handleMatchedRequest(
        req: ServerRequest,
        endpoint: SoapEndpointDefinition,
        soapAction: String,
        route: String
    ): Mono<ServerResponse> {
        return req.bodyToMono(String::class.java)
            .defaultIfEmpty("")
            .flatMap { body ->
                val soapReq = toSoapRequest(req, soapAction, body)
                val correlationId = req.attribute(RequestLoggingFilter.CORRELATION_ID_ATTRIBUTE).orElse(null)?.toString()
                payloadLogger.request(route, correlationId, req.path(), emptyMap(), soapReq.headers, soapReq.body)

                val soapResp = endpoint.handler.handle(soapReq)
                payloadLogger.response(route, correlationId, soapResp.status, soapResp.body)
                buildSoapResponse(soapResp)
            }
    }

    private fun isSoapRequest(request: ServerRequest): Boolean {
        val contentType = request.headers().contentType().orElse(null)
        val hasSoapContentType = contentType != null && (
            contentType.isCompatibleWith(MediaType.TEXT_XML) ||
                contentType.isCompatibleWith(MediaType.parseMediaType("application/soap+xml"))
            )
        val hasSoapAction = request.headers().firstHeader("SOAPAction") != null
        return hasSoapContentType || hasSoapAction
    }

    private fun extractSoapAction(request: ServerRequest): String {
        return request.headers().firstHeader("SOAPAction")
            ?.trim('"')
            ?: ""
    }

    private fun buildSoapResponse(resp: SoapResponse): Mono<ServerResponse> {
        val builder = ServerResponse.status(resp.status)
        resp.headers.forEach { (k, v) -> builder.header(k, v) }
        return when (val body = resp.body) {
            null -> builder.contentType(TEXT_XML).bodyValue(wrapInEnvelope(""))
            else -> builder.contentType(TEXT_XML).bodyValue(wrapInEnvelope(body))
        }
    }

    private fun wrapInEnvelope(body: String): String {
        return """<?xml version="1.0" encoding="UTF-8"?>
<SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">
  <SOAP-ENV:Header/>
  <SOAP-ENV:Body>
    $body
  </SOAP-ENV:Body>
</SOAP-ENV:Envelope>"""
    }

    private fun pathMatches(pattern: String, actual: String): Boolean {
        val pathPattern = PathPatternParser().parse(pattern)
        return pathPattern.matches(PathContainer.parsePath(actual))
    }

    private fun toSoapRequest(req: ServerRequest, soapAction: String, body: String): SoapRequest {
        val headers = req.headers()
            .asHttpHeaders()
            .headerSet()
            .associate { entry -> entry.key to entry.value }

        return SoapRequest(
            headers = headers,
            soapAction = soapAction,
            body = body.ifEmpty { null }
        )
    }
}
