package org.khorum.spektr.logging

import org.junit.jupiter.api.Test
import org.khorum.oss.spektr.config.SpektrProperties.PayloadLoggingProperties
import org.khorum.oss.spektr.logging.PayloadRedactor
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PayloadRedactorTest {

    private val redactor = PayloadRedactor(PayloadLoggingProperties.DEFAULT_REDACT_KEYS, 200)

    @Test
    fun `JSON values of sensitive keys are redacted`() {
        val body = """{"user":"casper","password":"boo123","nested":{"Token": 42}}"""

        val redacted = redactor.body(body)

        assertEquals("""{"user":"casper","password":"[REDACTED]","nested":{"Token": "[REDACTED]"}}""", redacted)
    }

    @Test
    fun `XML values of sensitive keys are redacted`() {
        val body = "<login><gh:password>boo123</gh:password><name>casper</name></login>"

        assertEquals("<login><gh:password>[REDACTED]</gh:password><name>casper</name></login>", redactor.body(body))
    }

    @Test
    fun `form values of sensitive keys are redacted`() {
        assertEquals("user=casper&api_key=[REDACTED]", redactor.body("user=casper&api_key=abc"))
    }

    @Test
    fun `query values and credential headers are redacted`() {
        val query = redactor.query(mapOf("token" to listOf("abc"), "page" to listOf("2")))
        val headers = redactor.headers(mapOf("Authorization" to listOf("Bearer x"), "Accept" to listOf("*/*")))

        assertEquals(listOf("[REDACTED]"), query["token"])
        assertEquals(listOf("2"), query["page"])
        assertEquals(listOf("[REDACTED]"), headers["Authorization"])
        assertEquals(listOf("*/*"), headers["Accept"])
    }

    @Test
    fun `long bodies are cut and empty bodies named`() {
        val long = redactor.body("x".repeat(250))

        assertTrue(long.startsWith("x".repeat(200)))
        assertTrue(long.endsWith("(50 more chars)"))
        assertEquals("<empty>", redactor.body(null))
        assertFalse(PayloadRedactor(emptyList(), 10).body("password=secret").contains("[REDACTED]"))
    }
}
