package org.khorum.oss.spektr.utils

import mu.two.KLogger
import mu.two.KLogging
import java.util.concurrent.ConcurrentHashMap

private val K_LOGGING = KLogging()

private val LOG_MAP = ConcurrentHashMap<String, KLogger>()

/** Gives a class a logger named after its fully qualified name, so `SPEKTR_LOG_LEVEL` applies to it. */
interface Loggable {
    val log: KLogger
        get() {
            val name = this::class.java.name
            return LOG_MAP.getOrPut(name) { K_LOGGING.logger(name) }
        }
}
