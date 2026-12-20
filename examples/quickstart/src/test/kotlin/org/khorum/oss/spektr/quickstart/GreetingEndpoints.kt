package org.khorum.oss.spektr.quickstart

import org.khorum.oss.spektr.dsl.EndpointModule
import org.khorum.oss.spektr.dsl.rest.RestEndpointRegistry
import org.khorum.oss.spektr.dsl.soap.SoapEndpointRegistry
import org.khorum.oss.spektr.dsl.soap.SoapResponse

class GreetingEndpoints : EndpointModule {
    override fun RestEndpointRegistry.configure() {
        get("/api/hello/{name}") { request ->
            returnBody(mapOf("message" to "Hello, ${request.pathVariables["name"]}!"))
        }
    }

    override fun SoapEndpointRegistry.configureSoap() {
        operation("/ws", "Greet") { request ->
            val name = request.body?.let { NAME.find(it)?.groupValues?.get(1) } ?: "stranger"
            SoapResponse(body = "<greetResponse><message>Hello, $name!</message></greetResponse>")
        }
    }

    private companion object {
        val NAME = Regex("<name>([^<]*)</name>")
    }
}
