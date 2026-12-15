# syntax=docker/dockerfile:1
FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /src
COPY pom.xml .
COPY src src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre-alpine
# Takes the security fixes that the base image does not have yet (build with --pull --no-cache to refresh)
RUN apk upgrade --no-cache
RUN adduser -S app
COPY --from=build /src/target/cashflow.jar /app/cashflow.jar
USER app
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8090
HEALTHCHECK --interval=10s --timeout=3s --retries=12 CMD wget -qO- http://127.0.0.1:8090/api/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/cashflow.jar"]
