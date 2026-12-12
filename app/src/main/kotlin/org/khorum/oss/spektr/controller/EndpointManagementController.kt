package org.khorum.oss.spektr.controller

import org.khorum.oss.spektr.admin.AdminPaths
import org.khorum.oss.spektr.admin.JarUploadService
import org.khorum.oss.spektr.admin.UploadTooLargeException
import org.khorum.oss.spektr.service.EndpointLoadException
import org.khorum.oss.spektr.service.InvalidEndpointJarException
import org.khorum.oss.spektr.service.JarEndpointLoader
import org.khorum.oss.spektr.utils.Loggable
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.codec.multipart.FilePart
import org.springframework.http.codec.multipart.Part
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers

/**
 * Runtime management of endpoint JARs. Only exists while `spektr.admin.enabled` is true, and
 * [org.khorum.oss.spektr.admin.AdminAuthWebFilter] then requires the admin token on every call.
 */
@RestController
@RequestMapping(AdminPaths.ENDPOINTS)
@ConditionalOnProperty(name = ["spektr.admin.enabled"], havingValue = "true")
class EndpointManagementController(
    private val jarLoader: JarEndpointLoader,
    private val uploads: JarUploadService
) : Loggable {

    @PostMapping("/upload", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun uploadAndReload(@RequestPart("jar") part: Mono<Part>): Mono<ResponseEntity<ReloadResult>> = timed {
        part.switchIfEmpty(Mono.error(ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing the jar part")))
            .flatMap { jar ->
                if (jar is FilePart) uploads.upload(jar)
                else Mono.error(ResponseStatusException(HttpStatus.BAD_REQUEST, "The jar part must be a file"))
            }
    }

    @PostMapping("/reload")
    fun reload(): Mono<ResponseEntity<ReloadResult>> = timed {
        Mono.fromCallable { jarLoader.reloadAll() }.subscribeOn(Schedulers.boundedElastic())
    }

    @ExceptionHandler(InvalidEndpointJarException::class)
    fun invalidJar(e: InvalidEndpointJarException): ResponseEntity<AdminError> {
        log.warn("Rejected an endpoint JAR: {}", e.message, e.cause)
        return ResponseEntity.status(UNPROCESSABLE).body(AdminError(e.message ?: "Invalid endpoint JAR"))
    }

    @ExceptionHandler(UploadTooLargeException::class)
    fun tooLarge(e: UploadTooLargeException): ResponseEntity<AdminError> =
        ResponseEntity.status(CONTENT_TOO_LARGE).body(AdminError(e.message ?: "Upload too large"))

    @ExceptionHandler(EndpointLoadException::class)
    fun reloadFailed(e: EndpointLoadException): ResponseEntity<AdminError> {
        log.error("Reload failed, the previous endpoints are still served: {}", e.message, e)
        return ResponseEntity.internalServerError()
            .body(AdminError("Reload failed; the previous endpoints are still served"))
    }

    private fun timed(work: () -> Mono<JarEndpointLoader.LoadResult>): Mono<ResponseEntity<ReloadResult>> =
        Mono.defer {
            val start = System.currentTimeMillis()
            work().map { result ->
                ResponseEntity.ok(
                    ReloadResult(
                        endpointsLoaded = result.count,
                        soapEndpointsLoaded = result.soapCount,
                        jarsProcessed = result.jars,
                        reloadTimeMs = System.currentTimeMillis() - start,
                        generation = result.generation,
                        alreadyLoaded = result.alreadyLoaded
                    )
                )
            }
        }

    companion object {
        private const val UNPROCESSABLE = 422
        private const val CONTENT_TOO_LARGE = 413
    }
}

data class ReloadResult(
    val endpointsLoaded: Int,
    val soapEndpointsLoaded: Int = 0,
    val jarsProcessed: Int,
    val reloadTimeMs: Long,
    val generation: Long = 0,
    /** True when the uploaded JAR was identical to one already loaded, so nothing was reloaded. */
    val alreadyLoaded: Boolean = false
)

data class AdminError(val error: String)
