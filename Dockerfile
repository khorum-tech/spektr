# Build stage
FROM eclipse-temurin:21-jdk-alpine AS build

WORKDIR /app

# Copy Gradle wrapper and build files
COPY gradlew .
COPY gradle gradle
COPY build.gradle.kts .
COPY settings.gradle.kts .
COPY gradle.properties .

# Copy module build files
COPY app/build.gradle.kts app/
COPY app/VERSION app/

# Create stub modules required by settings.gradle.kts (we only build app)
RUN mkdir -p examples examples/common examples/ghost-book examples/ghost-book/test-api \
    examples/haunted-house-tracker examples/haunted-house-tracker/test-api && \
    printf 'tasks.bootJar { enabled = false }\ntasks.jar { enabled = true }\n' > examples/build.gradle.kts && \
    printf 'tasks.bootJar { enabled = false }\ntasks.jar { enabled = true }\n' > examples/common/build.gradle.kts && \
    printf 'tasks.bootJar { enabled = false }\n' > examples/ghost-book/build.gradle.kts && \
    touch examples/ghost-book/test-api/build.gradle.kts && \
    printf 'tasks.bootJar { enabled = false }\n' > examples/haunted-house-tracker/build.gradle.kts && \
    touch examples/haunted-house-tracker/test-api/build.gradle.kts

# Download dependencies (cached layer)
RUN chmod +x gradlew && ./gradlew :app:dependencies --no-daemon || true

# Copy source code
COPY app/src app/src

# Build the application: its classes and dependency JARs in app/build/install/app/lib
RUN ./gradlew :app:installDist --no-daemon

# Runtime stage
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# Patch OS-level vulnerabilities (CVE-2026-25646: libpng)
RUN apk upgrade --no-cache

# Run as an unprivileged user; mounted JAR directories only need to be readable
RUN addgroup -S spektr && adduser -S -G spektr -H -h /app spektr && \
    mkdir -p /app/endpoint-jars

# Copy the built application
COPY --from=build /app/app/build/install/app/lib /app/lib

USER spektr

# Expose port
EXPOSE 8080

# Set default environment variables
ENV ENDPOINT_JARS_DIR=/app/endpoint-jars
ENV JAVA_OPTS=""

# Run the application
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -cp '/app/lib/*' org.khorum.oss.spektr.SpektrApplicationKt --endpoint-jars.dir=$ENDPOINT_JARS_DIR"]