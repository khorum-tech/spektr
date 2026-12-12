package org.khorum.oss.spektr.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.util.unit.DataSize
import java.nio.file.Path

@ConfigurationProperties(prefix = "spektr")
data class SpektrProperties(
    val rest: ProtocolProperties = ProtocolProperties(),
    val soap: ProtocolProperties = ProtocolProperties(),
    val admin: AdminProperties = AdminProperties(),
    val logging: LoggingProperties = LoggingProperties()
) {
    data class ProtocolProperties(
        val enabled: Boolean = true
    )

    /**
     * The HTTP endpoints under /admin that upload endpoint JARs and reload them at runtime.
     * They are off unless [enabled] is set, and then every call needs `Authorization: Bearer <token>`.
     * The JARs in `endpoint-jars.dir` are always loaded at startup and are never written to.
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
}
