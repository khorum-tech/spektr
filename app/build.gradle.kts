import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm
import com.vanniktech.maven.publish.SourcesJar
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

val spektrVersion: String by rootProject.extra

plugins {
    kotlin("jvm") version "2.3.0"
    kotlin("plugin.spring") version "2.3.0"
    id("org.springframework.boot") version "4.1.0-M1"
    id("io.spring.dependency-management") version "1.1.7"
    id("org.jetbrains.dokka")
    id("org.jetbrains.dokka-javadoc")
    id("com.vanniktech.maven.publish")
    id("com.google.cloud.tools.jib")
    id("org.jetbrains.kotlinx.kover")
}

version = spektrVersion

dependencies {
    implementation(libs.spektr.dsl)

    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-webservices")

    implementation("io.projectreactor.kotlin:reactor-kotlin-extensions")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")

    implementation("org.jetbrains.kotlin:kotlin-scripting-jsr223")
    implementation("org.jetbrains.kotlin:kotlin-compiler-embeddable")

    implementation("org.jetbrains.kotlin:kotlin-scripting-jvm-host")

    implementation("tools.jackson.module:jackson-module-kotlin")

    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")

    implementation("io.github.microutils:kotlin-logging:4.0.0-beta-2")

    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webflux-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webservices-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test")
    testImplementation("org.mockito.kotlin:mockito-kotlin:5.4.0")
    testImplementation("io.projectreactor:reactor-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

val compileKotlin: KotlinCompile by tasks

compileKotlin.compilerOptions {
    freeCompilerArgs.set(listOf("-Xannotation-default-target=param-property"))
}


// Maven Central publishes the plain library jar as the main artifact; the runnable
// Spring Boot jar keeps a "boot" classifier so the two don't write the same file.
// The container image (jib below) is still the way to run Spektr.
tasks.jar {
    archiveClassifier.set("")
}

tasks.bootJar {
    archiveClassifier.set("boot")
}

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
        image = "eclipse-temurin:21-jre-alpine"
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
        image = "docker.io/khorum/spektr"
        tags = setOf("latest", version.toString())
        auth {
            username = propertyOrEnv("docker-registry.username", "DOCKER_REGISTRY_USERNAME")
            password = propertyOrEnv("docker-registry.token", "DOCKER_REGISTRY_TOKEN")
        }
    }
    container {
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
