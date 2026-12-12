package org.khorum.spektr.support

import org.khorum.oss.spektr.dsl.EndpointModule
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/** Builds small JARs for loader and upload tests. */
object TestJars {
    /** The example endpoint JARs the app tests load. */
    val exampleJarDir: Path = Path.of("../examples/docker/endpoint-jars")

    val exampleJar: Path
        get() = Files.list(exampleJarDir).use { files ->
            files.filter { it.fileName.toString().startsWith("haunted-house-tracker") && it.toString().endsWith(".jar") }
                .findFirst().orElseThrow()
        }

    /** A JAR whose service file names a module class that isn't in it. */
    fun brokenModuleJar(target: Path): Path =
        jar(target, mapOf(SERVICE_ENTRY to "org.example.MissingModule\n"))

    /** A JAR with a class-like entry but no EndpointModule service file. */
    fun jarWithoutServiceEntry(target: Path): Path =
        jar(target, mapOf("org/example/Something.txt" to "not a module"))

    fun jar(target: Path, entries: Map<String, String>): Path {
        JarOutputStream(Files.newOutputStream(target)).use { out ->
            entries.forEach { (name, content) ->
                out.putNextEntry(JarEntry(name))
                out.write(content.toByteArray())
                out.closeEntry()
            }
        }
        return target
    }

    private val SERVICE_ENTRY = "META-INF/services/${EndpointModule::class.java.name}"
}
