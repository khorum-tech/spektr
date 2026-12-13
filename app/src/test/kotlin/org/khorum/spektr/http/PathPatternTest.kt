package org.khorum.spektr.http

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.khorum.oss.spektr.http.PathPattern
import org.khorum.oss.spektr.http.PathPatternException
import org.khorum.oss.spektr.http.SpektrRequest
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PathPatternTest {

    private fun match(pattern: String, path: String): Map<String, String>? =
        PathPattern.compile(pattern).match(SpektrRequest.decodeSegments(path))

    @Test
    fun `literal paths match exactly, case and trailing slash included`() {
        assertEquals(emptyMap(), match("/houses", "/houses"))
        assertNull(match("/houses", "/Houses"))
        assertNull(match("/houses", "/houses/"))
        assertNull(match("/houses/", "/houses"))
        assertNull(match("/houses", "/houses/1"))
        assertEquals(emptyMap(), match("/", "/"))
    }

    @Test
    fun `variables capture one decoded segment`() {
        assertEquals(mapOf("id" to "7"), match("/houses/{id}", "/houses/7"))
        assertEquals(mapOf("id" to "a b"), match("/houses/{id}", "/houses/a%20b"))
        assertEquals(mapOf("id" to "a/b"), match("/houses/{id}", "/houses/a%2Fb"))
        assertNull(match("/houses/{id}", "/houses/"))
        assertNull(match("/houses/{id}", "/houses/7/rooms"))
    }

    @Test
    fun `matrix parameters are not part of a segment`() {
        assertEquals(mapOf("id" to "7"), match("/houses/{id}", "/houses/7;color=red"))
    }

    @Test
    fun `regex variables must match the whole segment`() {
        assertEquals(mapOf("id" to "42"), match("/houses/{id:[0-9]+}", "/houses/42"))
        assertNull(match("/houses/{id:[0-9]+}", "/houses/42a"))
    }

    @Test
    fun `wildcards and variables mix with literals in a segment`() {
        assertEquals(mapOf("name" to "report"), match("/files/{name}.json", "/files/report.json"))
        assertEquals(emptyMap(), match("/img/*.png", "/img/cat.png"))
        assertNull(match("/img/*.png", "/img/cat.gif"))
        assertEquals(emptyMap(), match("/v?/houses", "/v2/houses"))
        assertNull(match("/v?/houses", "/v10/houses"))
    }

    @Test
    fun `a star segment matches one segment`() {
        assertEquals(emptyMap(), match("/houses/*/rooms", "/houses/7/rooms"))
        assertNull(match("/houses/*/rooms", "/houses/rooms"))
    }

    @Test
    fun `a final double star matches any remaining segments`() {
        assertEquals(emptyMap(), match("/static/**", "/static"))
        assertEquals(emptyMap(), match("/static/**", "/static/a/b/c"))
        assertNull(match("/static/**", "/other/a"))
    }

    @Test
    fun `a final capture-all variable captures the rest`() {
        assertEquals(mapOf("rest" to "/a/b"), match("/files/{*rest}", "/files/a/b"))
        assertEquals(mapOf("rest" to ""), match("/files/{*rest}", "/files"))
    }

    @Test
    fun `invalid patterns are refused`() {
        listOf("/a/**/b", "/a/{*rest}/b", "/a/{id", "/a/{}").forEach { pattern ->
            assertThrows<PathPatternException>(pattern) { PathPattern.compile(pattern) }
        }
    }
}
