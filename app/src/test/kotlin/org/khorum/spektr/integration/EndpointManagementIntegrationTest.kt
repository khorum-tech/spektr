package org.khorum.spektr.integration

import org.junit.jupiter.api.Test
import org.khorum.oss.spektr.SpektrApplication
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.reactive.server.WebTestClient

/** The admin endpoints are off unless spektr.admin.enabled is set. */
@SpringBootTest(classes = [SpektrApplication::class], webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class EndpointManagementIntegrationTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Test
    fun `reload is not served when admin is disabled`() {
        webTestClient.post()
            .uri("/_spektr/admin/endpoints/reload")
            .exchange()
            .expectStatus().isNotFound
    }

    @Test
    fun `upload is not served when admin is disabled`() {
        webTestClient.post()
            .uri("/_spektr/admin/endpoints/upload")
            .exchange()
            .expectStatus().isNotFound
    }
}
