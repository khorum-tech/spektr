package org.khorum.oss.spektr.service

import org.khorum.oss.spektr.dsl.rest.RestEndpointDefinition
import org.khorum.oss.spektr.dsl.soap.SoapEndpointDefinition
import org.khorum.oss.spektr.http.PathPattern
import org.khorum.oss.spektr.utils.Loggable
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** A REST endpoint with its path pattern compiled once, when its generation was built. */
class RestRoute(val definition: RestEndpointDefinition, val pattern: PathPattern = PathPattern.compile(definition.path)) {
    /** The route as logged: method and path template. */
    val label: String get() = "${definition.method} ${definition.path}"
}

/** A SOAP endpoint with its path pattern compiled once, when its generation was built. */
class SoapRoute(val definition: SoapEndpointDefinition, val pattern: PathPattern = PathPattern.compile(definition.path)) {
    /** The route as logged: path template and SOAP action. */
    val label: String get() = "POST ${definition.path} SOAPAction=${definition.soapAction}"
}

/**
 * One loaded set of REST and SOAP endpoints and the class loader their handlers came from.
 *
 * Requests hold the generation they were routed with until they finish, so a reload never closes
 * the class loader under a request that is still running: a replaced generation closes it once
 * its last request is done.
 */
class EndpointGeneration(
    val id: Long,
    val rest: List<RestRoute>,
    val soap: List<SoapRoute>,
    private val classLoader: Closeable? = null
) : Loggable {
    // Requests in flight, or CLOSED once the generation was replaced and its loader closed.
    private val state = AtomicInteger(0)

    @Volatile
    private var retired = false

    val closed: Boolean get() = state.get() == CLOSED

    /** Marks a request as using this generation. False once the generation has been closed. */
    fun tryAcquire(): Boolean {
        while (true) {
            val current = state.get()
            if (current == CLOSED) return false
            if (state.compareAndSet(current, current + 1)) return true
        }
    }

    fun release() {
        state.decrementAndGet()
        if (retired) closeIfIdle()
    }

    internal fun retire() {
        retired = true
        closeIfIdle()
    }

    private fun closeIfIdle() {
        if (!state.compareAndSet(0, CLOSED)) return
        try {
            classLoader?.close()
        } catch (e: IOException) {
            log.warn("Could not close the class loader of endpoint generation {}: {}", id, e.message)
        }
    }

    companion object {
        private const val CLOSED = -1

        fun empty(id: Long = 0): EndpointGeneration = EndpointGeneration(id, emptyList(), emptyList())
    }
}

/** Holds the endpoint generation being served. REST and SOAP endpoints are always swapped together. */
class EndpointCatalog {
    private val current = AtomicReference(EndpointGeneration.empty())

    fun current(): EndpointGeneration = current.get()

    /** The current generation, marked as in use. Call [EndpointGeneration.release] when done with it. */
    fun acquire(): EndpointGeneration {
        while (true) {
            val generation = current.get()
            if (generation.tryAcquire()) return generation
        }
    }

    /** Serves [next] from now on. The replaced generation closes once its requests finish. */
    fun publish(next: EndpointGeneration): EndpointGeneration {
        val previous = current.getAndSet(next)
        previous.retire()
        return previous
    }
}
