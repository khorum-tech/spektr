import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    kotlin("jvm")
    kotlin("plugin.spring")
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

dependencies {
    implementation(libs.spektr.dsl)
    implementation(project(":examples:common"))
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.webflux)
    implementation(libs.spring.ws.core)
    implementation(libs.jakarta.xml.bind.api)
    implementation(libs.jaxb.runtime)
    implementation(libs.reactor.kotlin.extensions)
    implementation(libs.kotlin.reflect)
    implementation(libs.kotlinx.coroutines.reactor)
    implementation(libs.jackson.annotations)
    implementation(libs.jackson.module.kotlin)

    annotationProcessor(libs.spring.boot.configuration.processor)

    testImplementation(libs.spektr.test)
    testImplementation(libs.spring.boot.starter.actuator.test)
    testImplementation(libs.spring.boot.starter.webflux.test)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.testcontainers)
    testImplementation(libs.testcontainers.junit.jupiter)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.reactor.test)
}

val compileKotlin: KotlinCompile by tasks

compileKotlin.compilerOptions {
    freeCompilerArgs.set(listOf("-Xannotation-default-target=param-property"))
}

// Task to build the Spektr Docker image
tasks.register<Exec>("buildSpektrImage") {
    group = "docker"
    description = "Builds the spektr:local Docker image"
    workingDir = rootProject.projectDir
    commandLine("docker", "build", "-t", "spektr:local", ".")

    onlyIf {
        val process = ProcessBuilder("docker", "images", "-q", "spektr:local")
            .redirectErrorStream(true)
            .start()

        val output = process.inputStream.bufferedReader().readText()
        process.waitFor()
        output.isBlank()
    }
}

// Task to prepare test environment (build image + JARs)
tasks.register("prepareTestEnv") {
    group = "verification"
    description = "Prepares test environment: builds Docker image and test-api JARs"
    dependsOn("buildSpektrImage")
    dependsOn(":examples:haunted-house-tracker:test-api:jar")
    dependsOn(":examples:ghost-book:test-api:jar")
}

tasks.test {
    useJUnitPlatform()
    dependsOn("prepareTestEnv")
}