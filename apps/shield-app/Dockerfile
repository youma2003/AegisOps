# shield-app image (HTTP 8082, gRPC 9192 for commander). Build the jar first, then the image, from the repository root:
#   ./mvnw -pl apps/shield-app -am package -DskipTests
#   docker build -t aegisops/shield-app apps/shield-app
# Ports: HTTP 8082, gRPC 9192 (docs/conventions.md). Configuration comes from the environment (.env, see .env.example).

# Stage 1: split the Spring Boot jar into layers, from the least to the most often changed
FROM eclipse-temurin:21-jre AS layers
WORKDIR /build
COPY target/*.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# Stage 2: the runtime image. Our own modules (*-SNAPSHOT) are in the last layers, so a code change rebuilds only them.
FROM eclipse-temurin:21-jre
RUN groupadd --system aegis && useradd --system --gid aegis --home-dir /app aegis
WORKDIR /app
COPY --from=layers /build/extracted/dependencies/ ./
COPY --from=layers /build/extracted/spring-boot-loader/ ./
COPY --from=layers /build/extracted/snapshot-dependencies/ ./
COPY --from=layers /build/extracted/application/ ./
USER aegis
# The JVM sizes its heap from the container's memory limit, not the host's
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8082 9192
ENTRYPOINT ["java", "-jar", "application.jar"]
