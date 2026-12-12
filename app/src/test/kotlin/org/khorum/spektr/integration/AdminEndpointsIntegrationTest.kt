package org.khorum.spektr.integration

import org.junit.jupiter.api.Test
import org.khorum.oss.spektr.SpektrApplication
import org.khorum.spektr.support.TestJars
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient
import org.springframework.core.io.ByteArrayResource
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.MediaType
import org.springframework.http.client.MultipartBodyBuilder
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.web.reactive.function.BodyInserters
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Admin endpoints with admin enabled: the token is required, bad uploads are rejected, good ones load. */
@SpringBootTest(
    classes = [SpektrApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "spektr.admin.enabled=true",
        "spektr.admin.token=$TOKEN",
        "spektr.admin.max-upload-size=20MB",
        "spring.webflux.multipart.max-disk-usage-per-part=20MB"
    ]
)
@AutoConfigureWebTestClient
class AdminEndpointsIntegrationTest {

    @Autowired
    private lateinit var webTestClient: WebTestClient

    @Test
    fun `reload without a token is rejected`() {
        webTestClient.post()
            .uri("/_spektr/admin/endpoints/reload")
            .exchange()
            .expectStatus().isUnauthorized
            .expectHeader().valueEquals("WWW-Authenticate", "Bearer realm=\"spektr-admin\"")
    }

    @Test
    fun `reload with a wrong token is rejected`() {
        webTestClient.post()
            .uri("/_spektr/admin/endpoints/reload")
            .header("Authorization", "Bearer not-the-admin-token")
            .exchange()
            .expectStatus().isUnauthorized
    }

    @Test
    fun `upload without a token is rejected and nothing is stored`() {
        val before = storedJars().size
        webTestClient.post()
            .uri("/_spektr/admin/endpoints/upload")
            .contentType(MediaType.MULTIPART_FORM_DATA)
            .body(BodyInserters.fromMultipartData(jarPart(FileSystemResource(TestJars.exampleJar))))
            .exchange()
            .expectStatus().isUnauthorized

        assertEquals(before, storedJars().size)
    }

    @Test
    fun `reload with the token returns REST and SOAP counts`() {
        webTestClient.post()
            .uri("/_spektr/admin/endpoints/reload")
            .header("Authorization", "Bearer $TOKEN")
            .exchange()
            .expectStatus().isOk
            .expectBody()
            .jsonPath("$.endpointsLoaded").isNumber
            .jsonPath("$.soapEndpointsLoaded").isNumber
            .jsonPath("$.jarsProcessed").isNumber
            .jsonPath("$.reloadTimeMs").isNumber
            .jsonPath("$.generation").isNumber
    }

    @Test
    fun `upload of a file that is not a JAR is rejected and not kept`() {
        val notAJar = object : ByteArrayResource("plain text".toByteArray()) {
            override fun getFilename() = "../../escape.jar"
        }
        val before = storedJars().size

        upload(notAJar)
            .expectStatus().isEqualTo(UNPROCESSABLE)
            .expectBody().jsonPath("$.error").isEqualTo("The file is not a valid JAR")

        assertEquals(before, storedJars().size)
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `upload of a JAR without endpoint modules is rejected`() {
        val jar = TestJars.jarWithoutServiceEntry(Files.createTempFile("plain", ".jar"))
        val before = storedJars().size

        upload(FileSystemResource(jar)).expectStatus().isEqualTo(UNPROCESSABLE)

        assertEquals(before, storedJars().size)
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `upload of a valid JAR is stored under a server name and loaded`() {
        val changed = TestJars.copyWithExtraEntry(TestJars.exampleJar, Files.createTempFile("changed", ".jar"), "valid")
        val named = object : FileSystemResource(changed) {
            override fun getFilename() = "../../escape.jar"
        }
        val before = storedJars().size

        upload(named)
            .expectStatus().isOk
            .expectBody()
            .jsonPath("$.endpointsLoaded").value<Int> { assertTrue(it > 0) }
            .jsonPath("$.jarsProcessed").value<Int> { assertTrue(it > 1) }

        val stored = storedJars()
        assertEquals(before + 1, stored.size)
        assertTrue(stored.all { it.name.startsWith("endpoints-") && it.name.endsWith(".jar") })
        assertTrue(Files.notExists(adminDir.parent.resolve("escape.jar")))
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `uploading a JAR that is already loaded stores nothing new`() {
        val before = storedJars().size

        upload(FileSystemResource(TestJars.exampleJar))
            .expectStatus().isOk
            .expectBody().jsonPath("$.alreadyLoaded").isEqualTo(true)

        assertEquals(before, storedJars().size)
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `uploading the same new JAR twice stores it once`() {
        val jar = TestJars.copyWithExtraEntry(TestJars.exampleJar, Files.createTempFile("twice", ".jar"), "twice")
        val before = storedJars().size

        upload(FileSystemResource(jar))
            .expectStatus().isOk
            .expectBody().jsonPath("$.alreadyLoaded").isEqualTo(false)
        upload(FileSystemResource(jar))
            .expectStatus().isOk
            .expectBody().jsonPath("$.alreadyLoaded").isEqualTo(true)

        assertEquals(before + 1, storedJars().size)
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `the old admin path is not an admin route`() {
        webTestClient.post()
            .uri("/admin/endpoints/reload")
            .header("Authorization", "Bearer $TOKEN")
            .exchange()
            .expectStatus().isNotFound
    }

    private fun upload(resource: Resource) = webTestClient.post()
        .uri("/_spektr/admin/endpoints/upload")
        .header("Authorization", "Bearer $TOKEN")
        .contentType(MediaType.MULTIPART_FORM_DATA)
        .body(BodyInserters.fromMultipartData(jarPart(resource)))
        .exchange()

    private fun jarPart(resource: Resource) = MultipartBodyBuilder().apply { part("jar", resource) }.build()

    private fun storedJars(): List<Path> = adminDir.resolve("jars").listDirectoryEntries()

    private fun stagedFiles(): List<Path> = adminDir.resolve("staging").listDirectoryEntries()

    companion object {
        private const val UNPROCESSABLE = 422
        private val adminDir: Path = Files.createTempDirectory("spektr-admin-test")

        @JvmStatic
        @DynamicPropertySource
        fun adminProperties(registry: DynamicPropertyRegistry) {
            registry.add("spektr.admin.dir") { adminDir.toString() }
        }
    }
}

private const val TOKEN = "test-admin-token-0123456789"
