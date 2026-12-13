package org.khorum.spektr.config

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.khorum.oss.spektr.config.ConfigException
import org.khorum.oss.spektr.config.DataSize
import org.khorum.oss.spektr.config.SpektrProperties
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpektrPropertiesTest {

    @TempDir
    lateinit var tempDir: Path

    private fun load(
        args: List<String> = emptyList(),
        env: Map<String, String> = emptyMap(),
        sys: Map<String, String> = emptyMap()
    ) = SpektrProperties.load(args.toTypedArray(), env, sys)

    @Test
    fun `nothing set keeps the defaults`() {
        assertEquals(SpektrProperties(), load())
    }

    @Test
    fun `arguments beat system properties, which beat the environment`() {
        val env = mapOf("SERVER_PORT" to "1", "SPEKTR_ADMIN_TOKEN" to "from-env", "ENDPOINT_JARS_DIR" to "/env")
        val sys = mapOf("server.port" to "2", "spektr.admin.token" to "from-sys")

        val loaded = load(listOf("--server.port=3", "ignored", "--no-value"), env, sys)

        assertEquals(3, loaded.server.port)
        assertEquals("from-sys", loaded.admin.token)
        assertEquals("/env", loaded.endpointJarsDir)
    }

    @Test
    fun `environment names drop or replace dashes and aliases are read`() {
        val loaded = load(
            env = mapOf(
                "SPEKTR_ADMIN_MAXUPLOADSIZE" to "2MB",
                "SPEKTR_LOGGING_PAYLOADS_MAX_LENGTH" to "10",
                "SPEKTR_LOG_PAYLOADS" to "true",
                "SPEKTR_PORT" to "9090",
                "SPEKTR_SOAP_ENABLED" to "false"
            )
        )

        assertEquals(DataSize.ofMegabytes(2), loaded.admin.maxUploadSize)
        assertEquals(10, loaded.logging.payloads.maxLength)
        assertTrue(loaded.logging.payloads.enabled)
        assertEquals(9090, loaded.server.port)
        assertFalse(loaded.soap.enabled)
        assertTrue(loaded.rest.enabled)
    }

    @Test
    fun `a YAML config file is read below every other source`() {
        val file = tempDir.resolve("spektr.yaml")
        Files.writeString(
            file,
            """
            endpoint-jars:
              dir: /from-file
            server:
              port: 7000
            spektr:
              admin:
                enabled: true
                token: a-file-token-of-length
              logging:
                payloads:
                  redact-keys: [pin, otp]
            """.trimIndent()
        )

        val loaded = load(listOf("--server.port=7001"), mapOf("SPEKTR_CONFIG_FILE" to file.toString()))

        assertEquals("/from-file", loaded.endpointJarsDir)
        assertEquals(7001, loaded.server.port)
        assertTrue(loaded.admin.enabled)
        assertEquals("a-file-token-of-length", loaded.admin.token)
        assertEquals(listOf("pin", "otp"), loaded.logging.payloads.redactKeys)
    }

    @Test
    fun `a properties config file is read too`() {
        val file = tempDir.resolve("spektr.properties")
        Files.writeString(file, "spektr.rest.enabled=false\nspektr.admin.max-upload-size=512KB\n")

        val loaded = load(sys = mapOf("spektr.config.file" to file.toString()))

        assertFalse(loaded.rest.enabled)
        assertEquals(DataSize.ofBytes(512L * 1024), loaded.admin.maxUploadSize)
    }

    @Test
    fun `bad values and missing files stop startup with a clear message`() {
        val badBoolean = assertThrows<ConfigException> { load(listOf("--spektr.admin.enabled=yes")) }
        val badNumber = assertThrows<ConfigException> { load(listOf("--server.port=eighty")) }
        val badSize = assertThrows<ConfigException> { load(listOf("--spektr.admin.max-upload-size=lots")) }
        val missing = assertThrows<ConfigException> { load(listOf("--spektr.config.file=${tempDir.resolve("none.yaml")}")) }
        val badYaml = tempDir.resolve("bad.yaml").also { Files.writeString(it, "a: [unclosed") }
        val invalid = assertThrows<ConfigException> { load(listOf("--spektr.config.file=$badYaml")) }

        assertTrue(badBoolean.message!!.contains("spektr.admin.enabled"))
        assertTrue(badNumber.message!!.contains("server.port"))
        assertTrue(badSize.message!!.contains("spektr.admin.max-upload-size"))
        assertTrue(missing.message!!.contains("does not exist"))
        assertTrue(invalid.message!!.contains("not valid YAML"))
    }

    @Test
    fun `sizes parse with binary units`() {
        assertEquals(1024L, DataSize.parse("1KB").bytes)
        assertEquals(50L * 1024 * 1024, DataSize.parse(" 50mb ").bytes)
        assertEquals(100L, DataSize.parse("100").bytes)
        assertEquals(100L, DataSize.parse("100B").bytes)
        assertThrows<IllegalArgumentException> { DataSize.parse("10XB") }
        assertThrows<IllegalArgumentException> { DataSize.parse("-1MB") }
    }
}
