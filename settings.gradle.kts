rootProject.name = "spektr"

include(
    "app",
    // A minimal consumer of the published spektr-test, run against the image built from this
    // repository. The full sample apps live in khorum-tech/spektr-examples.
    "examples:quickstart"
)

pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
