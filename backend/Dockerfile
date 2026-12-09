FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /app
COPY mvnw .
COPY .mvn .mvn
COPY pom.xml .
COPY src ./src
RUN chmod +x mvnw && ./mvnw clean package -DskipTests

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY --from=builder /app/target/*.jar app.jar
EXPOSE 8080
# JSON logs with secrets redacted (#184, docs/reference/observability.md).
ENV DOTAOPS_LOG_FORMAT=ecs
USER 10001:10001
ENTRYPOINT ["java", "-jar", "app.jar"]
