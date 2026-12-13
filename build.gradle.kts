plugins {
	alias(libs.plugins.kotlin.jvm)
	alias(libs.plugins.kotlin.spring) apply false
	alias(libs.plugins.spring.boot) apply false
	alias(libs.plugins.spring.dependency.management) apply false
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

tasks.jar { enabled = false }

repositories {
	mavenCentral()
}

subprojects {
	apply(plugin = "kotlin")

	// Only the example apps are Spring Boot applications; the Spektr app runs on its own Jetty server.
	val springExample = path.startsWith(":examples")
	if (springExample) {
		apply(plugin = "org.jetbrains.kotlin.plugin.spring")
		apply(plugin = "org.springframework.boot")
		apply(plugin = "io.spring.dependency-management")

		// Keep the examples on the same Jackson line as the app (version in gradle/libs.versions.toml).
		ext["jackson-bom.version"] = rootProject.libs.versions.jackson.get()
	}

	repositories {
		mavenCentral()
	}

	// Shared by every module, so the module build files don't repeat them.
	dependencies {
		if (!springExample) {
			// The examples get these versions from the Spring Boot BOM.
			testImplementation(platform(rootProject.libs.junit.bom))
			testImplementation(platform(rootProject.libs.kotlinx.coroutines.bom))
		}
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