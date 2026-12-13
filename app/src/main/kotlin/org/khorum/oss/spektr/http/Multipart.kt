package org.khorum.oss.spektr.http

import org.eclipse.jetty.http.MultiPart
import org.eclipse.jetty.http.MultiPartFormData
import org.eclipse.jetty.io.Content
import org.eclipse.jetty.util.Promise
import java.io.Closeable
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException

/** Thrown when a request is not a readable `multipart/form-data` body. Answered with 400. */
class BadMultipartException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** One part of a `multipart/form-data` body. Its content may be kept in a temporary file until closed. */
class FormPart internal constructor(private val part: MultiPart.Part) {
    val name: String? get() = part.name

    /** The client's file name, or null when the part is a plain field rather than a file. */
    val fileName: String? get() = part.fileName

    fun open(): InputStream = Content.Source.asInputStream(part.contentSource)
}

/** The parts of a `multipart/form-data` body. Close it to delete any temporary files. */
class MultipartForm internal constructor(private val parts: MultiPartFormData.Parts) : Closeable by parts {
    fun first(name: String): FormPart? = parts.getFirst(name)?.let(::FormPart)
}

/** Reads `multipart/form-data` bodies. */
object Multipart {
    private const val MAX_PARTS = 16L
    private const val MAX_MEMORY_PART = 64 * 1024L
    private const val ENVELOPE_ALLOWANCE = 64 * 1024L

    /**
     * Parses [request]'s body. Parts larger than [maxPartBytes] fail with [PayloadTooLargeException];
     * parts over 64KB are buffered in temporary files under [tempDir].
     */
    fun parse(request: SpektrRequest, maxPartBytes: Long, tempDir: Path): MultipartForm {
        val contentType = request.contentType
        if (contentType == null || !contentType.isA("multipart/form-data")) {
            throw BadMultipartException("The request must be multipart/form-data")
        }
        val boundary = contentType.parameter("boundary")?.takeIf { it.isNotEmpty() }
            ?: throw BadMultipartException("The multipart request has no boundary")
        Files.createDirectories(tempDir)
        val parser = MultiPartFormData.Parser(boundary).apply {
            filesDirectory = tempDir
            maxFileSize = maxPartBytes
            maxMemoryFileSize = MAX_MEMORY_PART
            maxLength = maxPartBytes + ENVELOPE_ALLOWANCE
            maxParts = MAX_PARTS
        }
        return try {
            val parts = CompletableFuture<MultiPartFormData.Parts>()
            parser.parse(Content.Source.from(request.body()), Promise.Invocable.toPromise(parts))
            MultipartForm(parts.get())
        } catch (e: ExecutionException) {
            val cause = e.cause ?: e
            if (cause.message?.contains("max", ignoreCase = true) == true) throw PayloadTooLargeException(maxPartBytes)
            throw BadMultipartException("The multipart body could not be read", cause)
        }
    }
}
