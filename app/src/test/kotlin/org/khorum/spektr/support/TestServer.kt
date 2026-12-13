package org.khorum.spektr.support

import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.server.SpektrServer
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** A real Spektr server on a free port, serving the example endpoint JARs, and a client for it. */
class TestServer(properties: SpektrProperties = SpektrProperties()) : AutoCloseable {
    val server: SpektrServer = SpektrServer(
        properties.copy(
            endpointJarsDir = TestJars.exampleJarDir.toString(),
            server = SpektrProperties.ServerProperties(port = 0)
        )
    ).start()

    val client: HttpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(5))
        .build()

    fun uri(path: String): URI = URI.create("http://localhost:${server.port}$path")

    fun send(builder: HttpRequest.Builder, client: HttpClient = this.client): HttpResponse<String> =
        client.send(builder.timeout(Duration.ofSeconds(10)).build(), HttpResponse.BodyHandlers.ofString())

    fun get(path: String, vararg headers: Pair<String, String>): HttpResponse<String> =
        send(HttpRequest.newBuilder(uri(path)).GET().apply { headers.forEach { header(it.first, it.second) } })

    fun post(path: String, body: String = "", vararg headers: Pair<String, String>): HttpResponse<String> =
        send(
            HttpRequest.newBuilder(uri(path))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .apply { headers.forEach { header(it.first, it.second) } }
        )

    override fun close() = server.stop()

    companion object {
        private val mapper = JsonMapper.builder().build()

        fun json(body: String): JsonNode = mapper.readTree(body)
    }
}

/** Builds a multipart/form-data body with one file part. */
object MultipartBody {
    const val BOUNDARY = "spektr-test-boundary"
    const val CONTENT_TYPE = "multipart/form-data; boundary=$BOUNDARY"

    fun of(name: String, fileName: String, content: ByteArray): ByteArray {
        val head = "--$BOUNDARY\r\nContent-Disposition: form-data; name=\"$name\"; filename=\"$fileName\"\r\n" +
            "Content-Type: application/java-archive\r\n\r\n"
        val tail = "\r\n--$BOUNDARY--\r\n"
        return head.toByteArray() + content + tail.toByteArray()
    }
}
