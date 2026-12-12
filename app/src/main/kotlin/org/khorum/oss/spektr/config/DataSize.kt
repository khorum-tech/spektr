package org.khorum.oss.spektr.config

/** A size in bytes, written like `50MB`, `512KB` or `1048576` (bytes). Units are binary: 1KB is 1024 bytes. */
@JvmInline
value class DataSize(val bytes: Long) {
    override fun toString(): String = "${bytes}B"

    companion object {
        private const val KILO = 1024L
        private val FORMAT = Regex("^\\s*(\\d+)\\s*([A-Za-z]{0,2})\\s*$")
        private val UNITS = mapOf(
            "" to 1L, "B" to 1L, "KB" to KILO, "MB" to KILO * KILO, "GB" to KILO * KILO * KILO,
            "TB" to KILO * KILO * KILO * KILO
        )

        fun ofBytes(bytes: Long) = DataSize(bytes)

        fun ofMegabytes(megabytes: Long) = DataSize(megabytes * KILO * KILO)

        /** Parses a size such as `50MB`. Throws [IllegalArgumentException] when it isn't one. */
        fun parse(text: String): DataSize {
            val match = requireNotNull(FORMAT.matchEntire(text)) { "'$text' is not a size like 50MB" }
            val unit = requireNotNull(UNITS[match.groupValues[2].uppercase()]) {
                "'$text' has an unknown unit; use B, KB, MB, GB or TB"
            }
            return DataSize(Math.multiplyExact(match.groupValues[1].toLong(), unit))
        }
    }
}
