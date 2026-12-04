# Build stage
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B clean package -DskipTests

# Runtime stage
FROM eclipse-temurin:21-jre-alpine
RUN apk add --no-cache git
WORKDIR /app
COPY --from=build /app/target/codebase-qa-assistant-1.0.0.jar app.jar
COPY eval_suites ./eval_suites
EXPOSE 8000
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
