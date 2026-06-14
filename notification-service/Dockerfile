# syntax=docker/dockerfile:1
FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /workspace

COPY pom.xml .
COPY common/pom.xml common/pom.xml
COPY user-service/pom.xml user-service/pom.xml
COPY wallet-service/pom.xml wallet-service/pom.xml
COPY payment-service/pom.xml payment-service/pom.xml
COPY notification-service/pom.xml notification-service/pom.xml
COPY api-gateway/pom.xml api-gateway/pom.xml
RUN mvn -q -B -pl notification-service -am dependency:go-offline

COPY common/src common/src
COPY notification-service/src notification-service/src
RUN mvn -q -B -pl notification-service -am package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN addgroup -S finflow && adduser -S finflow -G finflow
COPY --from=build /workspace/notification-service/target/notification-service.jar app.jar
USER finflow
EXPOSE 8084
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
