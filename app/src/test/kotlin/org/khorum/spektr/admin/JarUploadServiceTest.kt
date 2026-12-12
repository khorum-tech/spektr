package org.khorum.spektr.admin

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.khorum.oss.spektr.admin.JarUploadService
import org.khorum.oss.spektr.admin.UploadTooLargeException
import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.service.EndpointCatalog
import org.khorum.oss.spektr.service.InvalidEndpointJarException
import org.khorum.oss.spektr.service.JarEndpointLoader
import org.khorum.spektr.support.TestJars
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DefaultDataBufferFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.codec.multipart.FilePart
import org.springframework.util.unit.DataSize
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.test.StepVerifier
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JarUploadServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private class FakeFilePart(private val filename: String, private val bytes: ByteArray) : FilePart {
        override fun name() = "jar"
        override fun filename() = filename
        override fun headers() = HttpHeaders()
        override fun transferTo(dest: Path): Mono<Void> = Mono.fromRunnable { Files.write(dest, bytes) }
        override fun content(): Flux<DataBuffer> =
            Flux.fromIterable(bytes.indices step CHUNK)
                .map { start -> bytes.copyOfRange(start, minOf(start + CHUNK, bytes.size)) }
                .map { DefaultDataBufferFactory.sharedInstance.wrap(it) }
    }

    private fun service(maxUploadSize: DataSize = DataSize.ofMegabytes(20)): Pair<JarUploadService, Path> {
        val adminDir = tempDir.resolve("admin")
        val properties = SpektrProperties(
            admin = SpektrProperties.AdminProperties(enabled = true, dir = adminDir.toString(), maxUploadSize = maxUploadSize)
        )
        val loader = JarEndpointLoader(tempDir.resolve("startup").toString(), EndpointCatalog(), properties)
        return JarUploadService(properties, loader) to adminDir
    }

    @Test
    fun `valid upload is stored under a server name and loaded`() {
        val (service, adminDir) = service()
        val part = FakeFilePart("../../escape.jar", Files.readAllBytes(TestJars.exampleJar))

        StepVerifier.create(service.upload(part))
            .assertNext { result ->
                assertTrue(result.count > 0)
                assertEquals(1, result.jars)
            }
            .verifyComplete()

        val stored = adminDir.resolve("jars").listDirectoryEntries()
        assertEquals(1, stored.size)
        assertTrue(stored.single().name.startsWith("endpoints-"))
        assertTrue(adminDir.resolve("staging").listDirectoryEntries().isEmpty())
    }

    @Test
    fun `uploading the same JAR again stores nothing new`() {
        val (service, adminDir) = service()
        val bytes = Files.readAllBytes(TestJars.exampleJar)

        StepVerifier.create(service.upload(FakeFilePart("first.jar", bytes)))
            .assertNext { assertEquals(false, it.alreadyLoaded) }
            .verifyComplete()
        StepVerifier.create(service.upload(FakeFilePart("second.jar", bytes)))
            .assertNext { result ->
                assertEquals(true, result.alreadyLoaded)
                assertEquals(1, result.jars)
                assertTrue(result.count > 0)
            }
            .verifyComplete()

        assertEquals(1, adminDir.resolve("jars").listDirectoryEntries().size)
        assertTrue(adminDir.resolve("staging").listDirectoryEntries().isEmpty())
    }

    @Test
    fun `upload over the size limit is rejected and the staged file removed`() {
        val (service, adminDir) = service(DataSize.ofBytes(LIMIT))
        val part = FakeFilePart("big.jar", ByteArray(LIMIT.toInt() * 2))

        StepVerifier.create(service.upload(part))
            .expectError(UploadTooLargeException::class.java)
            .verify()

        assertTrue(adminDir.resolve("jars").listDirectoryEntries().isEmpty())
        assertTrue(adminDir.resolve("staging").listDirectoryEntries().isEmpty())
    }

    @Test
    fun `invalid JAR is rejected and the staged file removed`() {
        val (service, adminDir) = service()
        val broken = TestJars.brokenModuleJar(tempDir.resolve("broken.jar"))

        StepVerifier.create(service.upload(FakeFilePart("broken.jar", Files.readAllBytes(broken))))
            .expectError(InvalidEndpointJarException::class.java)
            .verify()

        assertTrue(adminDir.resolve("jars").listDirectoryEntries().isEmpty())
        assertTrue(adminDir.resolve("staging").listDirectoryEntries().isEmpty())
    }

    companion object {
        private const val CHUNK = 64 * 1024
        private const val LIMIT = 1024L
    }
}
