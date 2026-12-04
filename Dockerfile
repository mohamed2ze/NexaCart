FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
COPY config ./config
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN apk upgrade --no-cache busybox busybox-binsh ssl_client libcrypto3 libssl3 openssl \
    && addgroup -S nexacart && adduser -S nexacart -G nexacart
WORKDIR /app
COPY --chown=nexacart:nexacart --from=build /workspace/target/nexacart-1.0.0.jar app.jar
USER nexacart
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=3 \
    CMD wget -qO- "http://127.0.0.1:${MANAGEMENT_PORT:-8080}/actuator/health" | grep -q '"status":"UP"' || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
