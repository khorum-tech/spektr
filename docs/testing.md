# Testing with Testcontainers

[spektr-test](https://github.com/khorum-tech/spektr-test) starts Spektr in a Docker container for your
integration tests, loads your mock endpoints into it, and hands your test its base URL. It works with plain
JUnit 5, so it fits any framework or none.

## Dependency

```kotlin
testImplementation("org.khorum.oss.spektr:spektr-test:<version>")
```

spektr-test brings in the Spektr DSL (`EndpointModule`, `RestEndpointRegistry`, `SoapEndpointRegistry`) and
Testcontainers, so you need nothing else. Docker has to be running.

## Quick start

Write the endpoints the test needs in your test sources:

```kotlin
class GreetingEndpoints : EndpointModule {
    override fun RestEndpointRegistry.configure() {
        get("/api/hello/{name}") { request ->
            returnBody(mapOf("message" to "Hello, ${request.pathVariables["name"]}!"))
        }
    }
}
```

Annotate the test class and take the container as a parameter:

```kotlin
@WithSpektr(modules = [GreetingEndpoints::class])
class GreetingTest {
    @Test
    fun `says hello`(spektr: SpektrContainer) {
        val request = HttpRequest.newBuilder(URI.create("${spektr.baseUrl}/api/hello/Ada")).build()
        val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())

        assertEquals(200, response.statusCode())
    }
}
```

`@WithSpektr` packages the module into a temporary JAR, mounts it, starts the container before the class
and stops it after. [`examples/quickstart`](../examples/quickstart) in this repository is this test, with a
SOAP operation added.

## Choosing the image

`@WithSpektr` uses the image tag `spektr:local` unless you set `image`. Either pull a published image and
tag it:

```bash
docker pull khorum/spektr:<version>
docker tag khorum/spektr:<version> spektr:local
```

or build one from this repository:

```bash
./gradlew :app:jibDockerBuild -Djib.to.image=spektr:local -Djib.from.platforms=linux/amd64
```

## Two ways to load endpoints

- **Inline modules:** `@WithSpektr(modules = [MyEndpoints::class])`. Only the classes in each module's
  package go into the JAR; add `includePackages` for shared classes the module uses.
- **Pre-built JARs:** `@WithSpektr(endpointJarsPath = "path/to/endpoint-jars")`, for endpoint JARs built
  with the Spektr Gradle plugin.

## Pointing your app at Spektr

Take a `SpektrContainer` parameter and pass `spektr.baseUrl` to your client. For apps configured through
system properties, such as Spring Boot, `properties = ["my-service.base-url"]` sets each named property to
the base URL while the class runs.

The [spektr-test README](https://github.com/khorum-tech/spektr-test#withspektr-options) lists every
option, and [spektr-examples](https://github.com/khorum-tech/spektr-examples) has Spring apps that use
both ways of loading endpoints.

## Troubleshooting

- **The container doesn't start:** check that Docker is running and that `spektr:local` exists
  (`docker image ls spektr`).
- **An endpoint returns 404:** check the module's path and, for SOAP, that the request's `SOAPAction`
  header matches the operation's action.
- **A module class is missing in the container:** add its package to `includePackages`.
