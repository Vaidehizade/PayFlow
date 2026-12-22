# syntax=docker/dockerfile:1
# Built from the REPO ROOT as build context (see infra/docker-compose.yml) because this is a
# multi-module Maven reactor: building just this module still needs the parent pom and the
# "common" module's sources (-am = "also make" its dependencies).
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY . .
RUN --mount=type=cache,target=/root/.m2 \
    mvn -q -pl payment-initiation-service -am package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/payment-initiation-service/target/payment-initiation-service-*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-Djava.net.preferIPv4Stack=true", "-jar", "app.jar"]
