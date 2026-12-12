package org.khorum.oss.spektr.http

import org.eclipse.jetty.http.HttpHeader
import org.eclipse.jetty.http.UriCompliance
import org.eclipse.jetty.http2.server.HTTP2CServerConnectionFactory
import org.eclipse.jetty.io.Content
import org.eclipse.jetty.server.Handler
import org.eclipse.jetty.server.HttpConfiguration
import org.eclipse.jetty.server.HttpConnectionFactory
import org.eclipse.jetty.server.Request
import org.eclipse.jetty.server.Response
import org.eclipse.jetty.server.Server
import org.eclipse.jetty.server.ServerConnector
import org.eclipse.jetty.server.handler.GracefulHandler
import org.eclipse.jetty.util.Callback
import org.eclipse.jetty.util.thread.QueuedThreadPool
import org.khorum.oss.spektr.utils.Loggable
import java.nio.ByteBuffer
import java.time.Duration
import java.util.concurrent.Executors

/**
 * Serves Spektr on Jetty 12's core API: HTTP/1.1 and cleartext HTTP/2 (h2c) on one port, each
 * request handled on its own virtual thread so routes can block.
 */
class JettyBackend(private val stopTimeout: Duration = DEFAULT_STOP_TIMEOUT) : HttpBackend, Loggable {
    @Volatile
    private var server: Server? = null

    override fun start(port: Int, dispatcher: Dispatcher): Int {
        check(server == null) { "The server is already running" }
        val threads = QueuedThreadPool().apply {
            name = "spektr"
            virtualThreadsExecutor = Executors.newVirtualThreadPerTaskExecutor()
        }
        val jetty = Server(threads)
        val config = HttpConfiguration().apply {
            sendServerVersion = false
            sendXPoweredBy = false
            // Mock paths may hold encoded slashes and other characters the stricter modes refuse.
            uriCompliance = UriCompliance.LEGACY
        }
        val connector = ServerConnector(jetty, HttpConnectionFactory(config), HTTP2CServerConnectionFactory(config))
        connector.port = port
        jetty.addConnector(connector)
        jetty.handler = GracefulHandler(DispatchHandler(dispatcher))
        jetty.stopTimeout = stopTimeout.toMillis()
        jetty.setStopAtShutdown(false)
        jetty.start()
        server = jetty
        return connector.localPort
    }

    override fun stop() {
        val jetty = server ?: return
        server = null
        jetty.stop()
    }

    private class DispatchHandler(private val dispatcher: Dispatcher) : Handler.Abstract() {
        override fun handle(request: Request, response: Response, callback: Callback): Boolean {
            val uri = request.httpURI
            val headers = LinkedHashMap<String, MutableList<String>>()
            request.headers.forEach { field ->
                headers.entries.firstOrNull { it.key.equals(field.name, ignoreCase = true) }
                    ?.value?.add(field.value)
                    ?: headers.put(field.name, mutableListOf(field.value))
            }
            val spektrRequest = SpektrRequest(
                method = request.method,
                rawPath = uri.path ?: "/",
                rawQuery = uri.query,
                headers = headers,
                bodySource = { Content.Source.asInputStream(request) }
            )
            val result = dispatcher.dispatch(spektrRequest)
            response.status = result.status
            result.headers.forEach { (name, value) -> response.headers.add(name, value) }
            val body = result.body
            if (body == null || request.method == HEAD) {
                if (body != null) response.headers.put(HttpHeader.CONTENT_LENGTH, body.size.toLong())
                callback.succeeded()
            } else {
                response.write(true, ByteBuffer.wrap(body), callback)
            }
            return true
        }
    }

    companion object {
        val DEFAULT_STOP_TIMEOUT: Duration = Duration.ofSeconds(30)
        private const val HEAD = "HEAD"
    }
}
