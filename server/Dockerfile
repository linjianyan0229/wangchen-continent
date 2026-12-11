# syntax=docker/dockerfile:1
FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
# CI runs the full test suite separately; image builds do not need a test database.
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN apk add --no-cache wget \
    && addgroup -S -g 10001 wangchen \
    && adduser -S -D -H -u 10001 -G wangchen wangchen
COPY --from=build --chown=wangchen:wangchen /build/target/wangchen-server-*.jar app.jar
USER wangchen
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=12 \
    CMD wget --quiet --tries=1 --timeout=4 --output-document=/dev/null http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-jar", "app.jar"]

