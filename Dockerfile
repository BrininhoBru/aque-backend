# syntax=docker/dockerfile:1
# =============================================================================
# Aque — Backend Dockerfile (multi-stage, linux/amd64)
# =============================================================================

# Stage 1: Build
FROM --platform=$BUILDPLATFORM maven:3.10.2-eclipse-temurin-27 AS build

WORKDIR /app
COPY pom.xml .
RUN mvn dependency:go-offline -q
COPY src ./src
RUN mvn clean package -DskipTests -q

# Stage 2: Runtime
FROM eclipse-temurin:25-jre

# Instala curl para o healthcheck do docker-compose
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY --from=build /app/target/*.jar app.jar

EXPOSE 8080

ENTRYPOINT ["java", \
  "-Xmx256m", \
  "-Xms128m", \
  "-XX:+UseSerialGC", \
  "-jar", "app.jar"]