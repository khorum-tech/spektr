package org.khorum.spektr.integration

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.khorum.spektr.support.TestServer
import kotlin.test.assertEquals

/** The admin endpoints are off unless spektr.admin.enabled is set. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EndpointManagementIntegrationTest {

    private val server = TestServer()

    @AfterAll
    fun stop() = server.close()

    @Test
    fun `reload is not served when admin is disabled`() {
        assertEquals(404, server.post("/_spektr/admin/endpoints/reload").statusCode())
    }

    @Test
    fun `upload is not served when admin is disabled`() {
        assertEquals(404, server.post("/_spektr/admin/endpoints/upload").statusCode())
    }
}
