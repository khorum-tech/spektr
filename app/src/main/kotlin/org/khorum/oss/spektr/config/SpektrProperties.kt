package org.khorum.oss.spektr.config

import java.nio.file.Path

/**
 * Spektr's settings. [load] reads them from the command line, system properties, the environment
 * and an optional config file, in that order of precedence; anything not set keeps its default.
 */
data class SpektrProperties(
    /** Endpoint JARs loaded at startup. Spektr only reads this directory. */
    val endpointJarsDir: String = DEFAULT_ENDPOINT_JARS_DIR,
    val server: ServerProperties = ServerProperties(),
    val rest: ProtocolProperties = ProtocolProperties(),
    val soap: ProtocolProperties = ProtocolProperties(),
    val admin: AdminProperties = AdminProperties(),
    val logging: LoggingProperties = LoggingProperties()
) {
    data class ServerProperties(
        /** The HTTP port. 0 picks a free port. */
        val port: Int = DEFAULT_PORT
    )

    data class ProtocolProperties(
        val enabled: Boolean = true
    )

    /**
     * The HTTP endpoints under `/_spektr/admin` that upload endpoint JARs and reload them at runtime.
     * They are off unless [enabled] is set, and then every call needs `Authorization: Bearer <token>`.
     * The JARs in the endpoint JAR directory are always loaded at startup and are never written to.
     */
    data class AdminProperties(
        val enabled: Boolean = false,
        /** Shared secret for the admin endpoints. Required, at least [MIN_TOKEN_LENGTH] characters, when enabled. */
        val token: String = "",
        /** Where uploads are staged and kept. Uploaded JARs are loaded again at startup while admin is enabled. */
        val dir: String = Path.of(System.getProperty("java.io.tmpdir"), "spektr-admin").toString(),
        val maxUploadSize: DataSize = DataSize.ofMegabytes(DEFAULT_MAX_UPLOAD_MB)
    ) {
        val stagingDir: Path get() = Path.of(dir, "staging")
        val jarsDir: Path get() = Path.of(dir, "jars")

        /** Where large multipart parts are buffered while a request is read. */
        val incomingDir: Path get() = Path.of(dir, "incoming")

        companion object {
            const val MIN_TOKEN_LENGTH = 16
            const val DEFAULT_MAX_UPLOAD_MB = 50L
        }
    }

    data class LoggingProperties(
        val payloads: PayloadLoggingProperties = PayloadLoggingProperties()
    )

    /**
     * Logs request and response bodies, query values and headers of mock endpoints. Off by default;
     * when on, values under [redactKeys] (and credential headers) are replaced before logging.
     */
    data class PayloadLoggingProperties(
        val enabled: Boolean = false,
        val maxLength: Int = DEFAULT_MAX_LENGTH,
        val redactKeys: List<String> = DEFAULT_REDACT_KEYS
    ) {
        companion object {
            const val DEFAULT_MAX_LENGTH = 4096
            val DEFAULT_REDACT_KEYS = listOf(
                "password", "passwd", "secret", "token", "access_token", "refresh_token", "id_token",
                "api_key", "apikey", "client_secret", "authorization", "ssn", "card_number", "cardnumber", "cvv"
            )
        }
    }

    companion object {
        const val DEFAULT_ENDPOINT_JARS_DIR = "./endpoint-jars"
        const val DEFAULT_PORT = 8080

        /** Reads the settings for a run of Spektr. See [ConfigSource] for where each value can come from. */
        fun load(
            args: Array<String> = emptyArray(),
            env: Map<String, String> = System.getenv(),
            systemProperties: Map<String, String> = systemPropertyMap()
        ): SpektrProperties = from(ConfigSource.of(args, env, systemProperties))

        /** Builds the settings from [source], keeping the default for anything it doesn't set. */
        fun from(source: ConfigSource): SpektrProperties {
            val defaults = SpektrProperties()
            val adminDefaults = defaults.admin
            val payloadDefaults = defaults.logging.payloads
            return SpektrProperties(
                endpointJarsDir = source.string("endpoint-jars.dir", "ENDPOINT_JARS_DIR") ?: defaults.endpointJarsDir,
                server = ServerProperties(
                    port = source.int("server.port", "SERVER_PORT", "SPEKTR_PORT") ?: defaults.server.port
                ),
                rest = ProtocolProperties(source.boolean("spektr.rest.enabled") ?: true),
                soap = ProtocolProperties(source.boolean("spektr.soap.enabled") ?: true),
                admin = AdminProperties(
                    enabled = source.boolean("spektr.admin.enabled") ?: adminDefaults.enabled,
                    token = source.string("spektr.admin.token") ?: adminDefaults.token,
                    dir = source.string("spektr.admin.dir") ?: adminDefaults.dir,
                    maxUploadSize = source.dataSize("spektr.admin.max-upload-size")
                        ?: adminDefaults.maxUploadSize
                ),
                logging = LoggingProperties(
                    PayloadLoggingProperties(
                        enabled = source.boolean("spektr.logging.payloads.enabled", "SPEKTR_LOG_PAYLOADS")
                            ?: payloadDefaults.enabled,
                        maxLength = source.int("spektr.logging.payloads.max-length") ?: payloadDefaults.maxLength,
                        redactKeys = source.list("spektr.logging.payloads.redact-keys") ?: payloadDefaults.redactKeys
                    )
                )
            )
        }

        private fun systemPropertyMap(): Map<String, String> =
            System.getProperties().stringPropertyNames().associateWith { System.getProperty(it) }
    }
}
