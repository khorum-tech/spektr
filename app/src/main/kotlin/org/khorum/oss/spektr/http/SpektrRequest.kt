package org.khorum.oss.spektr.http

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.TreeMap

/** Thrown when a request body is larger than Spektr accepts. Answered with 413. */
class PayloadTooLargeException(val limitBytes: Long) :
    RuntimeException("The request body is larger than $limitBytes bytes")

/**
 * An HTTP request as Spektr's routes see it, independent of the server underneath.
 *
 * [rawPath] is the path as sent, still percent-encoded. [segments] are its decoded segments with
 * matrix parameters removed, which is what path patterns match; [path] joins them again.
 */
class SpektrRequest(
    val method: String,
    val rawPath: String,
    val rawQuery: String?,
    headers: Map<String, List<String>>,
    private val bodySource: () -> InputStream
) {
    /** Request headers. Names are matched case-insensitively. */
    val headers: Map<String, List<String>> =
        TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER).apply { putAll(headers) }

    val segments: List<String> by lazy { decodeSegments(rawPath) }

    val path: String by lazy { "/" + segments.joinToString("/") }

    /** Query parameters, form-decoded (`+` is a space). A parameter without `=` has the value "". */
    val queryParams: Map<String, List<String>> by lazy { parseQuery(rawQuery) }

    val contentType: MediaType? by lazy { header(CONTENT_TYPE)?.let(MediaType::parse) }

    /** Set by request logging; returned in the `X-Correlation-Id` header and written to the logs. */
    var correlationId: String = ""

    /** The route template that handled the request, for the request log. Null when nothing matched. */
    var route: String? = null

    fun header(name: String): String? = headers[name]?.firstOrNull()

    /** The request body as a stream. Read it once. */
    fun body(): InputStream = bodySource()

    /** Reads the whole body as UTF-8 text, refusing bodies over [limitBytes]. */
    fun bodyAsString(limitBytes: Long): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        body().use { input ->
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > limitBytes) throw PayloadTooLargeException(limitBytes)
                out.write(buffer, 0, read)
            }
        }
        return out.toString(StandardCharsets.UTF_8)
    }

    companion object {
        const val CONTENT_TYPE = "Content-Type"
        private const val BUFFER_SIZE = 16 * 1024

        /** Splits a raw path into decoded segments: `/a/b%20c;x=1` becomes `[a, b c]`, `/` becomes `[""]`. */
        fun decodeSegments(rawPath: String): List<String> =
            rawPath.removePrefix("/").split('/').map { decodeSegment(it.substringBefore(';')) }

        private fun decodeSegment(segment: String): String {
            if ('%' !in segment) return segment
            return try {
                URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                segment
            }
        }

        internal fun parseQuery(rawQuery: String?): Map<String, List<String>> {
            if (rawQuery.isNullOrEmpty()) return emptyMap()
            val params = LinkedHashMap<String, MutableList<String>>()
            rawQuery.split('&').forEach { pair ->
                val name = decodeQuery(pair.substringBefore('='))
                if (name.isEmpty()) return@forEach
                val value = if ('=' in pair) decodeQuery(pair.substringAfter('=')) else ""
                params.getOrPut(name) { mutableListOf() }.add(value)
            }
            return params
        }

        private fun decodeQuery(text: String): String = try {
            URLDecoder.decode(text, StandardCharsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            text
        }
    }
}
