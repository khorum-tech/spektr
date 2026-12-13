package org.khorum.spektr.integration

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.khorum.oss.spektr.config.DataSize
import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.spektr.support.MultipartBody
import org.khorum.spektr.support.TestJars
import org.khorum.spektr.support.TestServer
import org.khorum.spektr.support.TestServer.Companion.json
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Admin endpoints with admin enabled: the token is required, bad uploads are rejected, good ones load. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminEndpointsIntegrationTest {

    private val adminDir: Path = Files.createTempDirectory("spektr-admin-test")
    private val server = TestServer(
        SpektrProperties(
            admin = SpektrProperties.AdminProperties(
                enabled = true,
                token = TOKEN,
                dir = adminDir.toString(),
                maxUploadSize = DataSize.ofMegabytes(UPLOAD_LIMIT_MB)
            )
        )
    )

    @AfterAll
    fun stop() = server.close()

    @Test
    fun `reload without a token is rejected`() {
        val response = server.post(RELOAD)

        assertEquals(401, response.statusCode())
        assertEquals("Bearer realm=\"spektr-admin\"", response.headers().firstValue("WWW-Authenticate").get())
    }

    @Test
    fun `reload with a wrong token is rejected`() {
        assertEquals(401, server.post(RELOAD, "", "Authorization" to "Bearer not-the-admin-token").statusCode())
    }

    @Test
    fun `an unknown admin path without a token is rejected, not found with one`() {
        assertEquals(401, server.get("/_spektr/admin/anything").statusCode())
        assertEquals(404, server.get("/_spektr/admin/anything", "Authorization" to "Bearer $TOKEN").statusCode())
    }

    @Test
    fun `reload with GET is not allowed`() {
        val response = server.get(RELOAD, "Authorization" to "Bearer $TOKEN")

        assertEquals(405, response.statusCode())
        assertEquals("POST", response.headers().firstValue("Allow").get())
    }

    @Test
    fun `upload without a token is rejected and nothing is stored`() {
        val before = storedJars().size

        val response = upload(Files.readAllBytes(TestJars.exampleJar), token = null)

        assertEquals(401, response.statusCode())
        assertEquals(before, storedJars().size)
    }

    @Test
    fun `an upload with a wrong token is read through, so the connection stays open for the 401`() {
        val response = upload(Files.readAllBytes(TestJars.exampleJar), token = "not-the-token-at-all")

        assertEquals(401, response.statusCode())
        assertTrue(response.headers().allValues("Connection").none { it.equals("close", ignoreCase = true) })
    }

    @Test
    fun `reload with the token returns REST and SOAP counts`() {
        val response = server.post(RELOAD, "", "Authorization" to "Bearer $TOKEN")

        assertEquals(200, response.statusCode())
        val body = json(response.body())
        listOf("endpointsLoaded", "soapEndpointsLoaded", "jarsProcessed", "reloadTimeMs", "generation").forEach {
            assertTrue(body[it].isNumber, it)
        }
    }

    @Test
    fun `upload of a file that is not a JAR is rejected and not kept`() {
        val before = storedJars().size

        val response = upload("plain text".toByteArray(), fileName = "../../escape.jar")

        assertEquals(UNPROCESSABLE, response.statusCode())
        assertEquals("The file is not a valid JAR", json(response.body())["error"].asString())
        assertEquals(before, storedJars().size)
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `upload of a JAR without endpoint modules is rejected`() {
        val jar = TestJars.jarWithoutServiceEntry(Files.createTempFile("plain", ".jar"))
        val before = storedJars().size

        assertEquals(UNPROCESSABLE, upload(Files.readAllBytes(jar)).statusCode())

        assertEquals(before, storedJars().size)
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `upload without a jar part is a bad request`() {
        val body = MultipartBody.of("other", "x.jar", "x".toByteArray())

        val response = send(body, MultipartBody.CONTENT_TYPE, TOKEN)

        assertEquals(400, response.statusCode())
        assertTrue(json(response.body())["error"].asString().isNotEmpty())
    }

    @Test
    fun `upload that is not multipart is a bad request`() {
        assertEquals(400, send("{}".toByteArray(), "application/json", TOKEN).statusCode())
    }

    @Test
    fun `upload over the size limit is refused and nothing is kept`() {
        val before = storedJars().size
        val tooBig = ByteArray((UPLOAD_LIMIT_MB * MEGABYTE + MEGABYTE).toInt())

        val response = upload(tooBig)

        assertEquals(413, response.statusCode())
        assertEquals(before, storedJars().size)
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `upload of a valid JAR is stored under a server name and loaded`() {
        val changed = TestJars.copyWithExtraEntry(TestJars.exampleJar, Files.createTempFile("changed", ".jar"), "valid")
        val before = storedJars().size

        val response = upload(Files.readAllBytes(changed), fileName = "../../escape.jar")

        assertEquals(200, response.statusCode())
        val body = json(response.body())
        assertTrue(body["endpointsLoaded"].asInt() > 0)
        assertTrue(body["jarsProcessed"].asInt() > 1)
        val stored = storedJars()
        assertEquals(before + 1, stored.size)
        assertTrue(stored.all { it.name.startsWith("endpoints-") && it.name.endsWith(".jar") })
        assertTrue(Files.notExists(adminDir.parent.resolve("escape.jar")))
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `uploading a JAR that is already loaded stores nothing new`() {
        val before = storedJars().size

        val response = upload(Files.readAllBytes(TestJars.exampleJar))

        assertEquals(200, response.statusCode())
        assertEquals(true, json(response.body())["alreadyLoaded"].asBoolean())
        assertEquals(before, storedJars().size)
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `uploading the same new JAR twice stores it once`() {
        val jar = Files.readAllBytes(
            TestJars.copyWithExtraEntry(TestJars.exampleJar, Files.createTempFile("twice", ".jar"), "twice")
        )
        val before = storedJars().size

        assertEquals(false, json(upload(jar).body())["alreadyLoaded"].asBoolean())
        assertEquals(true, json(upload(jar).body())["alreadyLoaded"].asBoolean())

        assertEquals(before + 1, storedJars().size)
        assertTrue(stagedFiles().isEmpty())
    }

    @Test
    fun `the old admin path is not an admin route`() {
        assertEquals(404, server.post("/admin/endpoints/reload", "", "Authorization" to "Bearer $TOKEN").statusCode())
    }

    private fun upload(content: ByteArray, fileName: String = "endpoints.jar", token: String? = TOKEN) =
        send(MultipartBody.of("jar", fileName, content), MultipartBody.CONTENT_TYPE, token)

    private fun send(body: ByteArray, contentType: String, token: String?): HttpResponse<String> =
        server.send(
            HttpRequest.newBuilder(server.uri(UPLOAD))
                .header("Content-Type", contentType)
                .apply { token?.let { header("Authorization", "Bearer $it") } }
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
        )

    private fun storedJars(): List<Path> = adminDir.resolve("jars").listDirectoryEntries()

    private fun stagedFiles(): List<Path> = adminDir.resolve("staging").listDirectoryEntries()

    companion object {
        private const val TOKEN = "test-admin-token-0123456789"
        private const val RELOAD = "/_spektr/admin/endpoints/reload"
        private const val UPLOAD = "/_spektr/admin/endpoints/upload"
        private const val UNPROCESSABLE = 422
        private const val UPLOAD_LIMIT_MB = 20L
        private const val MEGABYTE = 1024L * 1024
    }
}
