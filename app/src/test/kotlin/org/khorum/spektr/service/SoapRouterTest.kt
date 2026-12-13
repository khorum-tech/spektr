package org.khorum.spektr.service

import org.junit.jupiter.api.Test
import org.khorum.oss.spektr.dsl.soap.SoapEndpointDefinition
import org.khorum.oss.spektr.dsl.soap.SoapRequest
import org.khorum.oss.spektr.dsl.soap.SoapResponse
import org.khorum.oss.spektr.service.EndpointCatalog
import org.khorum.oss.spektr.service.EndpointGeneration
import org.khorum.oss.spektr.service.SoapRoute
import org.khorum.oss.spektr.service.SoapRouter
import org.khorum.spektr.support.request
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SoapRouterTest {

    private val catalog = EndpointCatalog()
    private var generationId = 0L
    private val router = SoapRouter(catalog)
    private val captured = AtomicReference<SoapRequest>()

    private fun publish(vararg endpoints: SoapEndpointDefinition) {
        catalog.publish(EndpointGeneration(++generationId, emptyList(), endpoints.map(::SoapRoute)))
    }

    private fun testEndpoint(path: String = "/ws/test", body: String = "<TestResponse>OK</TestResponse>") =
        SoapEndpointDefinition(path, "TestAction") { request ->
            captured.set(request)
            SoapResponse(body = body)
        }

    private fun soap(path: String = "/ws/test", action: String? = "\"TestAction\"", type: String? = "text/xml") =
        request(
            "POST", path,
            buildMap {
                action?.let { put("SOAPAction", it) }
                type?.let { put("Content-Type", it) }
            },
            "<Envelope/>"
        )

    @Test
    fun `SOAP request with matching action is wrapped in a SOAP 1_1 envelope`() {
        publish(testEndpoint())

        val req = soap()
        val response = assertNotNull(router.handle(req))

        assertEquals(200, response.status)
        assertEquals("text/xml;charset=UTF-8", response.header("Content-Type"))
        val body = response.body!!.decodeToString()
        assertTrue(body.contains("http://schemas.xmlsoap.org/soap/envelope/"))
        assertTrue(body.contains("<TestResponse>OK</TestResponse>"))
        assertEquals("TestAction", captured.get().soapAction)
        assertEquals("<Envelope/>", captured.get().body)
        assertEquals("POST /ws/test SOAPAction=TestAction", req.route)
    }

    @Test
    fun `non-SOAP request is not handled`() {
        publish(testEndpoint())

        assertNull(router.handle(soap(action = null, type = "application/json")))
    }

    @Test
    fun `wrong action, wrong path and an empty catalog are not handled`() {
        publish(testEndpoint())
        assertNull(router.handle(soap(action = "\"WrongAction\"")))
        assertNull(router.handle(soap(path = "/ws/other")))

        publish()
        assertNull(router.handle(soap()))
    }

    @Test
    fun `SOAP action without quotes is matched`() {
        publish(testEndpoint())

        assertNotNull(router.handle(soap(action = "TestAction")))
    }

    @Test
    fun `a SOAPAction header alone marks a request as SOAP`() {
        publish(testEndpoint())

        assertNotNull(router.handle(soap(type = null)))
    }

    @Test
    fun `SOAP 1_2 takes the action from the content type and answers in a 1_2 envelope`() {
        publish(testEndpoint())

        val response = assertNotNull(router.handle(soap(action = null, type = "application/soap+xml; action=\"TestAction\"")))

        assertEquals("application/soap+xml;charset=UTF-8", response.header("Content-Type"))
        assertTrue(response.body!!.decodeToString().contains("http://www.w3.org/2003/05/soap-envelope"))
    }

    @Test
    fun `a handler body that already is an envelope is not wrapped again`() {
        val envelope = """<?xml version="1.0"?><soap:Envelope xmlns:soap="x"><soap:Body/></soap:Envelope>"""
        publish(testEndpoint(body = envelope))

        val response = assertNotNull(router.handle(soap()))

        assertEquals(envelope, response.body!!.decodeToString())
    }

    @Test
    fun `a SOAP mock never answers under the reserved Spektr path`() {
        publish(testEndpoint(path = "/_spektr/admin/endpoints/reload"))

        assertNull(router.handle(soap(path = "/_spektr/admin/endpoints/reload")))
    }
}
