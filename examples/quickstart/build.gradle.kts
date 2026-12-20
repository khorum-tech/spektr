// Declares spektr-test and nothing from spektr-dsl, so it also checks that spektr-test exposes the
// DSL types (EndpointModule, RestEndpointRegistry, SoapEndpointRegistry) to its consumers.
dependencies {
    testImplementation(libs.spektr.test)
}

tasks.jar { enabled = false }

tasks.test {
    useJUnitPlatform()
    // The tests start the spektr:local image, which CI builds with :app:jibDockerBuild first.
    // Run them on purpose with -PquickstartTests; a plain ./gradlew build skips them.
    onlyIf { providers.gradleProperty("quickstartTests").isPresent }
}
