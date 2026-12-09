import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    kotlin("jvm")
    kotlin("plugin.spring")
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

buildscript {
    dependencies {
        classpath(libs.jakarta.xml.bind.api)
        classpath(libs.jaxb.runtime)
    }
}

dependencies {
    implementation(libs.spektr.dsl)
    implementation(project(":examples:common"))
    implementation(libs.spring.boot.starter.actuator)
    implementation(libs.spring.boot.starter.web.services)
    implementation(libs.spring.boot.starter.webflux)
    implementation(libs.kotlinx.coroutines.reactor)
    implementation(libs.jakarta.xml.bind.api)
    implementation(libs.jaxb.runtime)
    implementation(libs.wsdl4j)
    implementation(libs.kotlin.reflect)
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

        process.inputStream.read().toString().isEmpty()
    }
}

// Task to prepare test environment (build image + JARs)
tasks.register("prepareTestEnv") {
    group = "verification"
    description = "Prepares test environment: builds Docker image and test-api JARs"
    dependsOn("buildSpektrImage")
    dependsOn(":examples:ghost-book:test-api:jar")
}

tasks.test {
    useJUnitPlatform()
    dependsOn("prepareTestEnv")
}

// Task to generate XSD from JAXB-annotated Kotlin classes
tasks.register<JavaExec>("generateXsd") {
    description = "Generates XSD schema from JAXB-annotated Ghost classes"
    group = "build"

    dependsOn(":examples:common:classes")

    mainClass.set("org.khorum.oss.spekter.examples.common.XsdGeneratorKt")
    classpath = project(":examples:common").sourceSets["main"].runtimeClasspath +
        configurations["runtimeClasspath"]

    args = listOf(
        file("src/main/resources/xsd/ghosts.xsd").absolutePath
    )
}

// Generate XSD before processing resources
// Note: Temporarily disabled due to JAXB annotation issues in domain classes
// tasks.processResources {
//     dependsOn("generateXsd")
// }