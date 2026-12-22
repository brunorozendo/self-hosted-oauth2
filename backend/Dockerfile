# Build stage: compile the jar
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /app
COPY . .
RUN ./gradlew bootJar --no-daemon

# Runtime stage: only the JRE and the jar
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /app/build/libs/*.jar app.jar
COPY docker-entrypoint.sh /docker-entrypoint.sh
RUN chmod +x /docker-entrypoint.sh

EXPOSE 9103

# Adds the local CA (mounted at /ca/ca.crt) to Java's trust store, then starts the app.
ENTRYPOINT ["/docker-entrypoint.sh"]
