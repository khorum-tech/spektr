package org.khorum.oss.spektr.admin

import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.service.EndpointLoadException
import org.khorum.oss.spektr.service.InvalidEndpointJarException
import org.khorum.oss.spektr.service.JarEndpointLoader
import org.khorum.oss.spektr.utils.Loggable
import java.io.InputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID

/** Thrown when an upload is larger than `spektr.admin.max-upload-size`. */
class UploadTooLargeException(val limitBytes: Long) : RuntimeException("The upload is larger than $limitBytes bytes")

/**
 * Takes an uploaded endpoint JAR through staging into the admin JAR directory.
 *
 * The client's file name is never used. The upload is written to a new name in the staging
 * directory, checked on its own, moved into the admin JAR directory under a name made from its
 * SHA-256, and then all JARs are reloaded. A JAR identical to one already loaded, from either
 * directory, is dropped without a reload, so uploading the same JAR twice doesn't serve its
 * endpoints twice. A JAR that fails any step is deleted and the endpoints being served stay as
 * they were.
 */
class JarUploadService(
    properties: SpektrProperties,
    private val loader: JarEndpointLoader
) : Loggable {
    private val admin = properties.admin
    private val maxBytes = admin.maxUploadSize.bytes

    init {
        Files.createDirectories(admin.stagingDir)
        Files.createDirectories(admin.jarsDir)
    }

    /** Stores, checks and loads the JAR read from [content]. [content] is read to the end but not closed. */
    fun upload(content: InputStream): JarEndpointLoader.LoadResult {
        val staged = admin.stagingDir.resolve("${UUID.randomUUID()}.jar")
        try {
            write(content, staged)
            return promote(staged)
        } finally {
            // A promoted file was already moved away; anything left in staging is removed.
            deleteQuietly(staged)
        }
    }

    private fun write(content: InputStream, target: Path) {
        Files.newOutputStream(target, StandardOpenOption.CREATE_NEW).use { out ->
            val buffer = ByteArray(BUFFER_SIZE)
            var written = 0L
            while (true) {
                val read = content.read(buffer)
                if (read < 0) break
                written += read
                if (written > maxBytes) throw UploadTooLargeException(maxBytes)
                out.write(buffer, 0, read)
            }
        }
    }

    private fun promote(staged: Path): JarEndpointLoader.LoadResult {
        val hash = sha256(staged)
        val existing = loader.listAllJars().firstOrNull { sha256(it) == hash }
        if (existing != null) {
            log.info("The uploaded JAR is identical to the loaded {}; nothing to reload", existing.fileName)
            deleteQuietly(staged)
            return loader.current()
        }
        val modules = loader.validate(staged)
        val target = admin.jarsDir.resolve("endpoints-${hash.take(HASH_NAME_LENGTH)}.jar")
        move(staged, target)
        log.info("Accepted an uploaded endpoint JAR with {} modules as {}", modules, target.fileName)
        return try {
            loader.reloadAll()
        } catch (e: EndpointLoadException) {
            deleteQuietly(target)
            throw InvalidEndpointJarException("The JAR could not be loaded together with the other endpoint JARs", e)
        }
    }

    private fun sha256(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(Files.newInputStream(path), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
        return HexFormat.of().formatHex(digest.digest())
    }

    private fun move(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            log.debug("Atomic move not supported, moving normally: {}", e.message, e)
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun deleteQuietly(path: Path) {
        try {
            Files.deleteIfExists(path)
        } catch (e: IOException) {
            log.warn("Could not delete {}: {}", path.fileName, e.message)
        }
    }

    companion object {
        // 32 hex characters (128 bits) keep names short while different JARs never share one in practice.
        private const val HASH_NAME_LENGTH = 32
        private const val BUFFER_SIZE = 64 * 1024
    }
}
