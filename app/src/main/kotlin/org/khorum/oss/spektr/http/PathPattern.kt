package org.khorum.oss.spektr.http

/** Thrown when an endpoint path is not a valid pattern. */
class PathPatternException(message: String) : IllegalArgumentException(message)

/**
 * A compiled endpoint path pattern, matched against a request's decoded path segments.
 *
 * The syntax and matching follow Spring's `PathPattern`, which Spektr used before:
 * - `/users/{id}` captures one non-empty segment; `{id:[0-9]+}` also has to match the regex
 * - `*` matches one segment (non-empty unless it is the last), `?` one character within a segment,
 *   and both can mix with literals and variables, as in `/files/{name}.json` or `img-*.png`
 * - a final `**` segment matches zero or more remaining segments; a final `{*rest}` segment also
 *   captures them as `/a/b` (or "" when there are none)
 * - matching is case-sensitive, and a trailing slash must match: `/a` does not match `/a/`
 */
class PathPattern private constructor(val pattern: String, private val elements: List<Element>) {

    /** Path variables when [segments] match, otherwise null. */
    fun match(segments: List<String>): Map<String, String>? {
        val variables = LinkedHashMap<String, String>()
        elements.forEachIndexed { index, element ->
            when (element) {
                is Element.Rest -> {
                    val rest = segments.drop(index)
                    element.name?.let { variables[it] = if (rest.isEmpty()) "" else "/" + rest.joinToString("/") }
                    return variables
                }
                is Element.Segment -> {
                    val segment = segments.getOrNull(index) ?: return null
                    val captured = element.capture(segment, last = index == elements.lastIndex) ?: return null
                    variables.putAll(captured)
                }
            }
        }
        return if (segments.size == elements.size) variables else null
    }

    fun matches(segments: List<String>): Boolean = match(segments) != null

    override fun toString(): String = pattern

    private sealed interface Element {
        /** One path segment; [capture] gives its variables when it matches, otherwise null. */
        sealed interface Segment : Element {
            fun capture(segment: String, last: Boolean): Map<String, String>?
        }

        data class Literal(val text: String) : Segment {
            override fun capture(segment: String, last: Boolean): Map<String, String>? =
                if (segment == text) emptyMap() else null
        }

        /** A segment that is only `*`. */
        data object Wildcard : Segment {
            override fun capture(segment: String, last: Boolean): Map<String, String>? =
                if (last || segment.isNotEmpty()) emptyMap() else null
        }

        /** A segment that is only `{name}` or `{name:regex}`. */
        data class Capture(val name: String, val regex: Regex?) : Segment {
            override fun capture(segment: String, last: Boolean): Map<String, String>? = when {
                segment.isEmpty() -> null
                regex != null && !regex.matches(segment) -> null
                else -> mapOf(name to segment)
            }
        }

        /** A segment mixing literals with `*`, `?` and variables. */
        data class Mixed(val regex: Regex, val names: List<String>) : Segment {
            override fun capture(segment: String, last: Boolean): Map<String, String>? {
                val result = regex.matchEntire(segment) ?: return null
                return names.withIndex().associate { (i, name) -> name to result.groups["$GROUP$i"]?.value.orEmpty() }
            }
        }

        /** `**` or `{*name}` at the end of the pattern. */
        data class Rest(val name: String?) : Element
    }

    companion object {
        private val CAPTURE = Regex("^\\{([A-Za-z_][\\w.-]*)(?::(.+))?}$")
        private const val GROUP = "spektrvar"
        private val REST_CAPTURE = Regex("^\\{\\*([A-Za-z_][\\w.-]*)}$")

        /** Compiles [pattern]. A missing leading slash is added. */
        fun compile(pattern: String): PathPattern {
            val normalized = if (pattern.startsWith("/")) pattern else "/$pattern"
            val segments = splitSegments(normalized.removePrefix("/"))
            val elements = segments.mapIndexed { index, segment ->
                val element = parseSegment(segment, normalized)
                if (element is Element.Rest && index != segments.lastIndex) {
                    throw PathPatternException("'$normalized': ** and {*name} are only allowed at the end")
                }
                element
            }
            return PathPattern(normalized, elements)
        }

        /** Splits on `/`, but not inside `{...}`, so a regex can contain a slash. */
        private fun splitSegments(path: String): List<String> {
            val segments = mutableListOf<String>()
            val current = StringBuilder()
            var depth = 0
            path.forEach { ch ->
                when {
                    ch == '{' -> { depth++; current.append(ch) }
                    ch == '}' -> { depth--; current.append(ch) }
                    ch == '/' && depth == 0 -> { segments.add(current.toString()); current.clear() }
                    else -> current.append(ch)
                }
            }
            segments.add(current.toString())
            return segments
        }

        private fun parseSegment(segment: String, pattern: String): Element {
            CAPTURE.matchEntire(segment)?.let { match ->
                val regex = match.groupValues[2].takeIf { it.isNotEmpty() }?.let { compileRegex(it, pattern) }
                return Element.Capture(match.groupValues[1], regex)
            }
            REST_CAPTURE.matchEntire(segment)?.let { return Element.Rest(it.groupValues[1]) }
            return when {
                segment == "**" -> Element.Rest(null)
                segment == "*" -> Element.Wildcard
                segment.any { it == '*' || it == '?' || it == '{' || it == '}' } -> mixed(segment, pattern)
                else -> Element.Literal(segment)
            }
        }

        private fun mixed(segment: String, pattern: String): Element {
            val regex = StringBuilder()
            val names = mutableListOf<String>()
            var i = 0
            while (i < segment.length) {
                when (val ch = segment[i]) {
                    '*' -> { regex.append(".*"); i++ }
                    '?' -> { regex.append('.'); i++ }
                    '{' -> {
                        val end = closingBrace(segment, i)
                            ?: throw PathPatternException("'$pattern' has an unclosed '{' in '$segment'")
                        val variable = segment.substring(i + 1, end)
                        val name = variable.substringBefore(':')
                        if (name.isEmpty() || name.startsWith("*")) {
                            throw PathPatternException("'$pattern' has an invalid variable '{$variable}'")
                        }
                        val inner = if (':' in variable) variable.substringAfter(':') else ".*"
                        compileRegex(inner, pattern)
                        regex.append("(?<").append(GROUP).append(names.size).append('>').append(inner).append(')')
                        names.add(name)
                        i = end + 1
                    }
                    '}' -> throw PathPatternException("'$pattern' has an unmatched '}' in '$segment'")
                    else -> { regex.append(Regex.escape(ch.toString())); i++ }
                }
            }
            return Element.Mixed(Regex(regex.toString()), names)
        }

        private fun closingBrace(segment: String, open: Int): Int? {
            var depth = 0
            for (i in open until segment.length) {
                when (segment[i]) {
                    '{' -> depth++
                    '}' -> if (--depth == 0) return i
                }
            }
            return null
        }

        private fun compileRegex(regex: String, pattern: String): Regex = try {
            Regex(regex)
        } catch (e: java.util.regex.PatternSyntaxException) {
            throw PathPatternException("'$pattern' has an invalid regex '$regex': ${e.description}")
        }
    }
}
