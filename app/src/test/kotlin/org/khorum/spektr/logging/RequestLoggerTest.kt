package org.khorum.spektr.logging

import org.junit.jupiter.api.Test
import org.khorum.oss.spektr.logging.RequestLogger
import org.khorum.spektr.support.request
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class RequestLoggerTest {

    private val logger = RequestLogger()

    @Test
    fun `a plain correlation id from the request is kept`() {
        val req = request("GET", "/houses/1", mapOf(RequestLogger.CORRELATION_ID_HEADER to "abc-123"))

        assertEquals("abc-123", logger.correlationId(req))
    }

    @Test
    fun `an unsafe or missing correlation id is replaced`() {
        val unsafe = logger.correlationId(request("GET", "/", mapOf(RequestLogger.CORRELATION_ID_HEADER to "bad id\nlog")))
        val missing = logger.correlationId(request("GET", "/"))

        assertNotEquals("bad id\nlog", unsafe)
        assertEquals(36, unsafe.length)
        assertEquals(36, missing.length)
    }

    @Test
    fun `logging works for matched, unmatched and health requests`() {
        val matched = request("GET", "/houses/1").apply { route = "GET /houses/{id}" }
        val health = request("GET", "/actuator/health").apply { route = "/actuator/health" }

        logger.log(matched, 200, System.nanoTime())
        logger.log(request("GET", "/nothing"), 404, System.nanoTime())
        logger.log(health, 200, System.nanoTime())
    }
}
