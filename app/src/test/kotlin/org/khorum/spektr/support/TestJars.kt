package org.khorum.spektr.support

import org.khorum.oss.spektr.dsl.EndpointModule
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import java.util.zip.ZipFile

/** Builds small JARs for loader and upload tests. */
object TestJars {
    /**
     * The endpoint JARs the app tests load: the ghost-book and haunted-house-tracker mocks from
     * khorum-tech/spektr-examples, kept here as fixtures.
     */
    val exampleJarDir: Path = Path.of("src/test/endpoint-jars")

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

    /** A copy of [source] with one extra entry, so it holds the same endpoints but different bytes. */
    fun copyWithExtraEntry(source: Path, target: Path, marker: String = "copy"): Path {
        ZipFile(source.toFile()).use { zip ->
            JarOutputStream(Files.newOutputStream(target)).use { out ->
                zip.entries().asSequence().forEach { entry ->
                    out.putNextEntry(JarEntry(entry.name))
                    zip.getInputStream(entry).use { it.copyTo(out) }
                    out.closeEntry()
                }
                out.putNextEntry(JarEntry("spektr-test-marker.txt"))
                out.write(marker.toByteArray())
                out.closeEntry()
            }
        }
        return target
    }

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
