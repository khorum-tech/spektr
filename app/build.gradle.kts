import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm
import com.vanniktech.maven.publish.SourcesJar

val spektrVersion: String by rootProject.extra

plugins {
    kotlin("jvm")
    application
    id("org.jetbrains.dokka")
    id("org.jetbrains.dokka-javadoc")
    id("com.vanniktech.maven.publish")
    id("com.google.cloud.tools.jib")
    id("org.jetbrains.kotlinx.kover")
}

version = spektrVersion

val spektrMainClass = "org.khorum.oss.spektr.SpektrApplicationKt"

dependencies {
    implementation(libs.spektr.dsl)
    implementation(libs.jetty.server)
    implementation(libs.jetty.http2.server)
    implementation(platform(libs.jackson.bom))
    implementation(libs.jackson.module.kotlin)
    implementation(libs.kotlin.reflect)
    implementation(libs.snakeyaml.engine)
    runtimeOnly(libs.logback.classic)
}

application {
    mainClass.set(spektrMainClass)
}

// Maven Central publishes the plain library jar. The container image (jib below) and the
// application distribution (installDist, used by the Dockerfile) are the ways to run Spektr.

mavenPublishing {
    configure(
        KotlinJvm(
            javadocJar = JavadocJar.Dokka("dokkaGeneratePublicationJavadoc"),
            sourcesJar = SourcesJar.Sources(),
        )
    )

    coordinates("org.khorum.oss.spektr", "spektr-app", spektrVersion)

    // Upload, wait for Central Portal validation, then release. Needs the
    // mavenCentralUsername / mavenCentralPassword Gradle properties (Portal user token).
    publishToMavenCentral(automaticRelease = true)

    // Central requires signatures. Sign only when a key is supplied (CI passes it as
    // ORG_GRADLE_PROJECT_signingInMemoryKey), so publishToMavenLocal works without one.
    if (!providers.gradleProperty("signingInMemoryKey").orNull.isNullOrBlank()) {
        signAllPublications()
    }

    pom {
        name.set("Spektr App")
        description.set("An application for mocking out APIs.")
        url.set("https://github.com/khorum-tech/spektr")

        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/license/mit")
            }
        }

        developers {
            developer {
                id.set("khorum-tech")
                name.set("Khorum")
                organization.set("Khorum")
                organizationUrl.set("https://github.com/khorum-tech")
            }
        }

        scm {
            url.set("https://github.com/khorum-tech/spektr")
            connection.set("scm:git:https://github.com/khorum-tech/spektr.git")
            developerConnection.set("scm:git:ssh://git@github.com/khorum-tech/spektr.git")
        }
    }
}

tasks.test {
    useJUnitPlatform()
}

jib {
    from {
        // Distroless: Java 21 on Debian with no shell or package manager, so the image carries
        // few OS packages to patch. Needs no registry login, unlike Docker Hardened Images.
        image = "gcr.io/distroless/java21-debian12:nonroot"
        platforms {
            platform {
                architecture = "amd64"
                os = "linux"
            }
            platform {
                architecture = "arm64"
                os = "linux"
            }
        }
    }
    to {
        // Only the version tag is pushed (an image without a tag would also push "latest"). The release
        // workflow tests the pushed image by digest and then points "latest" at that same digest.
        image = "docker.io/khorum/spektr:$version"
        auth {
            username = propertyOrEnv("docker-registry.username", "DOCKER_REGISTRY_USERNAME")
            password = propertyOrEnv("docker-registry.token", "DOCKER_REGISTRY_TOKEN")
        }
    }
    container {
        mainClass = spektrMainClass
        // Run as the base image's unprivileged "nobody" user. Mounted JAR directories only need to be readable;
        // uploads (when the admin API is on) go to java.io.tmpdir, which that user can write.
        user = "65534:65534"
        ports = listOf("8080")
        environment = mapOf(
            "ENDPOINT_JARS_DIR" to "/app/endpoint-jars"
        )
        creationTime.set("USE_CURRENT_TIMESTAMP")
    }
    extraDirectories {
        paths {
            path {
                setFrom("src/main/jib")
                into = "/"
            }
        }
    }
}

/** Reads a Gradle property, falling back to an environment variable. */
fun propertyOrEnv(property: String, env: String): String? =
    findProperty(property)?.toString() ?: System.getenv(env)
