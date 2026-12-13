package org.khorum.oss.spektr.service

import org.khorum.oss.spektr.admin.AdminPaths
import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.dsl.EndpointModule
import org.khorum.oss.spektr.dsl.rest.RestEndpointDefinition
import org.khorum.oss.spektr.dsl.rest.RestEndpointRegistry
import org.khorum.oss.spektr.dsl.soap.SoapEndpointDefinition
import org.khorum.oss.spektr.dsl.soap.SoapEndpointRegistry
import org.khorum.oss.spektr.http.PathPattern
import org.khorum.oss.spektr.http.PathPatternException
import org.khorum.oss.spektr.utils.Loggable
import java.io.IOException
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.ServiceConfigurationError
import java.util.ServiceLoader
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import java.util.jar.JarFile
import kotlin.concurrent.withLock
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries

/** Thrown when a set of endpoint JARs can't be loaded. The endpoints being served stay as they were. */
class EndpointLoadException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Thrown when an uploaded JAR is not a usable endpoint JAR. */
class InvalidEndpointJarException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Loads [EndpointModule]s from endpoint JARs and publishes them to the [EndpointCatalog].
 *
 * Endpoint JARs come from `endpoint-jars.dir`, which is only read, and, while the admin endpoints
 * are enabled, from the admin JAR directory that uploads are promoted into. Reloads run one at a
 * time: each builds a new class loader and both registries first, and only publishes them, REST and
 * SOAP together, once every module configured without an error.
 */
class JarEndpointLoader(
    private val jarDir: String,
    private val catalog: EndpointCatalog,
    private val properties: SpektrProperties = SpektrProperties()
) : Loggable {
    private val reloadLock = ReentrantLock()
    private val generationIds = AtomicLong()

    data class LoadResult(
        val count: Int,
        val jars: Int,
        val soapCount: Int = 0,
        val generation: Long = 0,
        val alreadyLoaded: Boolean = false
    )

    /** The startup load: a set of JARs that can't be loaded leaves Spektr serving no endpoints. */
    fun init() {
        try {
            reloadAll()
        } catch (e: EndpointLoadException) {
            log.error("Serving no endpoints: {}", e.message, e)
        }
    }

    /** The directories endpoint JARs are loaded from, the startup directory first. */
    fun jarDirectories(): List<Path> = buildList {
        add(Path.of(jarDir))
        if (properties.admin.enabled) add(properties.admin.jarsDir)
    }

    /** Every endpoint JAR that a reload would load, in load order. */
    fun listAllJars(): List<Path> = jarDirectories().flatMap(::listJars)

    /** What is being served right now, without reloading. */
    fun current(): LoadResult {
        val generation = catalog.current()
        return LoadResult(
            generation.rest.size, listAllJars().size, generation.soap.size, generation.id, alreadyLoaded = true
        )
    }

    /** Loads every endpoint JAR again and serves them once all of them loaded. */
    fun reloadAll(): LoadResult = reloadLock.withLock {
        val jars = listAllJars()
        val generation = buildGeneration(jars)
        catalog.publish(generation)
        log.info(
            "Serving endpoint generation {}: {} REST and {} SOAP endpoints from {} JARs",
            generation.id, generation.rest.size, generation.soap.size, jars.size
        )
        logEndpoints(generation)
        LoadResult(generation.rest.size, jars.size, generation.soap.size, generation.id)
    }

    /**
     * Checks one JAR on its own: it must be a JAR that declares at least one [EndpointModule], and
     * every module it declares must configure without an error. Returns how many modules it has.
     */
    fun validate(jar: Path): Int {
        requireServiceEntry(jar)
        return URLClassLoader(arrayOf(jar.toUri().toURL()), javaClass.classLoader).use { loader ->
            val rest = RestEndpointRegistry()
            val soap = SoapEndpointRegistry()
            val modules = try {
                loadModules(loader).filter { it.javaClass.classLoader === loader }
                    .also { configure(it, rest, soap) }
            } catch (e: EndpointLoadException) {
                throw InvalidEndpointJarException("The JAR's endpoint modules could not be loaded", e)
            }
            if (modules.isEmpty()) {
                throw InvalidEndpointJarException("The JAR declares no EndpointModule implementations")
            }
            (rest.endpoints.map { it.path } + soap.endpoints.map { it.path })
                .firstOrNull(AdminPaths::isReserved)
                ?.let { throw InvalidEndpointJarException("The JAR declares $it, but $RESERVED_NOTE") }
            modules.size
        }
    }

    private fun requireServiceEntry(jar: Path) {
        val hasEntry = try {
            JarFile(jar.toFile()).use { it.getEntry(SERVICE_ENTRY) != null }
        } catch (e: IOException) {
            throw InvalidEndpointJarException("The file is not a valid JAR", e)
        }
        if (!hasEntry) throw InvalidEndpointJarException("The JAR has no $SERVICE_ENTRY entry")
    }

    private fun listJars(dir: Path): List<Path> {
        if (!dir.exists()) {
            log.warn("Endpoint JAR directory does not exist: {}", dir)
            return emptyList()
        }
        return dir.listDirectoryEntries("*.jar").sortedBy { it.fileName.toString() }
    }

    private fun buildGeneration(jars: List<Path>): EndpointGeneration {
        val id = generationIds.incrementAndGet()
        if (jars.isEmpty()) return EndpointGeneration.empty(id)

        val loader = URLClassLoader(jars.map { it.toUri().toURL() }.toTypedArray(), javaClass.classLoader)
        try {
            val modules = loadModules(loader)
            if (modules.isEmpty()) log.warn("No EndpointModule implementations found in {} JARs", jars.size)
            val rest = RestEndpointRegistry()
            val soap = SoapEndpointRegistry()
            configure(modules, rest, soap)
            val servedRest = servable(rest.endpoints.toList())
            val servedSoap = servableSoap(soap.endpoints.toList())
            return EndpointGeneration(id, servedRest, servedSoap, loader)
        } catch (e: EndpointLoadException) {
            loader.close()
            throw e
        }
    }

    private fun servable(endpoints: List<RestEndpointDefinition>): List<RestRoute> {
        val (reserved, kept) = endpoints.partition { AdminPaths.isReserved(it.path) }
        reserved.forEach { log.warn("Skipping REST {} {}: {}", it.method, it.path, RESERVED_NOTE) }
        kept.groupBy { "${it.method} ${it.path}" }.filterValues { it.size > 1 }.keys
            .forEach { log.warn("REST {} is declared more than once; the first one loaded is served", it) }
        return kept.mapNotNull { endpoint ->
            compiled(endpoint.path, "REST ${endpoint.method}")?.let { RestRoute(endpoint, it) }
        }
    }

    private fun servableSoap(endpoints: List<SoapEndpointDefinition>): List<SoapRoute> {
        val (reserved, kept) = endpoints.partition { AdminPaths.isReserved(it.path) }
        reserved.forEach { log.warn("Skipping SOAP {} ({}): {}", it.path, it.soapAction, RESERVED_NOTE) }
        kept.groupBy { "${it.path} ${it.soapAction}" }.filterValues { it.size > 1 }.keys
            .forEach { log.warn("SOAP {} is declared more than once; the first one loaded is served", it) }
        return kept.mapNotNull { endpoint ->
            compiled(endpoint.path, "SOAP")?.let { SoapRoute(endpoint, it) }
        }
    }

    private fun compiled(path: String, kind: String): PathPattern? = try {
        PathPattern.compile(path)
    } catch (e: PathPatternException) {
        log.warn("Skipping {} {}: {}", kind, path, e.message)
        null
    }

    private fun loadModules(loader: ClassLoader): List<EndpointModule> =
        guarded("Endpoint modules could not be created") {
            ServiceLoader.load(EndpointModule::class.java, loader).toList()
                .onEach { log.info("Found EndpointModule: {}", it.javaClass.name) }
        }

    private fun configure(modules: List<EndpointModule>, rest: RestEndpointRegistry, soap: SoapEndpointRegistry) {
        modules.forEach { module ->
            guarded("Endpoint module ${module.javaClass.name} failed to configure") {
                with(module) {
                    rest.configure()
                    soap.configureSoap()
                }
            }
        }
    }

    /** Runs module code, turning whatever it throws into an [EndpointLoadException]. */
    @Suppress("TooGenericExceptionCaught") // Module code can fail in any way; it must not reach the caller.
    private inline fun <T> guarded(message: String, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        throw EndpointLoadException(message, e)
    } catch (e: ServiceConfigurationError) {
        throw EndpointLoadException(message, e)
    } catch (e: LinkageError) {
        throw EndpointLoadException(message, e)
    }

    private fun logEndpoints(generation: EndpointGeneration) {
        generation.rest.forEach { log.info("  REST {}", it.label) }
        generation.soap.forEach { log.info("  SOAP POST {} (SOAPAction: {})", it.definition.path, it.definition.soapAction) }
    }

    companion object {
        val SERVICE_ENTRY = "META-INF/services/${EndpointModule::class.java.name}"
        private const val RESERVED_NOTE = "${AdminPaths.RESERVED_PREFIX} is kept for Spektr"
    }
}
