# Nourish AI backend (Spring Boot) for Render or any Docker host.
# Build stage
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package && cp target/*.jar /app.jar

# Runtime stage
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app.jar app.jar
# No local data folders in the container: the app falls back to the CSVs bundled inside the jar
# (classpath sample-data/ and synthetic-data/). Workflow state goes to /tmp (resets when the service restarts).
ENV RESCUEROUTE_DATA_DIR=/nonexistent \
    RESCUEROUTE_SYNTHETIC_DIR=/nonexistent \
    RESCUEROUTE_STATE_FILE=/tmp/state/rescueroute-state.json \
    PORT=8080
EXPOSE 8080
CMD ["sh", "-c", "java -XX:MaxRAMPercentage=75 -jar app.jar"]
