package org.khorum.spektr.admin

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.khorum.oss.spektr.admin.JarUploadService
import org.khorum.oss.spektr.admin.UploadTooLargeException
import org.khorum.oss.spektr.config.DataSize
import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.service.EndpointCatalog
import org.khorum.oss.spektr.service.InvalidEndpointJarException
import org.khorum.oss.spektr.service.JarEndpointLoader
import org.khorum.spektr.support.TestJars
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JarUploadServiceTest {

    @TempDir
    lateinit var tempDir: Path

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

        val result = service.upload(ByteArrayInputStream(Files.readAllBytes(TestJars.exampleJar)))

        assertTrue(result.count > 0)
        assertEquals(1, result.jars)
        val stored = adminDir.resolve("jars").listDirectoryEntries()
        assertEquals(1, stored.size)
        assertTrue(stored.single().name.startsWith("endpoints-"))
        assertTrue(adminDir.resolve("staging").listDirectoryEntries().isEmpty())
    }

    @Test
    fun `uploading the same JAR again stores nothing new`() {
        val (service, adminDir) = service()
        val bytes = Files.readAllBytes(TestJars.exampleJar)

        assertEquals(false, service.upload(ByteArrayInputStream(bytes)).alreadyLoaded)
        val again = service.upload(ByteArrayInputStream(bytes))

        assertEquals(true, again.alreadyLoaded)
        assertEquals(1, again.jars)
        assertTrue(again.count > 0)
        assertEquals(1, adminDir.resolve("jars").listDirectoryEntries().size)
        assertTrue(adminDir.resolve("staging").listDirectoryEntries().isEmpty())
    }

    @Test
    fun `upload over the size limit is rejected and the staged file removed`() {
        val (service, adminDir) = service(DataSize.ofBytes(LIMIT))

        assertThrows<UploadTooLargeException> { service.upload(ByteArrayInputStream(ByteArray(LIMIT.toInt() * 2))) }

        assertTrue(adminDir.resolve("jars").listDirectoryEntries().isEmpty())
        assertTrue(adminDir.resolve("staging").listDirectoryEntries().isEmpty())
    }

    @Test
    fun `invalid JAR is rejected and the staged file removed`() {
        val (service, adminDir) = service()
        val broken = TestJars.brokenModuleJar(tempDir.resolve("broken.jar"))

        assertThrows<InvalidEndpointJarException> { service.upload(ByteArrayInputStream(Files.readAllBytes(broken))) }

        assertTrue(adminDir.resolve("jars").listDirectoryEntries().isEmpty())
        assertTrue(adminDir.resolve("staging").listDirectoryEntries().isEmpty())
    }

    companion object {
        private const val LIMIT = 1024L
    }
}
