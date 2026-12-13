package org.khorum.oss.spektr.config

import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

/** Thrown when Spektr's settings can't be read. Startup stops with its message. */
class ConfigException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Where settings come from, highest precedence first:
 *
 * 1. command-line arguments, `--spektr.admin.enabled=true`
 * 2. Java system properties, `-Dspektr.admin.enabled=true`
 * 3. environment variables: the key in upper case with `.` as `_` and `-` removed
 *    (`SPEKTR_ADMIN_ENABLED`, `SPEKTR_ADMIN_MAXUPLOADSIZE`), the same with `-` as `_`, or a named alias
 *    such as `ENDPOINT_JARS_DIR`
 * 4. the config file named by `spektr.config.file` (`SPEKTR_CONFIG_FILE`), YAML or `.properties`
 */
class ConfigSource private constructor(
    private val args: Map<String, String>,
    private val env: Map<String, String>,
    private val systemProperties: Map<String, String>,
    private val file: Map<String, String>
) {
    /** The value of [key], or null when nothing sets it. [aliases] are extra environment variable names. */
    fun string(key: String, vararg aliases: String): String? =
        args[key]
            ?: systemProperties[key]
            ?: envNames(key, aliases).firstNotNullOfOrNull { env[it] }
            ?: file[key]

    fun boolean(key: String, vararg aliases: String): Boolean? = string(key, *aliases)?.let { value ->
        when (value.trim().lowercase()) {
            "true" -> true
            "false" -> false
            else -> throw ConfigException("$key must be true or false, not '$value'")
        }
    }

    fun int(key: String, vararg aliases: String): Int? = string(key, *aliases)?.let { value ->
        value.trim().toIntOrNull() ?: throw ConfigException("$key must be a whole number, not '$value'")
    }

    fun dataSize(key: String, vararg aliases: String): DataSize? = string(key, *aliases)?.let { value ->
        try {
            DataSize.parse(value)
        } catch (e: IllegalArgumentException) {
            throw ConfigException("$key: ${e.message}", e)
        }
    }

    /** A comma-separated list. */
    fun list(key: String, vararg aliases: String): List<String>? =
        string(key, *aliases)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }

    companion object {
        private const val ARG_PREFIX = "--"
        private const val CONFIG_FILE_KEY = "spektr.config.file"

        fun of(
            args: Array<String> = emptyArray(),
            env: Map<String, String> = emptyMap(),
            systemProperties: Map<String, String> = emptyMap()
        ): ConfigSource {
            val parsedArgs = parseArgs(args)
            val withoutFile = ConfigSource(parsedArgs, env, systemProperties, emptyMap())
            val file = withoutFile.string(CONFIG_FILE_KEY)?.takeIf { it.isNotBlank() }
                ?.let { readFile(Path.of(it.trim())) }
                ?: emptyMap()
            return ConfigSource(parsedArgs, env, systemProperties, file)
        }

        /** Reads `--key=value` arguments. Other arguments are ignored. */
        internal fun parseArgs(args: Array<String>): Map<String, String> = args
            .filter { it.startsWith(ARG_PREFIX) && it.contains('=') }
            .associate { it.removePrefix(ARG_PREFIX).substringBefore('=') to it.substringAfter('=') }

        internal fun envNames(key: String, aliases: Array<out String>): List<String> {
            val upper = key.uppercase().replace('.', '_')
            return (listOf(upper.replace("-", ""), upper.replace('-', '_')) + aliases).distinct()
        }

        /** Reads a YAML or `.properties` file into dotted keys. */
        internal fun readFile(path: Path): Map<String, String> {
            if (!Files.isRegularFile(path)) throw ConfigException("The config file $path does not exist")
            val text = try {
                Files.readString(path)
            } catch (e: java.io.IOException) {
                throw ConfigException("The config file $path could not be read", e)
            }
            return if (path.fileName.toString().endsWith(".properties")) {
                Properties().apply { load(text.reader()) }.let { props ->
                    props.stringPropertyNames().associateWith { props.getProperty(it) }
                }
            } else {
                flattenYaml(path, text)
            }
        }

        @Suppress("TooGenericExceptionCaught") // The YAML parser reports bad input with several exception types.
        private fun flattenYaml(path: Path, text: String): Map<String, String> {
            val document = try {
                Load(LoadSettings.builder().build()).loadFromString(text)
            } catch (e: RuntimeException) {
                throw ConfigException("The config file $path is not valid YAML: ${e.message}", e)
            }
            return buildMap { flatten("", document, this) }
        }

        private fun flatten(prefix: String, value: Any?, into: MutableMap<String, String>) {
            when (value) {
                null -> Unit
                is Map<*, *> -> value.forEach { (k, v) -> flatten(join(prefix, k.toString()), v, into) }
                is List<*> -> into[prefix] = value.joinToString(",")
                else -> into[prefix] = value.toString()
            }
        }

        private fun join(prefix: String, key: String) = if (prefix.isEmpty()) key else "$prefix.$key"
    }
}
