plugins {
	alias(libs.plugins.kotlin.jvm)
	alias(libs.plugins.kotlin.spring)
	alias(libs.plugins.spring.boot)
	alias(libs.plugins.spring.dependency.management)
	alias(libs.plugins.detekt)
	alias(libs.plugins.dokka) apply false
	alias(libs.plugins.dokka.javadoc) apply false
	alias(libs.plugins.kover)
	alias(libs.plugins.sonarqube)
	alias(libs.plugins.maven.publish) apply false
	alias(libs.plugins.spektr) apply false
	alias(libs.plugins.jib) apply false
}

group = "org.khorum.oss"

extra["spektrVersion"] = file("app/VERSION").readText().trim()

// Root project is not a Spring Boot application
tasks.bootJar { enabled = false }
tasks.jar { enabled = false }

repositories {
	mavenCentral()
}

subprojects {
	apply(plugin = "kotlin")
	apply(plugin = "org.jetbrains.kotlin.plugin.spring")
	apply(plugin = "org.springframework.boot")
	apply(plugin = "io.spring.dependency-management")

	// Override jackson-bom to fix GHSA-72hv-8253-57qq (async parser DoS)
	ext["jackson-bom.version"] = rootProject.libs.versions.jackson.bom.get()

	repositories {
		mavenCentral()
	}

	// Shared by every module, so the module build files don't repeat them.
	dependencies {
		implementation(rootProject.libs.kotlin.logging)

		testImplementation(rootProject.libs.kotlin.test.junit5)
		testImplementation(rootProject.libs.kotlinx.coroutines.test)

		testRuntimeOnly(rootProject.libs.junit.platform.launcher)
	}

	java {
		toolchain {
			languageVersion = JavaLanguageVersion.of(21)
		}
	}
}

// The root Kover report covers the app module, which is what SonarCloud measures.
dependencies {
	kover(project(":app"))
}

detekt {
	buildUponDefaultConfig = true
	allRules = false
	config.setFrom(files("$rootDir/detekt.yml"))
	baseline = file("$rootDir/detekt-baseline.xml")
	parallel = true
}

sonar {
	properties {
		property("sonar.projectKey", "khorum-oss_spektr")
		property("sonar.organization", "khorum-oss")
		property("sonar.host.url", "https://sonarcloud.io")
		property("sonar.coverage.jacoco.xmlReportPaths",
			"${layout.buildDirectory.get()}/reports/kover/report.xml")
		// The examples are sample apps with no unit tests, so they are left out of coverage.
		property("sonar.coverage.exclusions", "examples/**")
	}
}