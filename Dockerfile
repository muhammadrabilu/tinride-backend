# Build the jar inside Docker so the VM needs nothing but Docker
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
# Dependencies in their own layer: rebuilding after a code change doesn't download them again
RUN ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q package -DskipTests && cp target/*.jar app.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
# Every folder a volume mounts on (compose.yaml) must exist here, owned by tinride: Docker gives a new volume the
# image folder's owner, and root's otherwise, which the app can't write to (payment proofs failed to start this way)
RUN useradd --system --uid 1001 tinride && mkdir -p /app/data/photos /app/data/files && chown -R tinride /app/data
COPY --from=build /app/app.jar app.jar
USER tinride
EXPOSE 8080
# MaxRAMPercentage: size the heap from the container's memory limit, not the VM's
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
