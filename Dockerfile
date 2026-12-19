# syntax=docker/dockerfile:1

# ---- Build: compile and package the Spring Boot jar ----
FROM docker.io/library/eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Dependencies first so they are cached until pom.xml changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -B -q dependency:go-offline -Dmaven.test.skip=true || true

COPY src/ src/
# Tests run in development/CI (./mvnw test, needs a container runtime); the image build only packages.
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -B -q package -Dmaven.test.skip=true \
    && java -Djarmode=tools -jar target/photo-service-*.jar extract --layers --launcher --destination extracted

# ---- Runtime: JRE + media tools, non-root, layered for small rebuilds ----
FROM docker.io/library/eclipse-temurin:25-jre
# curl: container healthcheck. ffmpeg (incl. ffprobe): video metadata, posters, playback transcodes.
# libvips-tools (vipsthumbnail; Ubuntu's libvips includes libheif): photo thumbnails/previews, HEIC included.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ffmpeg libvips-tools \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app && useradd --system --gid app --no-create-home app \
    && mkdir -p /work && chown app:app /work
WORKDIR /app

# Least-frequently changing layers first.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60 -XX:+ExitOnOutOfMemoryError" \
    SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
