# Standalone backend image: shared game-engine files are committed under src/main/resources/game-engine.
# Export updated files from the frontend first with `npm run sync:backend-engine`.
# Stage 1: Build Spring Boot JAR
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app
COPY gradlew settings.gradle* build.gradle* ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon

COPY src ./src
RUN ./gradlew bootJar --no-daemon && rm -f build/libs/*-plain.jar

# Stage 2: Minimal production runtime
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/build/libs/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

