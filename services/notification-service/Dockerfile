# Standard TicketFlow service image. Build context: repository root.
#   docker build -f services/notification-service/Dockerfile .
# Every service uses this same template; only SERVICE and PORT differ.

# ---------- 1. build stage: JDK 21 + Maven wrapper ----------
FROM eclipse-temurin:21.0.9_10-jdk-noble AS build
WORKDIR /workspace

# Maven wrapper, parent POM and EVERY module POM (the reactor needs all of them).
COPY mvnw ./
COPY .mvn/ .mvn/
COPY pom.xml ./
COPY libs/ticketflow-messaging/pom.xml   libs/ticketflow-messaging/
COPY libs/ticketflow-web/pom.xml         libs/ticketflow-web/
COPY services/config-server/pom.xml        services/config-server/
COPY services/discovery-server/pom.xml     services/discovery-server/
COPY services/api-gateway/pom.xml          services/api-gateway/
COPY services/customer-service/pom.xml     services/customer-service/
COPY services/event-service/pom.xml        services/event-service/
COPY services/booking-service/pom.xml      services/booking-service/
COPY services/notification-service/pom.xml services/notification-service/
COPY services/payment-service/pom.xml      services/payment-service/
COPY services/ticket-service/pom.xml       services/ticket-service/

# Sources of the shared libraries (built by -am when this module uses them) and
# of this module, then package. The Maven repository is a BuildKit cache mount:
# it persists across builds and is shared by all service images, so dependencies
# are downloaded once instead of once per image. sharing=locked serializes the
# Maven runs that use the cache. Tests are not compiled in the runtime image.
COPY libs/ticketflow-messaging/src libs/ticketflow-messaging/src
COPY libs/ticketflow-web/src libs/ticketflow-web/src
COPY services/notification-service/src services/notification-service/src
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    ./mvnw -B -ntp -pl services/notification-service -am -Dmaven.test.skip=true package

# ---------- 2. run stage: JRE 21 only ----------
FROM eclipse-temurin:21.0.9_10-jre-noble

# Dedicated non-root user (fixed UID/GID; 1000 is already taken by "ubuntu").
# It gets a home directory: some libraries (e.g. JGit in config-server) write
# their settings under $HOME.
RUN groupadd --system --gid 10001 ticketflow \
 && useradd --system --uid 10001 --gid ticketflow --create-home --home-dir /home/ticketflow --shell /usr/sbin/nologin ticketflow

WORKDIR /app
COPY --from=build --chown=ticketflow:ticketflow /workspace/services/notification-service/target/notification-service-*.jar app.jar

USER ticketflow:ticketflow
EXPOSE 8084

# curl ships with the eclipse-temurin noble image: nothing to install.
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
  CMD curl -fsS http://localhost:8084/actuator/health || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-Djava.security.egd=file:/dev/./urandom", "-jar", "/app/app.jar"]
