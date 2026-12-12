package org.khorum.oss.spektr.admin

import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.service.EndpointLoadException
import org.khorum.oss.spektr.service.InvalidEndpointJarException
import org.khorum.oss.spektr.service.JarEndpointLoader
import org.khorum.oss.spektr.utils.Loggable
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.core.io.buffer.DataBufferUtils
import org.springframework.http.codec.multipart.FilePart
import org.springframework.stereotype.Service
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Thrown when an upload is larger than `spektr.admin.max-upload-size`. */
class UploadTooLargeException(val limitBytes: Long) : RuntimeException("The upload is larger than $limitBytes bytes")

/**
 * Takes an uploaded endpoint JAR through staging into the admin JAR directory.
 *
 * The client's file name is never used. The upload is written to a new name in the staging
 * directory, checked on its own, moved into the admin JAR directory under another server-chosen
 * name, and then all JARs are reloaded. A JAR that fails any step is deleted and the endpoints being
 * served stay as they were.
 */
@Service
@ConditionalOnProperty(name = ["spektr.admin.enabled"], havingValue = "true")
class JarUploadService(
    properties: SpektrProperties,
    private val loader: JarEndpointLoader
) : Loggable {
    private val admin = properties.admin
    private val maxBytes = admin.maxUploadSize.toBytes()

    init {
        Files.createDirectories(admin.stagingDir)
        Files.createDirectories(admin.jarsDir)
    }

    fun upload(part: FilePart): Mono<JarEndpointLoader.LoadResult> {
        val staged = admin.stagingDir.resolve("${UUID.randomUUID()}.jar")
        return DataBufferUtils.write(limited(part.content()), staged, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            .then(Mono.fromCallable { promote(staged) }.subscribeOn(Schedulers.boundedElastic()))
            // Remove the staged file before the error reaches the caller. A promoted file was already moved.
            .onErrorResume { error -> Mono.fromRunnable<Void> { deleteQuietly(staged) }.then(Mono.error(error)) }
            .doOnCancel { deleteQuietly(staged) }
    }

    private fun limited(content: Flux<DataBuffer>): Flux<DataBuffer> {
        val written = AtomicLong()
        return content.handle { buffer, sink ->
            if (written.addAndGet(buffer.readableByteCount().toLong()) > maxBytes) {
                DataBufferUtils.release(buffer)
                sink.error(UploadTooLargeException(maxBytes))
            } else {
                sink.next(buffer)
            }
        }
    }

    private fun promote(staged: Path): JarEndpointLoader.LoadResult {
        val modules = loader.validate(staged)
        val target = admin.jarsDir.resolve("endpoints-${UUID.randomUUID()}.jar")
        move(staged, target)
        log.info("Accepted an uploaded endpoint JAR with {} modules as {}", modules, target.fileName)
        return try {
            loader.reloadAll()
        } catch (e: EndpointLoadException) {
            deleteQuietly(target)
            throw InvalidEndpointJarException("The JAR could not be loaded together with the other endpoint JARs", e)
        }
    }

    private fun move(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            log.debug("Atomic move not supported, moving normally: {}", e.message, e)
            Files.move(source, target)
        }
    }

    private fun deleteQuietly(path: Path) {
        try {
            Files.deleteIfExists(path)
        } catch (e: IOException) {
            log.warn("Could not delete {}: {}", path.fileName, e.message)
        }
    }
}
