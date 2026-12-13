package org.khorum.oss.spektr.service

import org.khorum.oss.spektr.admin.AdminPaths
import org.khorum.oss.spektr.dsl.soap.SoapRequest
import org.khorum.oss.spektr.dsl.soap.SoapResponse
import org.khorum.oss.spektr.http.SpektrRequest
import org.khorum.oss.spektr.http.SpektrResponse
import org.khorum.oss.spektr.logging.PayloadLogger
import org.khorum.oss.spektr.server.Route
import java.nio.charset.StandardCharsets

/**
 * Serves the SOAP endpoints of the current generation.
 *
 * A request is SOAP when it is `text/xml` or `application/soap+xml`, or has a `SOAPAction` header. It
 * matches an endpoint on path and action: the `SOAPAction` header for SOAP 1.1, or the `action`
 * parameter of an `application/soap+xml` content type for SOAP 1.2. A handler's body is wrapped in an
 * envelope of the request's SOAP version unless it already is one. Requests no endpoint matches go on
 * to the REST routes.
 */
class SoapRouter(
    private val catalog: EndpointCatalog,
    private val payloadLogger: PayloadLogger = PayloadLogger(),
    private val maxBodyBytes: Long = MockBodies.MAX_BODY_BYTES
) : Route {

    override fun handle(request: SpektrRequest): SpektrResponse? {
        if (!isSoapRequest(request) || AdminPaths.isReserved(request.path)) return null
        val version = SoapVersion.of(request)
        val action = soapAction(request)
        val generation = catalog.acquire()
        try {
            val matched = generation.soap.firstOrNull { route ->
                route.definition.soapAction == action && route.pattern.matches(request.segments)
            } ?: return null
            request.route = matched.label

            val soapRequest = SoapRequest(
                headers = request.headers,
                soapAction = action,
                body = request.bodyAsString(maxBodyBytes).ifEmpty { null }
            )
            payloadLogger.request(
                matched.label, request.correlationId, request.path, emptyMap(), soapRequest.headers, soapRequest.body
            )
            val response = matched.definition.handler.handle(soapRequest)
            payloadLogger.response(matched.label, request.correlationId, response.status, response.body)
            return toResponse(response, version)
        } finally {
            generation.release()
        }
    }

    private fun toResponse(response: SoapResponse, version: SoapVersion): SpektrResponse {
        val body = response.body.orEmpty()
        val envelope = if (ENVELOPE_START.containsMatchIn(body)) body else version.wrap(body)
        val headers = response.headers.toList()
        // A Content-Type the handler set wins.
        val withType = if (headers.any { it.first.equals(SpektrRequest.CONTENT_TYPE, ignoreCase = true) }) {
            headers
        } else {
            headers + (SpektrRequest.CONTENT_TYPE to version.contentType)
        }
        return SpektrResponse(response.status, withType, envelope.toByteArray(StandardCharsets.UTF_8))
    }

    /** SOAP 1.1 and 1.2 differ in envelope namespace and content type. */
    internal enum class SoapVersion(private val namespace: String, val contentType: String) {
        V1_1("http://schemas.xmlsoap.org/soap/envelope/", "text/xml;charset=UTF-8"),
        V1_2("http://www.w3.org/2003/05/soap-envelope", "application/soap+xml;charset=UTF-8");

        fun wrap(body: String): String = """<?xml version="1.0" encoding="UTF-8"?>
<SOAP-ENV:Envelope xmlns:SOAP-ENV="$namespace">
  <SOAP-ENV:Header/>
  <SOAP-ENV:Body>
    $body
  </SOAP-ENV:Body>
</SOAP-ENV:Envelope>"""

        companion object {
            fun of(request: SpektrRequest): SoapVersion =
                if (request.contentType?.isA(SOAP_12) == true) V1_2 else V1_1
        }
    }

    companion object {
        const val SOAP_ACTION = "SOAPAction"
        private const val TEXT_XML = "text/xml"
        private const val SOAP_12 = "application/soap+xml"

        /** A body that already starts with an Envelope element, after an optional XML declaration and comments. */
        private val ENVELOPE_START =
            Regex("^\\s*(<\\?xml[^>]*\\?>\\s*)?(<!--.*?-->\\s*)*<([\\w.-]+:)?Envelope[\\s>/]", RegexOption.DOT_MATCHES_ALL)

        internal fun isSoapRequest(request: SpektrRequest): Boolean {
            val type = request.contentType
            return type?.isA(TEXT_XML) == true || type?.isA(SOAP_12) == true || request.header(SOAP_ACTION) != null
        }

        internal fun soapAction(request: SpektrRequest): String =
            (request.header(SOAP_ACTION) ?: request.contentType?.takeIf { it.isA(SOAP_12) }?.parameter("action"))
                ?.trim()?.trim('"')
                ?: ""
    }
}
