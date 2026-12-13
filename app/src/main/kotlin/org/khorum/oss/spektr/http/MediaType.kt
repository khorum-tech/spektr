package org.khorum.oss.spektr.http

/** A parsed `Content-Type` value: `type/subtype` in lower case and its parameters, names in lower case. */
data class MediaType(val type: String, val subtype: String, val parameters: Map<String, String> = emptyMap()) {

    val mimeType: String get() = "$type/$subtype"

    fun parameter(name: String): String? = parameters[name.lowercase()]

    fun isA(mimeType: String): Boolean = this.mimeType == mimeType.lowercase()

    companion object {
        /** Parses a header value, or returns null when it isn't a media type. */
        fun parse(value: String): MediaType? {
            val parts = value.split(';')
            val mime = parts.first().trim().lowercase()
            val slash = mime.indexOf('/')
            if (slash <= 0 || slash == mime.length - 1) return null
            val parameters = parts.drop(1).mapNotNull { param ->
                val eq = param.indexOf('=')
                if (eq <= 0) null
                else param.substring(0, eq).trim().lowercase() to param.substring(eq + 1).trim().trim('"')
            }.toMap()
            return MediaType(mime.substring(0, slash), mime.substring(slash + 1), parameters)
        }
    }
}
