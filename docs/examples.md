# Examples

## Sample applications

The full sample applications live in their own repository,
[khorum-tech/spektr-examples](https://github.com/khorum-tech/spektr-examples). They build against the
published Spektr artifacts and Docker image, the same way your own project would, and a nightly workflow
there runs them against an image built from Spektr's `main`.

| Folder | What it shows |
|--------|---------------|
| `spring/haunted-house-tracker` | A Spring REST service whose tests mock a SOAP dependency with a pre-built endpoint JAR |
| `spring/ghost-book` | A Spring WS SOAP service whose tests mock a REST dependency with an inline `@WithSpektr` module |
| `spring/docker` | A Docker Compose setup that runs the published image with the example endpoint JARs |

## Quickstart in this repository

`examples/quickstart` is the smallest possible consumer: one `EndpointModule` with a REST endpoint and a
SOAP operation, and a plain JUnit test that starts Spektr with `@WithSpektr` and calls both with
`java.net.http`. It depends on `spektr-test` alone.

CI runs it against the image built from each pull request, and the release runs it against the pushed
image. To run it yourself, build the image first:

```bash
./gradlew :app:jibDockerBuild -Djib.to.image=spektr:local -Djib.from.platforms=linux/amd64
./gradlew :examples:quickstart:test -PquickstartTests
```

Use `linux/arm64` on Apple silicon. Without `-PquickstartTests` the tests are skipped, so a plain
`./gradlew build` doesn't need Docker.
