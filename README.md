<span style="display: flex; align-items: center; justify-content: center;">
    <img src="assets/spektr-logo-1.png" alt="alt text" width="120" />
    <h1 style="padding: 0; margin: 0; font-size: 76px">Spektr</h1>
</span>

[![CI](https://github.com/khorum-oss/spektr/actions/workflows/pr-main.yml/badge.svg)](https://github.com/khorum-oss/spektr/actions/workflows/pr-main.yml)
[![codecov](https://codecov.io/gh/khorum-oss/spektr/branch/main/graph/badge.svg)](https://codecov.io/gh/khorum-oss/spektr)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=khorum-oss_spektr&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=khorum-oss_spektr)
[![CodeQL](https://github.com/khorum-oss/spektr/actions/workflows/code-ql.yml/badge.svg)](https://github.com/khorum-oss/spektr/actions/workflows/code-ql.yml)

A dynamic endpoint server that loads REST and SOAP endpoints from external JAR files at runtime.
Perfect for creating mock servers and test fixtures.

## Documentation

See the [docs folder](docs/README.md) for detailed documentation:
- [Examples Overview](docs/examples.md) - Guide to the example applications
- [Testing with Testcontainers](docs/testing.md) - Using Spektr as a mock service in tests
- [Docker Setup](docs/docker.md) - Running Spektr in Docker

## Features

- **Dynamic endpoint loading** - Load endpoints from JAR files without restarting
- **Hot reload** - Optional, token-protected admin API to upload JARs and reload endpoints
- **REST and SOAP support** - Define both REST and SOAP endpoints in the same module
- **Protocol toggles** - Enable or disable REST and SOAP independently via configuration
- **DSL-based configuration** - Define endpoints using a simple Kotlin DSL
- **ServiceLoader discovery** - Automatically discovers `EndpointModule` implementations

## Related Projects

Spektr is composed of several repositories that work together:

| Project | Description |
|---------|-------------|
| [spektr](https://github.com/khorum-oss/spektr) | The server application (this repo) |
| [spektr-dsl](https://github.com/khorum-oss/spektr-dsl) | Kotlin DSL for defining REST and SOAP endpoints |
| [spektr-gradle-plugin](https://github.com/khorum-oss/spektr-gradle-plugin) | Gradle plugin for building and versioning endpoint JARs |
| [spektr-test](https://github.com/khorum-oss/spektr-test) | Testing utilities including Testcontainers support and the `@WithSpektr` annotation |

### Repository Setup

The Spektr libraries are published to Maven Central and the Gradle plugin to the Gradle Plugin Portal, so the default repositories are all you need. In `settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
```

And in your `build.gradle.kts`:

```kotlin
repositories {
    mavenCentral()
}
```

## Quick Start

### 1. Build the application

```shell
./gradlew :app:installDist
```

### 2. Create an endpoint JAR

Use the [spektr-gradle-plugin](https://github.com/khorum-oss/spektr-gradle-plugin) to simplify building endpoint JARs:

```kotlin
plugins {
    id("org.khorum.oss.plugins.open.spektr") version "1.1.1"
}

dependencies {
    compileOnly("org.khorum.oss.spektr:spektr-dsl:1.1.1")
}

spektr {
    apiProvider {
        jarBaseName = "my-endpoints"
    }
}
```

Then implement the `EndpointModule` interface from the [spektr-dsl](https://github.com/khorum-oss/spektr-dsl):

```kotlin
package com.example.endpoints

import org.khorum.oss.spektr.dsl.*

class MyEndpoints : EndpointModule {
    override fun EndpointRegistry.configure() {
        get("/api/hello/{name}") { request ->
            val name = request.pathVariables["name"]
            returnBody(mapOf("message" to "Hello, $name!"))
        }

        post("/api/users") { request ->
            // Use DynamicResponse for custom status codes
            DynamicResponse(status = 201, body = mapOf("created" to true))
        }

        delete("/api/users/{id}") { request ->
            returnStatus(204)
        }
    }

    override fun SoapEndpointRegistry.configureSoap() {
        operation("/ws/greeting", "SayHello") { request ->
            SoapResponse(
                body = """
                    <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                      <soap:Body>
                        <SayHelloResponse>
                          <message>Hello from SOAP!</message>
                        </SayHelloResponse>
                      </soap:Body>
                    </soap:Envelope>
                """.trimIndent()
            )
        }
    }
}
```

Register it in `META-INF/services/org.khorum.oss.spektr.dsl.EndpointModule`:
```
com.example.endpoints.MyEndpoints
```

### 3. Run the server

```shell
app/build/install/app/bin/app --endpoint-jars.dir=./my-jars
```

## Configuration

### Core Properties

| Property | Default | Description |
|----------|---------|-------------|
| `endpoint-jars.dir` | `./endpoint-jars` | Directory containing endpoint JAR files |
| `server.port` | `8080` | HTTP port (HTTP/1.1 and cleartext HTTP/2 on the same port) |
| `spektr.rest.enabled` | `true` | Enable or disable REST endpoint loading |
| `spektr.soap.enabled` | `true` | Enable or disable SOAP endpoint loading |
| `spektr.admin.enabled` | `false` | Turn on the HTTP admin API (`/_spektr/admin/endpoints`), see [Admin API](#admin-api) |
| `spektr.admin.token` | (none) | Bearer token for the admin API; required, at least 16 characters, when enabled |
| `spektr.admin.dir` | `<tmp>/spektr-admin` | Where uploaded JARs are staged and kept |
| `spektr.admin.max-upload-size` | `50MB` | Largest JAR the upload endpoint accepts |
| `spektr.logging.payloads.enabled` | `false` | Log mock request and response bodies, with sensitive values redacted |
| `spektr.logging.payloads.max-length` | `4096` | Characters kept from each logged body |
| `spektr.logging.payloads.redact-keys` | `password`, `secret`, `token`, ... | JSON, XML, form and query keys whose values are replaced with `[REDACTED]` |

### Environment Variables

| Variable | Description |
|----------|-------------|
| `ENDPOINT_JARS_DIR` | Override the endpoint JARs directory |
| `SERVER_PORT` | HTTP port (default `8080`) |
| `SPEKTR_REST_ENABLED` | Enable/disable REST support (`true`/`false`) |
| `SPEKTR_SOAP_ENABLED` | Enable/disable SOAP support (`true`/`false`) |
| `SPEKTR_ADMIN_ENABLED` | Turn on the admin API (`true`/`false`, default `false`) |
| `SPEKTR_ADMIN_TOKEN` | Bearer token for the admin API |
| `SPEKTR_LOG_PAYLOADS` | Log redacted request and response bodies (`true`/`false`, default `false`) |
| `SPEKTR_LOG_LEVEL` | Log level for Spektr's own loggers (default `INFO`) |
| `SPEKTR_CONFIG_FILE` | A YAML or `.properties` file with any of the properties above |
| `JAVA_TOOL_OPTIONS` | JVM options, read by the JVM itself (works with the published image) |

### Logging

At INFO, each request logs one line with the method, the matched route template (for example
`GET /users/{id}`), the status, the duration and a correlation ID. Concrete paths, path variables,
query values, headers and bodies are not logged. The correlation ID comes from an incoming
`X-Correlation-Id` header (letters, digits, `.`, `_`, `-`, up to 64 characters) or is generated, and
is returned in the response's `X-Correlation-Id` header.

Set `SPEKTR_LOG_PAYLOADS=true` to also log bodies, headers and query strings for debugging. Values
under the configured redact keys, and the `Authorization`, `Cookie` and API key headers, are masked.

### Protocol Configuration Examples

**REST only (disable SOAP):**
```yaml
spektr:
  soap:
    enabled: false
```

**SOAP only (disable REST):**
```yaml
spektr:
  rest:
    enabled: false
```

**Both enabled (default):**
```yaml
spektr:
  rest:
    enabled: true
  soap:
    enabled: true
```

### Custom Configuration

Every property can be set, highest precedence first, as:

1. a command-line argument: `--spektr.admin.enabled=true`
2. a Java system property: `-Dspektr.admin.enabled=true`
3. an environment variable: the property in upper case with `.` as `_` and `-` dropped or turned into
   `_`, such as `SPEKTR_ADMIN_ENABLED` or `SPEKTR_ADMIN_MAX_UPLOAD_SIZE`
4. a config file named by `SPEKTR_CONFIG_FILE` (or `--spektr.config.file=...`), YAML or `.properties`:

```shell
SPEKTR_CONFIG_FILE=./my-config.yaml app/build/install/app/bin/app
```

A missing config file or a bad value stops startup with a message naming the property.

## Docker

### Run the published image

The release pushes a multi-arch (amd64, arm64) image to Docker Hub as `khorum/spektr:<version>`
and, once that exact image has passed the release smoke test, `khorum/spektr:latest`.

```shell
docker run -p 8080:8080 \
  -v /path/to/your/jars:/app/endpoint-jars:ro \
  khorum/spektr:latest
```

Spektr only reads the endpoint JAR directory, so mount it read-only (`:ro`). The image runs as the
unprivileged `nobody` user (uid 65534), so the mounted JARs must be readable by any user.

### Build the image locally

The published image is built with Jib. To build the same image into your local Docker daemon:

```shell
./gradlew :app:jibDockerBuild -Djib.to.image=spektr:local -Djib.from.platforms=linux/amd64
```

(Use `linux/arm64` on Apple silicon.) The `Dockerfile` remains for `docker compose` in
`examples/docker`, but CI and releases test the Jib image.

### Run with custom configuration

```shell
docker run -p 8080:8080 \
  -e SPEKTR_CONFIG_FILE=/app/config/custom.yaml \
  -v /my/config:/app/config:ro \
  -v /my/jars:/app/endpoint-jars:ro \
  khorum/spektr:latest
```

### Run with REST only

```shell
docker run -p 8080:8080 \
  -e SPEKTR_SOAP_ENABLED=false \
  khorum/spektr:latest
```

### Run with custom JVM options

```shell
docker run -p 8080:8080 \
  -e JAVA_TOOL_OPTIONS="-Xmx512m -Xms256m" \
  khorum/spektr:latest
```

## Admin API

The HTTP admin API is **off by default**. Spektr loads the JARs in `endpoint-jars.dir` at startup,
which is all Testcontainers and most setups need. Turn the API on only where you need to change
endpoints at runtime, and only on a network you trust: an uploaded JAR is code that runs inside
Spektr.

```shell
docker run -p 8080:8080 \
  -e SPEKTR_ADMIN_ENABLED=true \
  -e SPEKTR_ADMIN_TOKEN="$(openssl rand -hex 32)" \
  -v /path/to/your/jars:/app/endpoint-jars:ro \
  khorum/spektr:latest
```

Spektr refuses to start when the admin API is enabled without a token of at least 16 characters.
Every call to `/_spektr/admin/...` needs `Authorization: Bearer <token>`; anything else gets `401`. With the
API off, the admin routes do not exist (`404`).

Everything under `/_spektr` is kept for Spektr itself, so a mock can never answer there or stand in
front of the admin API. An endpoint JAR that declares a path under `/_spektr` is refused on upload;
at startup those endpoints are skipped with a warning. Mocks can still use `/admin` or any other path.

### Reload endpoints

Reloads every JAR in the startup directory plus the uploaded ones:

```shell
curl -X POST http://localhost:8080/_spektr/admin/endpoints/reload \
  -H "Authorization: Bearer $SPEKTR_ADMIN_TOKEN"
```

Response:
```json
{
  "endpointsLoaded": 5,
  "soapEndpointsLoaded": 3,
  "jarsProcessed": 2,
  "reloadTimeMs": 42,
  "generation": 2,
  "alreadyLoaded": false
}
```

A reload builds the REST and SOAP endpoints from a new class loader and swaps them in together.
Requests already running finish on the previous endpoints. If the reload fails, the previous
endpoints stay in place and the call returns `500`.

### Upload and reload

```shell
curl -X POST http://localhost:8080/_spektr/admin/endpoints/upload \
  -H "Authorization: Bearer $SPEKTR_ADMIN_TOKEN" \
  -F "jar=@my-endpoints.jar"
```

The upload is written to a staging file with a name Spektr picks (the client's file name is
ignored), checked to be a JAR that declares at least one `EndpointModule` that loads, then moved
into `spektr.admin.dir/jars` and loaded. A file that is not a valid endpoint JAR gets `422`, one over
`spektr.admin.max-upload-size` gets `413`. Uploaded JARs are loaded again at startup while the admin
API stays enabled.

Stored JARs are named after their SHA-256 (`endpoints-<hash>.jar`). Uploading a JAR identical to one
already loaded, from either directory, stores nothing and skips the reload; the response then has
`"alreadyLoaded": true` and the counts being served. If two different JARs declare the same route,
the one loaded first is served and the other is logged as a warning.

## REST DSL Reference

### HTTP Methods

```kotlin
get("/path") { request -> returnBody(data) }
post("/path") { request -> returnBody(data) }
put("/path") { request -> returnBody(data) }
patch("/path") { request -> returnBody(data) }
delete("/path") { request -> returnStatus(204) }
options("/path") { request -> returnBody(data) }
```

### Path Variables

```kotlin
get("/users/{id}") { request ->
    val id = request.pathVariables["id"]
    returnBody(mapOf("id" to id))
}
```

### Query Parameters

```kotlin
get("/users") { request ->
    val active = request.queryParams["active"]?.firstOrNull()?.toBoolean()
    val filtered = if (active == true) users.filter { it.active } else users
    returnBody(filtered)
}
```

### Request Properties

```kotlin
request.pathVariables   // Map<String, String> - path parameters
request.queryParams     // Map<String, List<String>> - query string
request.headers         // Map<String, List<String>> - HTTP headers
request.body            // String? - request body
```

### Response Helpers

Simple helpers for common responses:

```kotlin
// Return JSON body with 200 status
returnBody(mapOf("key" to "value"))

// Return specific status code (no body)
returnStatus(204)
```

### Full Response Control

For more control, use `DynamicResponse` directly:

```kotlin
DynamicResponse(
    status = 201,                           // HTTP status code
    body = mapOf("key" to "value"),         // Response body (auto-serialized to JSON)
    headers = mapOf("X-Custom" to "value")  // Response headers
)
```

### Error Scenarios

```kotlin
errorOn(
    method = HttpMethod.GET,
    path = "/api/error",
    status = 500,
    body = mapOf("error" to "Something went wrong")
)
```

### Working with JSON Bodies

For parsing JSON request bodies, use Jackson with the Kotlin module:

```kotlin
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import tools.jackson.module.kotlin.readValue

private val mapper = JsonMapper.builder()
    .addModule(KotlinModule.Builder().build())
    .build()

data class CreateUserRequest(val name: String, val email: String)

post("/api/users") { request ->
    val body = requireNotNull(request.body) { "Request body required" }
    val user: CreateUserRequest = mapper.readValue(body)
    // ... create user
    returnBody(user)
}
```

## SOAP DSL Reference

### Defining SOAP Operations

Override `configureSoap()` in your `EndpointModule` to define SOAP endpoints:

```kotlin
class MySoapEndpoints : EndpointModule {
    override fun EndpointRegistry.configure() {
        // REST endpoints (can be empty if SOAP-only)
    }

    override fun SoapEndpointRegistry.configureSoap() {
        operation("/ws/myservice", "MyAction") { request ->
            SoapResponse(body = "<MyResponse>...</MyResponse>")
        }
    }
}
```

### SOAP Operations

```kotlin
operation(path, soapAction) { request -> SoapResponse(...) }
```

- `path` - the URL path for the SOAP endpoint (e.g., `/ws/myservice`)
- `soapAction` - the SOAPAction header value to match
- `request` - contains headers, soapAction, and the raw XML body

### SOAP Request Properties

```kotlin
request.headers     // Map<String, List<String>> - HTTP headers
request.soapAction  // String - the SOAPAction value
request.body        // String? - raw SOAP XML body
```

### SOAP Response Options

```kotlin
SoapResponse(
    status = 200,                           // HTTP status code (default 200)
    body = "<soap:Envelope>...</soap:Envelope>",  // XML response body
    headers = mapOf("X-Custom" to "value")  // Response headers
)
```

### SOAP Faults

Use `soapFault()` to register a fault response for a specific action:

```kotlin
soapFault(
    path = "/ws/myservice",
    soapAction = "BadAction",
    faultCode = "soap:Client",
    faultString = "Operation not supported"
)
```

### Calling SOAP Endpoints

SOAP endpoints are invoked via POST with the `SOAPAction` header and `text/xml` content type:

```shell
curl -X POST http://localhost:8080/ws/myservice \
  -H "Content-Type: text/xml" \
  -H 'SOAPAction: "MyAction"' \
  -d '<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
        <soap:Body>
          <MyRequest><param>value</param></MyRequest>
        </soap:Body>
      </soap:Envelope>'
```

### Mixed REST and SOAP Module

A single `EndpointModule` can define both REST and SOAP endpoints:

```kotlin
class MixedEndpoints : EndpointModule {
    override fun EndpointRegistry.configure() {
        get("/api/status") { _ ->
            DynamicResponse(body = mapOf("status" to "ok"))
        }
    }

    override fun SoapEndpointRegistry.configureSoap() {
        operation("/ws/status", "GetStatus") { _ ->
            SoapResponse(
                body = """
                    <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                      <soap:Body>
                        <GetStatusResponse><status>ok</status></GetStatusResponse>
                      </soap:Body>
                    </soap:Envelope>
                """.trimIndent()
            )
        }
    }
}
```

## Logging

Spektr logs to the console. Set `SPEKTR_LOG_LEVEL` to change the level of its own loggers
(default `INFO`):

```shell
SPEKTR_LOG_LEVEL=DEBUG app/build/install/app/bin/app
```

At `INFO` each request logs one line, such as
`GET /api/house/{id} 200 3ms correlationId=4f1c...`; see [Logging](#logging) under Configuration
for the correlation ID and for payload logging.

## Integration Testing

The [spektr-test](https://github.com/khorum-oss/spektr-test) library provides Testcontainers support for using Spektr as a mock service in your integration tests:

```kotlin
dependencies {
    testImplementation("org.khorum.oss.spektr:spektr-test:1.2.0")
}
```

```kotlin
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@WithSpektr(
    endpointJarsPath = "path/to/endpoint-jars",
    properties = ["external-service.base-url"]
)
class MyIntegrationTest @Autowired constructor(
    private val webTestClient: WebTestClient
) {
    @Test
    fun `calls mocked external service`() {
        webTestClient.get()
            .uri("/my-endpoint")
            .exchange()
            .expectStatus().isOk
    }
}
```

See [Testing with Testcontainers](docs/testing.md) for full documentation.

## Development

### Run tests

```shell
./gradlew test
```

### Run locally with the example endpoints

```shell
./gradlew :app:run --args='--endpoint-jars.dir=../examples/docker/endpoint-jars'
```

## License

MIT
