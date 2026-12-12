package org.khorum.oss.spektr

import org.khorum.oss.spektr.config.ConfigException
import org.khorum.oss.spektr.config.SpektrProperties
import org.khorum.oss.spektr.server.SpektrServer
import kotlin.system.exitProcess

/**
 * Starts Spektr. Settings come from `--key=value` arguments, system properties, environment
 * variables and an optional config file; see [org.khorum.oss.spektr.config.ConfigSource].
 */
fun main(args: Array<String>) {
    val server = try {
        SpektrServer(SpektrProperties.load(args)).start()
    } catch (e: ConfigException) {
        startupFailed(e.message)
    } catch (e: IllegalStateException) {
        startupFailed(e.message)
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        // For example the port is taken. Exit rather than leave the server's threads running.
        e.printStackTrace()
        startupFailed(e.message)
    }
    Runtime.getRuntime().addShutdownHook(Thread({ server.stop() }, "spektr-shutdown"))
}

private fun startupFailed(message: String?): Nothing {
    System.err.println("Spektr could not start: $message")
    exitProcess(1)
}
