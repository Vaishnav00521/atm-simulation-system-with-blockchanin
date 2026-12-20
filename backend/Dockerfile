FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
# The cache keeps downloaded dependencies between builds on the same machine
RUN --mount=type=cache,target=/root/.m2 mvn -B -q clean package -DskipTests

FROM eclipse-temurin:21-jre-alpine
# Takes the security fixes that the base image does not have yet (build with --pull --no-cache to refresh)
RUN apk upgrade --no-cache
RUN addgroup -S app && adduser -S app -G app
# Where the latest hash of the ledger is written; mount a volume here to keep it
RUN mkdir -p /var/lib/atm && chown app:app /var/lib/atm
ENV LEDGER_CHECKPOINT_FILE=/var/lib/atm/ledger-checkpoints.log
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
USER app
# PORT overrides it (Render sets one)
EXPOSE 8081
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -q -O /dev/null "http://127.0.0.1:${PORT:-8081}/" || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
