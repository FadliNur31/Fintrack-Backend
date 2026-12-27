# syntax=docker/dockerfile:1

# ============================================
# Stage 1: Build Spring Boot executable JAR
# ============================================
FROM eclipse-temurin:23-jdk AS builder

WORKDIR /workspace

ENV GRADLE_OPTS="-Xmx768m -Dorg.gradle.workers.max=2"

# Copy Gradle wrapper & build scripts first for dependency layer caching
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle

# Normalize line endings (Windows CRLF -> LF) and ensure executable bit
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew \
    && ./gradlew dependencies --no-daemon

# Copy application source and build bootJar
COPY src ./src
RUN ./gradlew bootJar --no-daemon -x test \
    && find build/libs -maxdepth 1 -type f -name '*.jar' ! -name '*-plain.jar' -exec cp {} /workspace/app.jar \;

# ============================================
# Stage 2: Minimal non-root JRE runtime
# ============================================
FROM eclipse-temurin:23-jre

WORKDIR /app

RUN groupadd --system fintrack \
    && useradd --system --gid fintrack --home-dir /app --shell /sbin/nologin fintrack

COPY --from=builder --chown=fintrack:fintrack /workspace/app.jar /app/app.jar

USER fintrack

EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=65.0", "-jar", "/app/app.jar"]
