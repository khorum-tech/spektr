package org.khorum.spektr.http

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.khorum.oss.spektr.http.PayloadTooLargeException
import org.khorum.spektr.support.request
import kotlin.test.assertEquals

class SpektrRequestTest {

    @Test
    fun `query parameters are form-decoded and repeat`() {
        val request = request("GET", "/houses?name=casper+the&tag=a&tag=b&flag&=skip&city=San%20Jose")

        assertEquals(listOf("casper the"), request.queryParams["name"])
        assertEquals(listOf("a", "b"), request.queryParams["tag"])
        assertEquals(listOf(""), request.queryParams["flag"])
        assertEquals(listOf("San Jose"), request.queryParams["city"])
        assertEquals(setOf("name", "tag", "flag", "city"), request.queryParams.keys)
    }

    @Test
    fun `headers are matched case-insensitively`() {
        val request = request("GET", "/", mapOf("X-Trace" to "abc"))

        assertEquals("abc", request.header("x-trace"))
        assertEquals(listOf("abc"), request.headers["X-TRACE"])
    }

    @Test
    fun `path segments are decoded and a plus stays a plus`() {
        val request = request("GET", "/a/b%20c;x=1/d+e")

        assertEquals(listOf("a", "b c", "d+e"), request.segments)
        assertEquals("/a/b c/d+e", request.path)
    }

    @Test
    fun `the content type is parsed with its parameters`() {
        val request = request("POST", "/ws", mapOf("Content-Type" to "application/soap+xml; charset=utf-8; action=\"Get\""))

        assertEquals("application/soap+xml", request.contentType?.mimeType)
        assertEquals("Get", request.contentType?.parameter("action"))
    }

    @Test
    fun `bodies over the limit are refused`() {
        assertEquals("hello", request("POST", "/", body = "hello").bodyAsString(5))
        assertThrows<PayloadTooLargeException> { request("POST", "/", body = "hello!").bodyAsString(5) }
    }
}
