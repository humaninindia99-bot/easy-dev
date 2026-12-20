# Build stage: Gradle wrapper (8.2.1) on JDK 17
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew --version --no-daemon
COPY src ./src
RUN ./gradlew installDist --no-daemon -x test

# Runtime stage
FROM eclipse-temurin:17-jre
RUN useradd --system --home /data companion && mkdir -p /data && chown companion /data
WORKDIR /app
COPY --from=build /app/build/install/easydev-companion ./
ENV PORT=8080 DB_URL=jdbc:sqlite:/data/companion.db
VOLUME ["/data"]
EXPOSE 8080
USER companion
ENTRYPOINT ["/app/bin/easydev-companion"]
