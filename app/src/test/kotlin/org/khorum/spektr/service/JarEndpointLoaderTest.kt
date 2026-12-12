package org.khorum.spektr.service

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.service.EndpointCatalog
import org.khorum.oss.spektr.service.EndpointLoadException
import org.khorum.oss.spektr.service.InvalidEndpointJarException
import org.khorum.oss.spektr.service.JarEndpointLoader
import org.khorum.spektr.support.TestJars
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class JarEndpointLoaderTest {

    @TempDir
    lateinit var tempDir: Path

    private val catalog = EndpointCatalog()

    private fun loader(dir: Path, properties: SpektrProperties = SpektrProperties()) =
        JarEndpointLoader(dir.toString(), catalog, properties)

    private fun copyExampleJar(dir: Path): Path =
        Files.copy(TestJars.exampleJar, dir.resolve(TestJars.exampleJar.fileName))

    @Test
    fun `reload publishes REST and SOAP endpoints together`() {
        val result = loader(TestJars.exampleJarDir).reloadAll()

        val generation = catalog.current()
        assertTrue(result.count > 0, "Should load REST endpoints")
        assertTrue(result.soapCount > 0, "Should load SOAP endpoints")
        assertTrue(result.jars > 0, "Should process JARs")
        assertEquals(result.count, generation.rest.size)
        assertEquals(result.soapCount, generation.soap.size)
        assertEquals(result.generation, generation.id)
    }

    @Test
    fun `reload of a missing directory serves no endpoints`() {
        val result = loader(tempDir.resolve("missing")).reloadAll()

        assertEquals(0, result.count)
        assertEquals(0, result.soapCount)
        assertEquals(0, result.jars)
        assertTrue(catalog.current().rest.isEmpty())
    }

    @Test
    fun `failed reload keeps serving the previous generation`() {
        copyExampleJar(tempDir)
        val loader = loader(tempDir)
        loader.reloadAll()
        val served = catalog.current()

        TestJars.brokenModuleJar(tempDir.resolve("broken.jar"))

        assertThrows<EndpointLoadException> { loader.reloadAll() }
        assertSame(served, catalog.current(), "The previous generation should still be served")
        assertFalse(served.closed, "The previous generation's class loader should stay open")
    }

    @Test
    fun `startup with a broken JAR serves no endpoints instead of failing`() {
        TestJars.brokenModuleJar(tempDir.resolve("broken.jar"))

        loader(tempDir).init()

        assertTrue(catalog.current().rest.isEmpty())
    }

    @Test
    fun `reload closes the replaced generation only after its requests finish`() {
        copyExampleJar(tempDir)
        val loader = loader(tempDir)
        loader.reloadAll()
        val first = catalog.acquire()

        loader.reloadAll()
        assertFalse(first.closed, "A generation with a request in flight must stay open")

        first.release()
        assertTrue(first.closed, "The replaced generation closes once its last request is done")
    }

    @Test
    fun `admin JAR directory is loaded only when admin is enabled`() {
        val adminDir = tempDir.resolve("admin")
        val enabled = SpektrProperties(admin = SpektrProperties.AdminProperties(enabled = true, dir = adminDir.toString()))

        assertEquals(listOf(tempDir), loader(tempDir).jarDirectories())
        assertEquals(listOf(tempDir, adminDir.resolve("jars")), loader(tempDir, enabled).jarDirectories())
    }

    @Test
    fun `validate counts the modules of a valid endpoint JAR`() {
        assertTrue(loader(tempDir).validate(TestJars.exampleJar) > 0)
    }

    @Test
    fun `validate rejects a file that is not a JAR`() {
        val notAJar = Files.writeString(tempDir.resolve("notes.jar"), "plain text")

        assertThrows<InvalidEndpointJarException> { loader(tempDir).validate(notAJar) }
    }

    @Test
    fun `validate rejects a JAR without an EndpointModule service file`() {
        val jar = TestJars.jarWithoutServiceEntry(tempDir.resolve("plain.jar"))

        assertThrows<InvalidEndpointJarException> { loader(tempDir).validate(jar) }
    }

    @Test
    fun `validate rejects a JAR whose module can't be created`() {
        val jar = TestJars.brokenModuleJar(tempDir.resolve("broken.jar"))

        assertThrows<InvalidEndpointJarException> { loader(tempDir).validate(jar) }
    }
}
