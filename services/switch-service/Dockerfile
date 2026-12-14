# syntax=docker/dockerfile:1
# Build context: repository root (so the parent pom is available)
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY services ./services
RUN --mount=type=secret,id=maven_settings,target=/tmp/maven-settings.xml \
    --mount=type=secret,id=maven_github_token,env=GITHUB_TOKEN \
    --mount=type=secret,id=maven_github_actor,env=GITHUB_ACTOR \
    mvn -s /tmp/maven-settings.xml -B -q -pl services/switch-service -am -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
USER app
WORKDIR /app
COPY --from=build /src/services/switch-service/target/app.jar app.jar
EXPOSE 8084
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -qO- http://localhost:8084/actuator/health/liveness || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
