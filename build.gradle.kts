plugins {
	alias(libs.plugins.kotlin.jvm)
	alias(libs.plugins.detekt)
	alias(libs.plugins.dokka) apply false
	alias(libs.plugins.dokka.javadoc) apply false
	alias(libs.plugins.kover)
	alias(libs.plugins.sonarqube)
	alias(libs.plugins.maven.publish) apply false
	alias(libs.plugins.jib) apply false
}

group = "org.khorum.oss"

extra["spektrVersion"] = file("app/VERSION").readText().trim()

tasks.jar { enabled = false }

repositories {
	// Google's Maven Central mirror first, as in settings.gradle.kts; Central stays as the fallback.
	maven("https://maven-central.storage-download.googleapis.com/maven2/")
	mavenCentral()
}

subprojects {
	apply(plugin = "kotlin")

	repositories {
		maven("https://maven-central.storage-download.googleapis.com/maven2/")
		mavenCentral()
	}

	// Shared by every module, so the module build files don't repeat them.
	dependencies {
		testImplementation(platform(rootProject.libs.junit.bom))
		testImplementation(platform(rootProject.libs.kotlinx.coroutines.bom))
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
		// The quickstart example is a consumer check, not app code, so it is left out of coverage.
		property("sonar.coverage.exclusions", "examples/**")
	}
}