package org.khorum.oss.spektr.http

/** Turns one request into one response. Called on its own (virtual) thread, so it may block. */
fun interface Dispatcher {
    fun dispatch(request: SpektrRequest): SpektrResponse
}

/** The HTTP server underneath Spektr. Only implementations of this see the server library's types. */
interface HttpBackend : AutoCloseable {
    /** Starts serving on [port] (0 picks a free one) and returns the port it listens on. */
    fun start(port: Int, dispatcher: Dispatcher): Int

    /** Stops accepting requests, lets running ones finish for a while, then stops. */
    fun stop()

    override fun close() = stop()
}
