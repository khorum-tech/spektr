# Docker Setup

This guide covers running Spektr with Docker for development and testing.

## The Image

Releases publish `khorum/spektr:<version>` (amd64 and arm64) to Docker Hub, built with Jib. The
release smoke-tests that exact image by digest before pointing `khorum/spektr:latest` at it.

To build the same image locally, from the project root:

```bash
./gradlew :app:jibDockerBuild -Djib.to.image=spektr:local -Djib.from.platforms=linux/amd64
```

(Use `linux/arm64` on Apple silicon.) The `Dockerfile` is kept for the Docker Compose setup below.

## Running Spektr

### With Endpoint JARs

Mount a directory containing your endpoint JAR files. Spektr only reads it, so mount it read-only.
The image runs as the unprivileged `nobody` user (uid 65534), so the JARs must be readable by any user:

```bash
docker run -p 8080:8080 \
  -v /path/to/your/jars:/app/endpoint-jars:ro \
  khorum/spektr:latest
```

### With Custom Configuration

```bash
docker run -p 8080:8080 \
  -e SPEKTR_REST_ENABLED=true \
  -e SPEKTR_SOAP_ENABLED=true \
  -e JAVA_TOOL_OPTIONS="-Xmx512m" \
  -v /path/to/jars:/app/endpoint-jars:ro \
  khorum/spektr:latest
```

## Docker Compose

The `examples/docker` folder contains a ready-to-use Docker Compose setup.

### docker-compose.yml

```yaml
services:
  spektr:
    build:
      context: ../..
      dockerfile: Dockerfile
    image: spektr:local
    container_name: spektr-app
    ports:
      - "8083:8080"
    environment:
      - JAVA_OPTS=-Xmx512m -Xms256m
      - ENDPOINT_JARS_DIR=/app/endpoint-jars
      - SPEKTR_REST_ENABLED=true
      - SPEKTR_SOAP_ENABLED=true
    volumes:
      - ./endpoint-jars:/app/endpoint-jars:ro
    healthcheck:
      test: ["CMD", "wget", "-q", "--spider", "http://localhost:8080/actuator/health"]
      interval: 10s
      timeout: 5s
      retries: 3
      start_period: 30s
```

### Running

```bash
cd examples/docker

# Start (builds image if needed)
docker compose up -d

# View logs
docker logs -f spektr-app

# Stop
docker compose down
```

### Rebuilding

After changing endpoint JARs or the Spektr source:

```bash
# Rebuild test-api JARs (auto-copies to endpoint-jars folder)
./gradlew :examples:haunted-house-tracker:test-api:jar

# Restart container to pick up changes
docker compose restart
```

## Environment Variables

| Variable | Default | Description |
|----------|---------|-------------|
| `ENDPOINT_JARS_DIR` | `/app/endpoint-jars` | Directory containing endpoint JAR files |
| `SPEKTR_REST_ENABLED` | `true` | Enable REST endpoint loading |
| `SPEKTR_SOAP_ENABLED` | `true` | Enable SOAP endpoint loading |
| `SPEKTR_ADMIN_ENABLED` | `false` | Turn on the admin API (upload and reload over HTTP) |
| `SPEKTR_ADMIN_TOKEN` | (empty) | Bearer token for the admin API, at least 16 characters |
| `SPEKTR_LOG_PAYLOADS` | `false` | Log request and response bodies, with sensitive values redacted |
| `SPEKTR_LOG_LEVEL` | `INFO` | Log level for Spektr's own loggers |
| `SPEKTR_CONFIG_FILE` | (none) | A YAML or `.properties` file with Spektr properties |
| `JAVA_TOOL_OPTIONS` | (empty) | JVM options (works with the published image) |
| `JAVA_OPTS` | (empty) | JVM options, only for the `Dockerfile` build used by Docker Compose |

## Health Check

Spektr answers health checks at `/actuator/health` (kept from earlier versions) and `/_spektr/health`:

```bash
curl http://localhost:8080/actuator/health
```

Response:
```json
{"status": "UP"}
```

## Endpoint Verification

On startup, Spektr logs the loaded endpoints:

```
JarEndpointLoader : Loading endpoints from JARs in /app/endpoint-jars
JarEndpointLoader : Found EndpointModule: org.example.MyEndpoints
JarEndpointLoader : Loaded 3 REST endpoints from 1 JARs
JarEndpointLoader : Loaded 2 SOAP endpoints from 1 JARs
JarEndpointLoader : === REST Endpoints ===
JarEndpointLoader :   GET /api/users
JarEndpointLoader :   POST /api/users
JarEndpointLoader :   DELETE /api/users/{id}
JarEndpointLoader : === SOAP Endpoints ===
JarEndpointLoader :   POST /ws (SOAPAction: CreateGhost)
JarEndpointLoader :   POST /ws (SOAPAction: GetGhost)
```

## Reloading Endpoints

Restarting the container reloads the JARs in the mounted directory. To reload without a restart,
turn on the admin API, which is off by default and needs a token:

```bash
docker run -p 8080:8080 \
  -e SPEKTR_ADMIN_ENABLED=true \
  -e SPEKTR_ADMIN_TOKEN="$(openssl rand -hex 32)" \
  -v /path/to/jars:/app/endpoint-jars:ro \
  khorum/spektr:latest

curl -X POST http://localhost:8080/_spektr/admin/endpoints/reload \
  -H "Authorization: Bearer $SPEKTR_ADMIN_TOKEN"
```

Response:
```json
{
  "endpointsLoaded": 3,
  "soapEndpointsLoaded": 2,
  "jarsProcessed": 1,
  "reloadTimeMs": 45,
  "generation": 2,
  "alreadyLoaded": false
}
```

See the [Admin API](../README.md#admin-api) section for uploads and status codes.

## Troubleshooting

### No endpoints loaded

1. Check JAR files are in the mounted directory
2. Verify JARs contain `META-INF/services/org.khorum.oss.spektr.dsl.EndpointModule`
3. Check container logs for errors: `docker logs spektr-app`

### Permission denied reading JARs

The container runs as uid 65534, not root. Make the mounted JARs world-readable, for example
`chmod -R a+rX /path/to/your/jars`.

### Container won't start

1. Check port 8080/8083 isn't already in use
2. Verify Docker is running
3. Check Docker logs for startup errors

### Changes not reflected

1. Rebuild the JAR: `./gradlew :examples:haunted-house-tracker:test-api:jar`
2. Restart the container: `docker compose restart`
3. Or, with the admin API turned on, call `POST /_spektr/admin/endpoints/reload` with the bearer token
