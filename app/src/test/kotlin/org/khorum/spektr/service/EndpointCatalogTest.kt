package org.khorum.spektr.service

import org.junit.jupiter.api.Test
import org.khorum.oss.spektr.service.EndpointCatalog
import org.khorum.oss.spektr.service.EndpointGeneration
import java.io.Closeable
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EndpointCatalogTest {

    private class CountingLoader : Closeable {
        val closes = AtomicInteger()
        override fun close() {
            closes.incrementAndGet()
        }
    }

    @Test
    fun `publish serves the new generation and closes an idle previous one`() {
        val catalog = EndpointCatalog()
        val loader = CountingLoader()
        val first = EndpointGeneration(1, emptyList(), emptyList(), loader)
        catalog.publish(first)

        val second = EndpointGeneration(2, emptyList(), emptyList())
        assertSame(first, catalog.publish(second))

        assertSame(second, catalog.current())
        assertTrue(first.closed)
        assertEquals(1, loader.closes.get())
    }

    @Test
    fun `a generation in use stays open until it is released`() {
        val catalog = EndpointCatalog()
        val loader = CountingLoader()
        catalog.publish(EndpointGeneration(1, emptyList(), emptyList(), loader))

        val inUse = catalog.acquire()
        catalog.publish(EndpointGeneration(2, emptyList(), emptyList()))
        assertFalse(inUse.closed)
        assertEquals(0, loader.closes.get())

        inUse.release()
        assertTrue(inUse.closed)
        assertEquals(1, loader.closes.get())
    }

    @Test
    fun `acquire skips a closed generation`() {
        val catalog = EndpointCatalog()
        val closed = EndpointGeneration(1, emptyList(), emptyList())
        catalog.publish(closed)
        catalog.publish(EndpointGeneration(2, emptyList(), emptyList()))

        assertFalse(closed.tryAcquire())
        val acquired = catalog.acquire()
        assertEquals(2, acquired.id)
        acquired.release()
    }
}
